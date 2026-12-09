package app.smsorganizer.domain

data class MigratedGroup(val group: NumberGroup, val entries: List<NumberEntry>)

data class MigrationPlan(
    val groups: List<MigratedGroup>,
    val contentRules: List<ContentRule>,
    /** Legacy rule ids that are fully represented by the new objects and can leave the old table. */
    val migratedIds: Set<Long>,
)

/**
 * Moves the old one-rule-per-number rules into the new model without changing what they do:
 * sender rules with the same list, priority and flags become entries of ONE group; text rules become content rules that keep their
 * match type, priority, flags and enabled state. Built-in rules stay where they are.
 */
object LegacyMigration {
    private data class Key(val categoryId: String?, val priority: Int, val allow: Boolean, val keep: Boolean, val stop: Boolean, val enabled: Boolean)

    fun plan(rules: List<Rule>, categoryName: (String) -> String?, now: Long): MigrationPlan {
        val groups = ArrayList<MigratedGroup>()
        val contents = ArrayList<ContentRule>()
        val ids = HashSet<Long>()
        val byKey = LinkedHashMap<Key, MutableList<Pair<Rule, List<Pair<String, EntryMatch>>>>>()

        for (r in rules.sortedBy { it.id }) {
            if (r.builtIn) continue
            if (r.field == MatchField.SENDER) {
                val es = senderEntries(r)
                if (es.isEmpty()) continue
                byKey.getOrPut(Key(r.categoryId, r.priority, r.allowSender, r.forceKeep, r.stopProcessing, r.enabled)) { ArrayList() } += r to es
                ids += r.id
            } else {
                contents += toContentRule(r, now)
                ids += r.id
            }
        }
        var n = 0
        for ((k, list) in byKey) {
            n++
            val label = k.categoryId?.let { categoryName(it) } ?: when {
                k.allow || k.keep -> "approved senders"
                else -> "no list"
            }
            val name = "Imported: $label" + (if (k.keep) " (never junk)" else "") + (if (!k.enabled) " (off)" else "")
            val g = NumberGroup(
                id = -n.toLong(), name = name, description = "Moved here from your earlier sender rules.", kind = GroupKind.CUSTOM,
                action = if (k.categoryId != null) RuleAction.MOVE_TO_CATEGORY else RuleAction.NO_ACTION, categoryId = k.categoryId,
                enabled = k.enabled, priority = k.priority, allowSender = k.allow, forceKeep = k.keep, stopProcessing = k.stop,
                createdAt = now, modifiedAt = now,
            )
            val seen = HashSet<String>()
            val entries = ArrayList<NumberEntry>()
            for ((rule, es) in list) for ((v, m) in es) {
                val e = NumberEntry(groupId = g.id, value = v, match = m, note = rule.name)
                if (seen.add(m.name + "|" + e.key)) entries += e
            }
            groups += MigratedGroup(g, entries)
        }
        return MigrationPlan(groups, contents, ids)
    }

    private fun senderEntries(r: Rule): List<Pair<String, EntryMatch>> = when (r.type) {
        MatchType.EQUALS -> listOf(r.pattern.trim() to EntryMatch.EXACT)
        MatchType.STARTS_WITH -> listOf(r.pattern.trim() to EntryMatch.STARTS_WITH)
        MatchType.ENDS_WITH -> listOf(r.pattern.trim() to EntryMatch.ENDS_WITH)
        MatchType.CONTAINS -> listOf(r.pattern.trim() to EntryMatch.CONTAINS)
        MatchType.KEYWORDS -> Keywords.split(r.pattern).map { it to EntryMatch.CONTAINS }
        MatchType.REGEX -> listOf(r.pattern.trim() to EntryMatch.REGEX)
    }.filter { it.first.isNotEmpty() }

    private fun toContentRule(r: Rule, now: Long): ContentRule {
        val action = if (r.categoryId != null) RuleAction.MOVE_TO_CATEGORY else RuleAction.NO_ACTION
        val base = ContentRule(
            name = r.name, action = action, categoryId = r.categoryId, enabled = r.enabled, priority = r.priority,
            allowSender = r.allowSender, forceKeep = r.forceKeep, stopProcessing = r.stopProcessing, builtIn = false, createdAt = now, modifiedAt = now,
        )
        return when (r.type) {
            MatchType.KEYWORDS -> base.copy(keywords = Keywords.split(r.pattern))
            MatchType.CONTAINS -> base.copy(phrases = listOf(r.pattern.trim()))
            MatchType.REGEX -> base.copy(regex = r.pattern)
            MatchType.STARTS_WITH -> base.copy(phrases = listOf(r.pattern.trim()), kind = ContentMatchKind.STARTS_WITH)
            MatchType.ENDS_WITH -> base.copy(phrases = listOf(r.pattern.trim()), kind = ContentMatchKind.ENDS_WITH)
            MatchType.EQUALS -> base.copy(phrases = listOf(r.pattern.trim()), kind = ContentMatchKind.EQUALS)
        }
    }
}
