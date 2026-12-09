package app.smsorganizer.domain

/**
 * Single entry point that turns (sender, body) into a Decision.
 * Order: rules -> people -> bundled AI (per mode) -> your list's actions -> Strict Sender Control.
 * Everything is driven by the user's own lists, people and rules; nothing is hard-coded to a category.
 */
class Pipeline(
    private val rules: RuleEngine,
    categories: List<Category>,
    private val people: PeopleIndex,
    private val ai: AiClassifier?,
    private val cfg: PipelineConfig,
    private val isKnownContact: (String) -> Boolean,
    private val isApprovedCore: (String) -> Boolean,
    /** What you did with this sender before (senderCore -> list id). Routes without any AI. Null = no memory. */
    private val memory: (String) -> String? = { null },
    /** What your own moves taught it: (sender, body) -> a list, or null when it isn't sure. */
    private val learner: ((String, String) -> Suggestion?)? = null,
    /** The group-based rules, when the redesigned engine is active. Null keeps the classic behaviour. */
    private val redesign: RedesignConfig? = null,
) {
    class RedesignConfig(
        val rules: RuleSet,
        val mode: ClassificationMode,
        val policy: ConfidencePolicy,
        /** Mid-confidence suggestions in Manual mode still need an AI call; off saves battery. */
        val askAiWhenManual: Boolean = true,
    )

    private val cats = categories.associateBy { it.id }
    private val fallback: Category = cats[Cats.PERSONAL] ?: categories.minByOrNull { it.position }
        ?: Category(Cats.PERSONAL, "Personal", "person")

    /** [forcedCategoryId] pins a message the user moved by hand, so re-sorting never overrides their decision. */
    fun decide(sender: String, body: String, forcedCategoryId: String? = null): Decision {
        val o = rules.evaluate(sender, body)
        val person = people.find(sender)

        var cat = fallback
        var confidence = 0.5f
        var source = Source.DEFAULT
        var suggestion: Suggestion? = null

        var rd: ClassificationResult? = null
        var rdEval: RuleEvaluation? = null
        val forced = forcedCategoryId?.let { cats[it] }
        val ruleCat = o.categoryId?.let { cats[it] }
        val personCat = person?.categoryId?.let { cats[it] }
        val memoryCat = memory(Senders.core(sender))?.let { cats[it] }
        // Only asked when nothing explicit (rule, person, your sender memory) decided: what did you do with texts like this?
        val learnedSug = if (cfg.learnAuto && forced == null && ruleCat == null && person == null && memoryCat == null) learner?.invoke(sender, body) else null
        val learnedCat = learnedSug?.takeIf { it.confidence >= cfg.learnThreshold }?.categoryId?.let { cats[it] }
        if (redesign != null) {
            val core = Senders.core(sender)
            val known0 = person != null || isApprovedCore(core) || isKnownContact(sender)
            val ev = redesign.rules.evaluate(sender, body, known0)
            val hits = ArrayList(ev.hits)
            if (o.matchedIds.isNotEmpty() && (o.categoryId == null || cats.containsKey(o.categoryId)) ) {
                hits += RuleHit(
                    HitSource.LEGACY, o.ruleId ?: o.matchedIds.first(), o.ruleName.ifEmpty { "Built-in rule" },
                    if (o.categoryId != null) RuleAction.MOVE_TO_CATEGORY else RuleAction.NO_ACTION, o.categoryId, null,
                    o.priority, 0, o.allowSender, o.forceKeep, true, false, "built-in",
                )
            }
            rdEval = RuleEvaluation(hits, ev.senderListed, ev.contentKnown)
            val junkId = cats.values.firstOrNull { it.id == Cats.PROMO }?.id ?: cats.values.firstOrNull { it.isLogged }?.id
            val mem = memory(core)
            val canLearn = cfg.learnAuto && learner != null
            val res = ClassificationController.classify(ClassificationContext(
                sender, body, forcedCategoryId, cats.keys, fallback.id, junkId, redesign.mode, redesign.policy, rdEval,
                isPerson = person != null, personCategoryId = person?.categoryId ?: Cats.PEOPLE, memoryCategoryId = mem,
                learned = if (canLearn) ({ learner!!.invoke(sender, body) }) else null,
                ai = if (cfg.aiEnabled && ai != null && (redesign.mode != ClassificationMode.MANUAL || redesign.askAiWhenManual))
                    ({ ai.suggest(sender, body) }) else null,
            ))
            rd = res
            cat = cats[res.categoryId] ?: fallback
            confidence = res.confidence
            suggestion = res.suggestion
            source = when (res.source) {
                ClassificationSource.USER_DECISION -> Source.USER
                ClassificationSource.NUMBER_GROUP, ClassificationSource.CONTENT_RULE, ClassificationSource.COMBINED_RULE, ClassificationSource.BUILT_IN_RULE -> Source.RULE
                ClassificationSource.PERSON -> Source.PERSON
                ClassificationSource.MEMORY -> Source.MEMORY
                ClassificationSource.LEARNED -> Source.LEARNED
                ClassificationSource.AI -> Source.AI
                ClassificationSource.REVIEW, ClassificationSource.CONFLICT -> Source.DEFAULT
            }
        } else when {
            forced != null -> { cat = forced; confidence = 1f; source = Source.USER }
            ruleCat != null -> { cat = ruleCat; confidence = 1f; source = Source.RULE }
            personCat != null -> { cat = personCat; confidence = 1f; source = Source.PERSON }
            person != null -> { source = Source.PERSON; confidence = 1f; cats[Cats.PEOPLE]?.let { cat = it } }
            memoryCat != null -> { cat = memoryCat; confidence = 0.95f; source = Source.MEMORY }
            learnedCat != null -> { cat = learnedCat; confidence = learnedSug!!.confidence; source = Source.LEARNED }
            cfg.aiEnabled && ai != null -> {
                val s = ai.suggest(sender, body)
                val target = s?.categoryId?.let { cats[it] }
                if (s != null && target != null && target.id != fallback.id) {
                    if (cfg.aiMode == AiMode.AUTO && s.confidence >= cfg.aiThreshold) { cat = target; confidence = s.confidence; source = Source.AI }
                    else suggestion = s // never changes anything silently
                }
            }
        }

        // Filed under OTPs (by a rule, by you, or by memory): pull the code out even if the text has no "OTP" wording.
        val extracted = Extractor.extract(body, forceOtp = cat.id == Cats.OTP && source != Source.DEFAULT)

        // A kept message (person or "never junk" rule) must not stay in a logged list: it would be invisible in every tab.
        val keepFlag = rd?.forceKeep ?: o.forceKeep
        val allowFlag = rd?.allowSender ?: o.allowSender
        if (source != Source.USER && cat.isLogged && (keepFlag || person != null) && rd?.blocked != true) {
            val home = personCat?.takeIf { !it.isLogged } ?: fallback.takeIf { !it.isLogged } ?: cats.values.firstOrNull { !it.isLogged }
            if (home != null) { cat = home; if (person != null) source = Source.PERSON }
        }

        val known = allowFlag || person != null || isApprovedCore(Senders.core(sender)) || isKnownContact(sender)
        val logged = cat.isLogged
        val pending = !logged && cfg.strict && !known && !cat.exemptStrict

        val bucket = when {
            logged && CatAction.ARCHIVE in cat.actions -> Bucket.ARCHIVE
            logged -> Bucket.JUNK
            pending -> Bucket.PENDING
            else -> Bucket.PRIMARY
        }
        return Decision(
            categoryId = cat.id, confidence = confidence, source = source, bucket = bucket,
            extracted = extracted, matchedRuleId = if (rd != null) (rd.deciding?.takeIf { it.source == HitSource.LEGACY }?.refId) else o.ruleId,
            markRead = CatAction.MARK_READ in cat.actions,
            silence = CatAction.SILENCE in cat.actions || (pending && cfg.strictSilencePending) || person?.notify == NotifyMode.SILENT,
            priority = person?.notify == NotifyMode.PRIORITY,
            locked = cat.locked || person?.locked == true,
            personId = person?.id,
            suggestion = suggestion,
            explanation = rd?.explanation ?: "", requiresReview = rd?.requiresReview ?: false,
            senderListed = rdEval?.senderListed ?: false, contentKnown = rdEval?.contentKnown ?: false,
            labels = rd?.labels ?: emptyList(), ruleSource = rd?.deciding?.let { rd.source }, ruleRefId = rd?.deciding?.refId,
            blocked = rd?.blocked ?: false, conflict = rd?.conflict ?: false,
        )
    }
}
