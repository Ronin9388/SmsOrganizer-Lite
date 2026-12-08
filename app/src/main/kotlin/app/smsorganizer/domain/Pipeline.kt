package app.smsorganizer.domain

import app.smsorganizer.domain.classification.ClassificationController
import app.smsorganizer.domain.classification.DecisionResolver
import app.smsorganizer.domain.classification.ResolvedAction
import app.smsorganizer.domain.rules.GroupRuleEngine

/**
 * Single entry point that turns (sender, body) into a Decision.
 * Order: your hand-made move -> your rules and rule groups (higher priority wins) -> people -> sender memory -> learned moves -> AI.
 * The [controller] (AI / Balanced / Manual) only decides who may sort what the rules left open; it never overrides an approved rule.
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
    /** Sender groups, content groups and combined rules. Null = none yet. */
    private val groups: GroupRuleEngine? = null,
    private val controller: ClassificationController = ClassificationController(),
    /** Priority of an old-style rule by id, so a group and an old rule compete fairly. Unknown = the old rule wins. */
    private val ruleCatPriority: (Long) -> Int? = { null },
) {
    private val cats = categories.associateBy { it.id }
    private val fallback: Category = cats[Cats.PERSONAL] ?: categories.minByOrNull { it.position }
        ?: Category(Cats.PERSONAL, "Personal", "person")
    private val junkId: String? = (cats[Cats.PROMO]?.takeIf { it.isLogged }
        ?: categories.firstOrNull { it.isLogged && CatAction.ARCHIVE !in it.actions }
        ?: categories.firstOrNull { it.isLogged })?.id
    private val groupCategoryActions = setOf(ResolvedAction.MOVE_TO_CATEGORY, ResolvedAction.JUNK, ResolvedAction.BLOCK)

    /** A Decision plus the explanation and the signals the discovery system needs. */
    data class Detailed(
        val decision: Decision,
        val reason: String,
        val needsReview: Boolean,
        val conflict: Boolean,
        val senderKnown: Boolean,
        val senderGrouped: Boolean,
        val contentKnown: Boolean,
        val aiCategoryId: String?,
        val aiConfidence: Float,
    )

    /** [forcedCategoryId] pins a message the user moved by hand, so re-sorting never overrides their decision. */
    fun decide(sender: String, body: String, forcedCategoryId: String? = null): Decision =
        decideDetailed(sender, body, forcedCategoryId).decision

    private fun pct(c: Float) = "${(c * 100).toInt()}%"

    fun decideDetailed(sender: String, body: String, forcedCategoryId: String? = null): Detailed {
        val o = rules.evaluate(sender, body)
        val g = groups?.evaluate(sender, body)
        val person = people.find(sender)
        val core = Senders.core(sender)

        var cat = fallback
        var confidence = 0.5f
        var source = Source.DEFAULT
        var suggestion: Suggestion? = null
        val conflict = g?.conflict == true
        var reason = if (conflict) (g?.explanation ?: "Conflicting rules") else "No rule matched"

        val forced = forcedCategoryId?.let { cats[it] }
        val ruleCat = o.categoryId?.let { cats[it] }
        val groupRes = g?.let { DecisionResolver.fromGroups(it, cats.keys, junkId) }
        val groupCat = if (groupRes != null && groupRes.action in groupCategoryActions) groupRes.categoryId?.let { cats[it] } else null
        // An old-style rule and a group compete by priority. Equal priority: the old rule wins (nothing changes for existing users).
        val ruleWinPriority = o.ruleId?.let { ruleCatPriority(it) } ?: Int.MAX_VALUE
        val groupWins = groupCat != null && (ruleCat == null || ruleWinPriority < (g?.priority ?: Int.MIN_VALUE))
        val effRule = if (groupWins) null else ruleCat
        val effGroup = if (groupWins) groupCat else null
        val personCat = person?.categoryId?.let { cats[it] }
        val memoryCat = memory(core)?.let { cats[it] }
        // Only asked when nothing explicit decided and the mode allows silent sorting: what did you do with texts like this?
        val learnedSug = if (cfg.learnAuto && controller.mayAutoApply() && !conflict && forced == null &&
            effRule == null && effGroup == null && person == null && memoryCat == null) learner?.invoke(sender, body) else null
        val learnedCat = learnedSug?.takeIf { it.confidence >= cfg.learnThreshold }?.categoryId?.let { cats[it] }
        when {
            forced != null -> { cat = forced; confidence = 1f; source = Source.USER; reason = "Moved here by you" }
            effRule != null -> { cat = effRule; confidence = 1f; source = Source.RULE; reason = "Matched one of your rules" }
            effGroup != null -> { cat = effGroup; confidence = 1f; source = Source.RULE; reason = groupRes?.explanation ?: "Matched a rule group" }
            personCat != null -> { cat = personCat; confidence = 1f; source = Source.PERSON; reason = "From your People list" }
            person != null -> { source = Source.PERSON; confidence = 1f; cats[Cats.PEOPLE]?.let { cat = it }; reason = "From your People list" }
            memoryCat != null -> { cat = memoryCat; confidence = 0.95f; source = Source.MEMORY; reason = "You filed this sender here before" }
            learnedCat != null -> {
                cat = learnedCat; confidence = learnedSug!!.confidence; source = Source.LEARNED
                reason = "Learned from your own moves (${pct(learnedSug.confidence)})"
            }
            cfg.aiEnabled && ai != null -> {
                val s = ai.suggest(sender, body)
                val target = s?.categoryId?.let { cats[it] }
                if (s != null && target != null && target.id != fallback.id) {
                    if (!conflict && controller.allowsAutoApply(s.confidence, cfg.aiMode, cfg.aiThreshold)) {
                        cat = target; confidence = s.confidence; source = Source.AI
                        reason = "Sorted by AI into ${target.name} (${pct(s.confidence)}): ${s.reason}"
                    } else {
                        suggestion = s // never changes anything silently
                        reason = "AI suggests ${target.name} (${pct(s.confidence)}), waiting for your review"
                    }
                }
            }
        }

        // Filed under OTPs (by a rule, by you, or by memory): pull the code out even if the text has no "OTP" wording.
        val extracted = Extractor.extract(body, forceOtp = cat.id == Cats.OTP && source != Source.DEFAULT)

        val blocked = effGroup != null && groupRes?.action == ResolvedAction.BLOCK
        val trusted = g?.trusted == true

        // A kept message (person, trusted sender or "never junk" rule) must not stay in a logged list: it would be invisible in every tab.
        // A deliberate block is never undone here.
        if (!blocked && source != Source.USER && cat.isLogged && (o.forceKeep || trusted || person != null)) {
            val home = personCat?.takeIf { !it.isLogged } ?: fallback.takeIf { !it.isLogged } ?: cats.values.firstOrNull { !it.isLogged }
            if (home != null) { cat = home; if (person != null) source = Source.PERSON }
        }

        val contactKnown by lazy { isKnownContact(sender) }
        val approved = isApprovedCore(core)
        val known = o.allowSender || trusted || g?.senderGrouped == true || person != null || approved || contactKnown
        val senderKnown = person != null || approved || memoryCat != null || g?.senderGrouped == true || o.allowSender || contactKnown
        val contentKnown = g?.contentMatched == true || o.matchedIds.isNotEmpty() || learnedCat != null
        val logged = cat.isLogged
        val pending = !logged && cfg.strict && !known && !cat.exemptStrict

        val bucket = when {
            logged && CatAction.ARCHIVE in cat.actions -> Bucket.ARCHIVE
            logged -> Bucket.JUNK
            pending -> Bucket.PENDING
            else -> Bucket.PRIMARY
        }
        val decision = Decision(
            categoryId = cat.id, confidence = confidence, source = source, bucket = bucket,
            extracted = extracted, matchedRuleId = o.ruleId,
            markRead = CatAction.MARK_READ in cat.actions || blocked,
            silence = CatAction.SILENCE in cat.actions || blocked || (pending && cfg.strictSilencePending) || person?.notify == NotifyMode.SILENT,
            priority = person?.notify == NotifyMode.PRIORITY,
            locked = cat.locked || person?.locked == true,
            personId = person?.id,
            suggestion = suggestion,
        )
        val aiCat = suggestion?.categoryId ?: if (source == Source.AI || source == Source.LEARNED) cat.id else null
        val aiConf = suggestion?.confidence ?: if (aiCat != null) confidence else 0f
        return Detailed(
            decision = decision, reason = reason, needsReview = conflict || suggestion != null, conflict = conflict,
            senderKnown = senderKnown, senderGrouped = g?.senderGrouped == true, contentKnown = contentKnown,
            aiCategoryId = aiCat, aiConfidence = aiConf,
        )
    }
}
