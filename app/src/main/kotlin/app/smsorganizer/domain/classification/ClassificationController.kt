package app.smsorganizer.domain

enum class ClassificationSource { USER_DECISION, NUMBER_GROUP, CONTENT_RULE, COMBINED_RULE, BUILT_IN_RULE, PERSON, MEMORY, LEARNED, AI, REVIEW, CONFLICT }

class ClassificationContext(
    val sender: String,
    val body: String,
    /** A list you chose by hand for this message. Always wins. */
    val forcedCategoryId: String?,
    val validCategoryIds: Set<String>,
    /** Where unsorted messages rest while they wait for review. */
    val fallbackCategoryId: String,
    /** The Junk list (any list that keeps messages in the recoverable log). Null when you deleted it. */
    val junkCategoryId: String?,
    val mode: ClassificationMode,
    val policy: ConfidencePolicy,
    val rules: RuleEvaluation,
    val isPerson: Boolean = false,
    /** The list set for that person, or the People list. */
    val personCategoryId: String? = null,
    /** The list you last used for this sender (your own earlier decision). */
    val memoryCategoryId: String? = null,
    /** On-device model trained from your moves. Called only when needed and permitted. */
    val learned: (() -> Suggestion?)? = null,
    /** AI suggestion (bundled or provider). Called only when needed and permitted. */
    val ai: (() -> Suggestion?)? = null,
)

data class ClassificationResult(
    val action: RuleAction,
    val categoryId: String,
    val source: ClassificationSource,
    val confidence: Float,
    val explanation: String,
    val requiresReview: Boolean,
    /** The outcome came from learning or memory and may be worth turning into a rule (you still have to approve it). */
    val suggestRule: Boolean,
    val labels: List<String>,
    val allowSender: Boolean,
    val forceKeep: Boolean,
    val deciding: RuleHit?,
    /** AI or learning proposal that was not applied. */
    val suggestion: Suggestion?,
    val conflict: Boolean,
) {
    val blocked get() = action == RuleAction.BLOCK
}

/**
 * Decides who is allowed to sort a message, in this order:
 * your manual choice; blocks/trusts and your rules (number groups, text rules, combined rules); the person list; what you did
 * with this sender before; and only then, depending on the mode, on-device learning and AI. Anything unresolved is sent to review.
 * Learning and AI can never block, can never override a rule or your choice, and never create permanent rules.
 */
object ClassificationController {
    fun classify(c: ClassificationContext): ClassificationResult {
        val fallback = c.fallbackCategoryId
        fun valid(id: String?) = id != null && id in c.validCategoryIds

        // 1. Your manual choice.
        if (valid(c.forcedCategoryId)) return done(c, RuleAction.MOVE_TO_CATEGORY, c.forcedCategoryId!!, ClassificationSource.USER_DECISION, 1f, "You moved this message to this list yourself.")

        // 2-5. Rules.
        val resolved = DecisionResolver.resolve(c.rules.hits)
        val flags = Flags(resolved.allowSender, resolved.forceKeep, resolved.labels)
        if (resolved.conflict != null) {
            return ClassificationResult(RuleAction.REVIEW, fallback, ClassificationSource.CONFLICT, 0f, resolved.conflict + ". It waits for your decision.",
                true, false, flags.labels, flags.allow, flags.keep, null, null, true)
        }
        // Where you put this sender is your own decision: a general text rule or a built-in rule must not pull its later
        // messages into another list. Rules written for the sender itself (number groups, sender-based rules) still win.
        val dec = resolved.deciding
        if (dec != null && valid(c.memoryCategoryId) && !dec.senderBased && !c.isPerson &&
            (dec.source == HitSource.CONTENT_RULE || dec.source == HitSource.LEGACY) &&
            (resolved.action == RuleAction.MOVE_TO_CATEGORY || resolved.action == RuleAction.JUNK || resolved.action == RuleAction.BLOCK)) {
            return withFlags(c, RuleAction.MOVE_TO_CATEGORY, c.memoryCategoryId!!, ClassificationSource.MEMORY, 0.95f,
                "Earlier you sorted this sender into this list. That is kept over the text rule “${dec.name}”.", flags, null, suggestRule = false)
        }
        resolved.deciding?.let { h ->
            val src = when (h.source) {
                HitSource.NUMBER_GROUP -> ClassificationSource.NUMBER_GROUP
                HitSource.CONTENT_RULE -> ClassificationSource.CONTENT_RULE
                HitSource.COMBINED_RULE -> ClassificationSource.COMBINED_RULE
                HitSource.LEGACY -> ClassificationSource.BUILT_IN_RULE
            }
            val why = ruleWhy(h, resolved.ignored)
            when (resolved.action) {
                RuleAction.BLOCK -> return if (c.junkCategoryId != null && valid(c.junkCategoryId))
                    withFlags(c, RuleAction.BLOCK, c.junkCategoryId, src, 1f, "Blocked: $why", flags, h)
                else review(c, "$why, but there is no Junk list to hold it", flags, h)
                RuleAction.JUNK -> return if (c.junkCategoryId != null && valid(c.junkCategoryId))
                    withFlags(c, RuleAction.JUNK, c.junkCategoryId, src, 1f, "Junk: $why", flags, h)
                else review(c, "$why, but there is no Junk list to hold it", flags, h)
                RuleAction.MOVE_TO_CATEGORY -> return if (valid(h.categoryId))
                    withFlags(c, RuleAction.MOVE_TO_CATEGORY, h.categoryId!!, src, 1f, why, flags, h)
                else review(c, "$why, but that list no longer exists", flags, h)
                else -> return review(c, "$why asks for your review", flags, h)
            }
        }

        // 6. People.
        if (c.isPerson) {
            val cat = c.personCategoryId?.takeIf { valid(it) } ?: fallback
            return withFlags(c, RuleAction.MOVE_TO_CATEGORY, cat, ClassificationSource.PERSON, 1f, "The sender is one of your people.", flags, null)
        }
        // 7. What you did with this sender before is your own approved decision.
        if (valid(c.memoryCategoryId)) {
            return withFlags(c, RuleAction.MOVE_TO_CATEGORY, c.memoryCategoryId!!, ClassificationSource.MEMORY, 0.95f,
                "Earlier you sorted this sender into this list.", flags, null, suggestRule = true)
        }

        // 8-9. Learning and AI, only as far as the mode allows.
        var suggestion: Suggestion? = null
        if (c.mode != ClassificationMode.MANUAL) {
            c.learned?.invoke()?.let { s ->
                if (valid(s.categoryId)) {
                    if (s.confidence >= c.policy.learnAt) return withFlags(c, RuleAction.MOVE_TO_CATEGORY, s.categoryId, ClassificationSource.LEARNED, s.confidence,
                        "Learned from your own moves: ${s.reason}", flags, null, suggestRule = true)
                    if (s.confidence >= c.policy.reviewAt) suggestion = s
                }
            }
        }
        val ai = c.ai?.invoke()
        if (ai != null && valid(ai.categoryId) && ai.categoryId != fallback) {
            when (c.policy.grade(ai.confidence, c.mode)) {
                ConfidenceGrade.AUTO -> return withFlags(c, RuleAction.MOVE_TO_CATEGORY, ai.categoryId, ClassificationSource.AI, ai.confidence,
                    "AI sorted it with ${(ai.confidence * 100).toInt()}% confidence: ${ai.reason}", flags, null, suggestRule = true)
                ConfidenceGrade.REVIEW -> suggestion = suggestion ?: ai
                ConfidenceGrade.UNSURE -> if (suggestion == null) suggestion = ai.takeIf { false }
            }
        }

        // 10. Nobody was sure enough: it waits for you.
        val why = when {
            c.mode == ClassificationMode.MANUAL -> "Manual mode: nothing matched, so it waits for you."
            suggestion != null -> "The suggestion (${(suggestion.confidence * 100).toInt()}%) is not confident enough to apply by itself."
            else -> "No rule matched and nothing was confident enough."
        }
        return ClassificationResult(RuleAction.REVIEW, fallback, ClassificationSource.REVIEW, 0.5f, why, true, false,
            flags.labels, flags.allow, flags.keep, null, suggestion, false)
    }

    private class Flags(val allow: Boolean, val keep: Boolean, val labels: List<String>)

    private fun ruleWhy(h: RuleHit, ignored: List<RuleHit>): String {
        val kind = when (h.source) {
            HitSource.NUMBER_GROUP -> "number group"; HitSource.CONTENT_RULE -> "text rule"
            HitSource.COMBINED_RULE -> "combined rule"; HitSource.LEGACY -> "built-in rule"
        }
        val extra = if (ignored.isNotEmpty()) " (also matched ${ignored.size} lower rule${if (ignored.size == 1) "" else "s"})" else ""
        return "$kind “${h.name}”${if (h.detail.isNotBlank()) " (${h.detail})" else ""}$extra"
    }

    private fun done(c: ClassificationContext, a: RuleAction, cat: String, src: ClassificationSource, conf: Float, why: String) =
        ClassificationResult(a, cat, src, conf, why, false, false, emptyList(), false, false, null, null, false)

    private fun withFlags(c: ClassificationContext, a: RuleAction, cat: String, src: ClassificationSource, conf: Float, why: String,
                          f: Flags, h: RuleHit?, suggestRule: Boolean = false) =
        ClassificationResult(a, cat, src, conf, why, false, suggestRule, f.labels, f.allow, f.keep, h, null, false)

    private fun review(c: ClassificationContext, why: String, f: Flags, h: RuleHit?) =
        ClassificationResult(RuleAction.REVIEW, c.fallbackCategoryId, ClassificationSource.REVIEW, 0f, "$why. It waits for your decision.", true, false,
            f.labels, f.allow, f.keep, h, null, false)
}
