package app.smsorganizer.domain

data class SimMessage(val id: Long, val sender: String, val body: String)
data class SimResult(val total: Int, val matched: Int, val samples: List<SimMessage>)

/** Tests a rule against past messages before you switch it on. */
object RuleSimulator {
    fun run(messages: List<SimMessage>, sampleSize: Int = 5, matches: (SimMessage) -> Boolean): SimResult {
        var n = 0
        val samples = ArrayList<SimMessage>()
        for (m in messages) if (matches(m)) { n++; if (samples.size < sampleSize) samples += m }
        return SimResult(messages.size, n, samples)
    }

    fun contentRule(rule: ContentRule, messages: List<SimMessage>): SimResult =
        run(messages) { RuleSet.contentMatches(rule, it.body) }

    fun numberGroup(entries: List<NumberEntry>, messages: List<SimMessage>): SimResult {
        val g = NumberGroup(id = 1, name = "test", action = RuleAction.NO_ACTION)
        val idx = NumberIndex(listOf(g), entries.map { it.copy(groupId = 1) })
        return run(messages) { idx.isListed(it.sender) }
    }
}
