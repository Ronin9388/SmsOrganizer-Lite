package app.smsorganizer.domain

data class ResolvedRules(
    /** The rule that decides where the message goes, or null when none does. */
    val deciding: RuleHit?,
    val action: RuleAction?,
    val categoryId: String?,
    val allowSender: Boolean,
    val forceKeep: Boolean,
    val labels: List<String>,
    /** Other matching rules that were not used because a higher one decided. */
    val ignored: List<RuleHit>,
    /** Set when contradictory rules matched; the message then waits for your decision instead of being guessed. */
    val conflict: String?,
)

/**
 * Turns the rules that matched into one decision. The order is always the same, never arbitrary:
 * higher priority first, then more specific (combined, exact number, pattern/text, built-in), then the older rule.
 * A block and a trust that both match are a contradiction: the message waits for your decision.
 */
object DecisionResolver {
    fun effectiveAction(h: RuleHit): RuleAction =
        // Blocking needs an explicit sender rule. A text rule that says block only sends to Junk.
        if (h.action == RuleAction.BLOCK && !h.senderBased) RuleAction.JUNK else h.action

    private val order = compareByDescending<RuleHit> { it.priority }
        .thenByDescending { it.specificity }
        .thenBy { it.source.ordinal }
        .thenBy { it.refId }

    fun resolve(hits: List<RuleHit>): ResolvedRules {
        if (hits.isEmpty()) return ResolvedRules(null, null, null, false, false, emptyList(), emptyList(), null)
        val sorted = hits.sortedWith(order)
        val blocks = sorted.filter { effectiveAction(it) == RuleAction.BLOCK }
        val trusts = sorted.filter { it.action == RuleAction.TRUST }
        if (blocks.isNotEmpty() && trusts.isNotEmpty()) {
            return ResolvedRules(
                null, RuleAction.REVIEW, null, false, false, emptyList(), sorted,
                "Blocked by “${blocks.first().name}” but trusted by “${trusts.first().name}”",
            )
        }
        var deciding: RuleHit? = null
        var allow = false
        var keep = false
        val labels = ArrayList<String>()
        var trusted = false
        for (h in sorted) {
            if (h.action == RuleAction.TRUST) trusted = true
            allow = allow || h.allowSender
            keep = keep || h.forceKeep
            h.label?.takeIf { it.isNotBlank() }?.let { if (it !in labels) labels += it }
            val a = effectiveAction(h)
            // A trusted sender is never sent to Junk by a lower rule.
            if (deciding == null && a.decides && !(trusted && (a == RuleAction.JUNK || a == RuleAction.BLOCK)) && (a != RuleAction.MOVE_TO_CATEGORY || h.categoryId != null)) deciding = h
            if (deciding != null && h.stop) break
        }
        val ignored = sorted.filter { it !== deciding && effectiveAction(it).decides }
        return ResolvedRules(deciding, deciding?.let { effectiveAction(it) }, deciding?.categoryId, allow, keep, labels, ignored, null)
    }
}
