package app.smsorganizer.domain

enum class ConflictSeverity {
    /** A block and a trust on the same sender: needs your decision, the message goes to review meanwhile. */
    HARD,
    /** Same sender, different outcomes in two groups: the higher priority wins, but you should know. */
    SOFT,
}

data class NumberConflict(val key: String, val severity: ConflictSeverity, val members: List<Pair<NumberGroup, NumberEntry>>)

object RuleConflicts {
    private fun outcome(g: NumberGroup) = when (g.action) {
        RuleAction.MOVE_TO_CATEGORY -> "cat:${g.categoryId}"
        else -> g.action.name
    }

    /** Exact numbers that sit in several enabled groups with different behaviours. */
    fun numberConflicts(groups: List<NumberGroup>, entries: List<NumberEntry>): List<NumberConflict> {
        val live = groups.filter { it.enabled }.associateBy { it.id }
        val byKey = HashMap<String, MutableList<Pair<NumberGroup, NumberEntry>>>()
        for (e in entries) {
            if (e.match != EntryMatch.EXACT) continue
            val g = live[e.groupId] ?: continue
            byKey.getOrPut(e.key) { ArrayList(2) } += g to e
        }
        val out = ArrayList<NumberConflict>()
        for ((k, list) in byKey) {
            if (list.size < 2) continue
            val actions = list.map { it.first.action }
            val hard = RuleAction.BLOCK in actions && RuleAction.TRUST in actions
            val differs = list.map { outcome(it.first) }.toSet().size > 1
            if (hard) out += NumberConflict(k, ConflictSeverity.HARD, list)
            else if (differs && list.map { it.first.priority }.toSet().size == 1) out += NumberConflict(k, ConflictSeverity.SOFT, list)
        }
        return out.sortedWith(compareBy({ it.severity.ordinal }, { it.key }))
    }
}
