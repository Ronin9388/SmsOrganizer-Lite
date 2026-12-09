package app.smsorganizer.domain

/** A reusable collection of content rules ("Financial Messages", "Advertising", "Verification"). */
data class ContentGroup(
    val id: Long = 0,
    val name: String,
    val description: String = "",
    val enabled: Boolean = true,
)

/** How the typed terms are compared. TERMS is the normal mode; the others keep older single-pattern rules working exactly as before. */
enum class ContentMatchKind { TERMS, STARTS_WITH, ENDS_WITH, EQUALS }

/** A rule about what a message says. Independent of phone numbers: it works for any sender, including unknown ones. */
data class ContentRule(
    val id: Long = 0,
    val groupId: Long? = null,
    val name: String,
    val keywords: List<String> = emptyList(),
    val phrases: List<String> = emptyList(),
    val excluded: List<String> = emptyList(),
    val regex: String? = null,
    /** ALL terms must match (otherwise ANY term is enough). */
    val matchAll: Boolean = false,
    val caseSensitive: Boolean = false,
    val wholeWord: Boolean = false,
    val kind: ContentMatchKind = ContentMatchKind.TERMS,
    val action: RuleAction = RuleAction.NO_ACTION,
    val categoryId: String? = null,
    val label: String? = null,
    val enabled: Boolean = true,
    val priority: Int = 50,
    val allowSender: Boolean = false,
    val forceKeep: Boolean = false,
    val stopProcessing: Boolean = true,
    val builtIn: Boolean = false,
    val createdAt: Long = 0,
    val modifiedAt: Long = 0,
) {
    val hasTerms get() = keywords.isNotEmpty() || phrases.isNotEmpty() || !regex.isNullOrBlank()
}

/** Compiled matcher for one content rule. */
class ContentMatcher(private val r: ContentRule) {
    private val nKeywords = r.keywords.map { Norm.text(it) }.filter { it.isNotEmpty() }
    private val nPhrases = r.phrases.map { Norm.text(it.trim()) }.filter { it.isNotEmpty() }
    private val nExcluded = r.excluded.map { Norm.text(it) }.filter { it.isNotEmpty() }
    private val re: Regex? = r.regex?.takeIf { it.isNotBlank() }?.let { SafeRegex.compile(it, ignoreCase = !r.caseSensitive) }
    private val regexBroken = !r.regex.isNullOrBlank() && re == null

    private fun has(hay: String, rawHay: String, term: String, rawTerm: String): Boolean {
        if (r.caseSensitive) return containsTerm(rawHay, rawTerm.trim())
        return containsTerm(hay, term)
    }

    private fun containsTerm(hay: String, t: String): Boolean {
        if (t.isEmpty()) return false
        if (!r.wholeWord) return hay.contains(t)
        var from = 0
        while (true) {
            val i = hay.indexOf(t, from)
            if (i < 0) return false
            val before = if (i == 0) ' ' else hay[i - 1]
            val after = if (i + t.length >= hay.length) ' ' else hay[i + t.length]
            if (!before.isLetterOrDigit() && !after.isLetterOrDigit()) return true
            from = i + 1
        }
    }

    fun matches(bodyNorm: String, bodyRaw: String): Boolean {
        if (!r.hasTerms || regexBroken) return false
        if (nExcluded.isNotEmpty() && r.excluded.indices.any { i ->
                val raw = r.excluded[i]; val n = Norm.text(raw)
                n.isNotEmpty() && has(bodyNorm, bodyRaw, n, raw)
            }) return false
        return when (r.kind) {
            ContentMatchKind.STARTS_WITH -> nPhrases.any { bodyNorm.trim().startsWith(it) }
            ContentMatchKind.ENDS_WITH -> nPhrases.any { bodyNorm.trim().endsWith(it) }
            ContentMatchKind.EQUALS -> nPhrases.any { bodyNorm.trim() == it }
            ContentMatchKind.TERMS -> {
                val tests = ArrayList<Boolean>()
                r.keywords.forEach { k -> val n = Norm.text(k); if (n.isNotEmpty()) tests += has(bodyNorm, bodyRaw, n, k) }
                r.phrases.forEach { p -> val n = Norm.text(p.trim()); if (n.isNotEmpty()) tests += has(bodyNorm, bodyRaw, n, p) }
                if (re != null) tests += SafeRegex.find(re, bodyRaw)
                if (tests.isEmpty()) false else if (r.matchAll) tests.all { it } else tests.any { it }
            }
        }
    }
}
