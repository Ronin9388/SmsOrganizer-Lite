package app.smsorganizer.domain

enum class HitSource { NUMBER_GROUP, CONTENT_RULE, COMBINED_RULE, LEGACY }

/** One rule, group or combined rule that matched a message. */
data class RuleHit(
    val source: HitSource,
    val refId: Long,
    val name: String,
    val action: RuleAction,
    val categoryId: String?,
    val label: String?,
    val priority: Int,
    /** Tie-breaker at equal priority: combined 3, exact number 2, pattern/content 1, built-in 0. */
    val specificity: Int,
    val allowSender: Boolean,
    val forceKeep: Boolean,
    val stop: Boolean,
    /** Came from a sender condition (number group or a combined rule that requires a sender group). Only these may block. */
    val senderBased: Boolean,
    val detail: String = "",
)

data class RuleEvaluation(
    val hits: List<RuleHit>,
    /** The sender is in at least one enabled number group. */
    val senderListed: Boolean,
    /** Some content rule matched (whatever its action), so the kind of message is already known. */
    val contentKnown: Boolean,
) {
    companion object { val NONE = RuleEvaluation(emptyList(), false, false) }
}

/**
 * Number groups + content rules + combined rules, ready to evaluate. Pure Kotlin.
 * Evaluate with [evaluate]; [DecisionResolver] turns the hits into one decision.
 */
class RuleSet(
    groups: List<NumberGroup>,
    entries: List<NumberEntry>,
    contentGroups: List<ContentGroup>,
    contentRules: List<ContentRule>,
    combined: List<CombinedRule>,
) {
    private val numbers = NumberIndex(groups, entries)
    private val liveContentGroups = contentGroups.filter { it.enabled }.map { it.id }.toHashSet()
    private val contentRules = contentRules.filter { it.enabled && (it.groupId == null || it.groupId in liveContentGroups) }
    private val matchers: Map<ContentRule, ContentMatcher> = this.contentRules.associateWith { ContentMatcher(it) }
    private val combined = combined.filter { it.enabled }
    val numberIndex get() = numbers

    fun isListed(sender: String) = numbers.isListed(sender)

    fun evaluate(sender: String, body: String, senderKnown: Boolean): RuleEvaluation {
        val bodyN = Norm.text(body)
        val sMatches = numbers.match(sender)
        val hits = ArrayList<RuleHit>()
        for (m in sMatches) {
            val g = m.group
            hits += RuleHit(
                HitSource.NUMBER_GROUP, g.id, g.name, g.action, g.categoryId, g.label, g.priority,
                if (m.entry.match == EntryMatch.EXACT) 2 else 1,
                g.allowSender || g.action == RuleAction.TRUST, g.forceKeep || g.action == RuleAction.TRUST, g.stopProcessing, true,
                "number ${NumberEntries.display(m.entry)}",
            )
        }
        val contentHitRuleIds = HashSet<Long>()
        val contentHitGroupIds = HashSet<Long>()
        var contentKnown = false
        for (r in contentRules) {
            if (matchers.getValue(r).matches(bodyN, body)) {
                contentHitRuleIds += r.id
                r.groupId?.let { contentHitGroupIds += it }
                contentKnown = true
                if (r.action != RuleAction.NO_ACTION || r.allowSender || r.forceKeep || r.label != null) {
                    hits += RuleHit(
                        HitSource.CONTENT_RULE, r.id, r.name, r.action, r.categoryId, r.label, r.priority, 1,
                        r.allowSender || r.action == RuleAction.TRUST, r.forceKeep || r.action == RuleAction.TRUST, r.stopProcessing, false, "text",
                    )
                }
            }
        }
        if (combined.isNotEmpty()) {
            val senderGroupIds = sMatches.map { it.group.id }.toHashSet()
            for (c in combined) {
                val senderCond = c.senderGroupIds.any { it in senderGroupIds } || (c.includeUnknownSenders && !senderKnown && senderGroupIds.isEmpty())
                val contentCond = c.contentGroupIds.any { it in contentHitGroupIds }
                val ok = when (c.op) {
                    CombineOp.AND -> c.hasSenderSide && c.hasContentSide && senderCond && contentCond
                    CombineOp.OR -> (c.hasSenderSide && senderCond) || (c.hasContentSide && contentCond)
                    CombineOp.AND_NOT -> c.hasSenderSide && senderCond && !contentCond
                }
                if (ok) hits += RuleHit(
                    HitSource.COMBINED_RULE, c.id, c.name, c.action, c.categoryId, c.label, c.priority, 3,
                    c.allowSender || c.action == RuleAction.TRUST, c.forceKeep || c.action == RuleAction.TRUST, true,
                    // A combined rule may block only when it requires a listed sender.
                    senderBased = c.op != CombineOp.OR && c.senderGroupIds.isNotEmpty() && senderCond && !c.includeUnknownSenders,
                    detail = "combined",
                )
            }
        }
        return RuleEvaluation(hits, sMatches.isNotEmpty(), contentKnown)
    }

    /** Content groups the message belongs to (for the "why" explanation and discovery). */
    fun contentGroupsFor(body: String): Set<Long> {
        val bodyN = Norm.text(body)
        return contentRules.filter { it.groupId != null && matchers.getValue(it).matches(bodyN, body) }.mapNotNull { it.groupId }.toSet()
    }

    /** True when [rule] (not necessarily saved yet) matches the text. Used by simulation. */
    companion object {
        fun contentMatches(rule: ContentRule, body: String): Boolean = ContentMatcher(rule).matches(Norm.text(body), body)
    }
}
