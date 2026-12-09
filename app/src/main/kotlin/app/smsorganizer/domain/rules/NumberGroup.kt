package app.smsorganizer.domain

/** Built-in groups can't be deleted, only emptied or switched off. */
enum class GroupKind { BLOCKED, PROMOTIONAL, TRUSTED, CUSTOM }

/** One reusable collection of numbers / sender IDs with one behaviour. */
data class NumberGroup(
    val id: Long = 0,
    val name: String,
    val description: String = "",
    val kind: GroupKind = GroupKind.CUSTOM,
    val action: RuleAction = RuleAction.NO_ACTION,
    val categoryId: String? = null,
    val label: String? = null,
    val enabled: Boolean = true,
    /** Higher wins. */
    val priority: Int = 50,
    /** Extra flags kept from migrated rules; TRUST sets both by itself. */
    val allowSender: Boolean = false,
    val forceKeep: Boolean = false,
    val stopProcessing: Boolean = true,
    val createdAt: Long = 0,
    val modifiedAt: Long = 0,
)

/** How an entry is compared with the sender. EXACT compares normalized identities; the others look at the number as typed. */
enum class EntryMatch { EXACT, STARTS_WITH, CONTAINS, ENDS_WITH, REGEX }

data class NumberEntry(
    val id: Long = 0,
    val groupId: Long,
    /** As the user typed it (shown in lists). */
    val value: String,
    val match: EntryMatch = EntryMatch.EXACT,
    /** Normalized form used for matching and to prevent duplicates inside a group. */
    val key: String = NumberEntries.keyOf(value, match),
    val note: String = "",
)

object NumberEntries {
    /** EXACT entries are stored by sender identity (so 0912…, +98912… and 98912… are one number); others by their normalized text. */
    fun keyOf(value: String, match: EntryMatch): String = when (match) {
        EntryMatch.EXACT -> Senders.core(value.trim())
        EntryMatch.REGEX -> value.trim()
        else -> Norm.text(value.trim())
    }

    /**
     * Parses a pasted list: one entry per line or comma. `0912*` = starts with, `*0000*` = contains, `*99` = ends with,
     * `/regex/` = pattern, anything else = exact. Blank lines and repeated lines are dropped.
     */
    fun parseBulk(text: String): List<Pair<String, EntryMatch>> {
        val out = LinkedHashMap<String, Pair<String, EntryMatch>>()
        for (raw in text.split(Regex("[\\n,،;]"))) {
            val t = raw.trim()
            if (t.isEmpty()) continue
            val e = when {
                t.length > 2 && t.startsWith("/") && t.endsWith("/") -> t.substring(1, t.length - 1) to EntryMatch.REGEX
                t.length > 2 && t.startsWith("*") && t.endsWith("*") -> t.substring(1, t.length - 1).trim() to EntryMatch.CONTAINS
                t.length > 1 && t.endsWith("*") -> t.dropLast(1).trim() to EntryMatch.STARTS_WITH
                t.length > 1 && t.startsWith("*") -> t.drop(1).trim() to EntryMatch.ENDS_WITH
                else -> t to EntryMatch.EXACT
            }
            if (e.first.isEmpty()) continue
            out.putIfAbsent(e.second.name + "|" + keyOf(e.first, e.second), e)
        }
        return out.values.toList()
    }

    /** Text shown back to the user for an entry (the same syntax parseBulk reads). */
    fun display(e: NumberEntry): String = when (e.match) {
        EntryMatch.EXACT -> e.value
        EntryMatch.STARTS_WITH -> e.value + "*"
        EntryMatch.ENDS_WITH -> "*" + e.value
        EntryMatch.CONTAINS -> "*" + e.value + "*"
        EntryMatch.REGEX -> "/" + e.value + "/"
    }
}

/** A sender found in a group. */
data class NumberMatch(val group: NumberGroup, val entry: NumberEntry)

/** Fast lookup over thousands of entries: exact numbers are a hash lookup, only pattern entries are scanned. */
class NumberIndex(groups: List<NumberGroup>, entries: List<NumberEntry>) {
    private val live = groups.filter { it.enabled }.associateBy { it.id }
    private val exact = HashMap<String, MutableList<NumberEntry>>()
    private val patterns = ArrayList<NumberEntry>()
    private val regexes = HashMap<Long, Regex?>()
    val groupById: Map<Long, NumberGroup> = groups.associateBy { it.id }

    init {
        for (e in entries) {
            if (e.groupId !in live) continue
            if (e.match == EntryMatch.EXACT) exact.getOrPut(e.key) { ArrayList(1) } += e else patterns += e
        }
    }

    val isEmpty get() = exact.isEmpty() && patterns.isEmpty()

    fun match(sender: String): List<NumberMatch> {
        val out = ArrayList<NumberMatch>(2)
        exact[Senders.core(sender)]?.forEach { e -> live[e.groupId]?.let { out += NumberMatch(it, e) } }
        if (patterns.isNotEmpty()) {
            val forms = Norm.senderForms(sender)
            for (e in patterns) if (patternMatches(e, forms, sender)) live[e.groupId]?.let { out += NumberMatch(it, e) }
        }
        return out
    }

    fun isListed(sender: String): Boolean = match(sender).isNotEmpty()

    private fun patternMatches(e: NumberEntry, forms: List<String>, raw: String): Boolean = when (e.match) {
        EntryMatch.STARTS_WITH -> e.key.isNotEmpty() && forms.any { it.trim().startsWith(e.key) }
        EntryMatch.ENDS_WITH -> e.key.isNotEmpty() && forms.any { it.trim().endsWith(e.key) }
        EntryMatch.CONTAINS -> e.key.isNotEmpty() && forms.any { it.contains(e.key) }
        EntryMatch.REGEX -> {
            val re = regexes.getOrPut(e.id.takeIf { it != 0L } ?: e.key.hashCode().toLong()) { SafeRegex.compile(e.key, ignoreCase = true) }
            re != null && SafeRegex.find(re, raw)
        }
        EntryMatch.EXACT -> false
    }
}

/** Compiles and runs user regexes without letting a bad pattern freeze the receiver. */
object SafeRegex {
    private const val BUDGET = 200_000
    fun compile(p: String, ignoreCase: Boolean): Regex? =
        try { if (ignoreCase) Regex(p, RegexOption.IGNORE_CASE) else Regex(p) } catch (_: java.util.regex.PatternSyntaxException) { null }

    fun find(re: Regex, text: String): Boolean =
        try { re.containsMatchIn(Budgeted(text, BUDGET)) } catch (_: IllegalStateException) { false }

    private class Budgeted(private val s: CharSequence, private var budget: Int) : CharSequence {
        override val length get() = s.length
        override fun get(index: Int): Char { if (--budget < 0) throw IllegalStateException("regex budget exceeded"); return s[index] }
        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = s.subSequence(startIndex, endIndex)
        override fun toString() = s.toString()
    }
}
