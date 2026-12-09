package app.smsorganizer.domain

import java.util.regex.PatternSyntaxException

/** Evaluates user + built-in rules. Pure Kotlin: no Android imports, fully unit-testable. */
class RuleEngine(rules: List<Rule>) {
    private val active = rules.filter { it.enabled }
        .sortedWith(compareByDescending<Rule> { it.priority }.thenBy { it.id })
    private val regexes = HashMap<Rule, Regex?>()

    data class Outcome(
        val categoryId: String? = null,
        val ruleId: Long? = null,
        val allowSender: Boolean = false,
        val forceKeep: Boolean = false,
        val matchedIds: List<Long> = emptyList(),
        /** Priority of the rule that chose the list (0 when none did). */
        val priority: Int = 0,
        val ruleName: String = "",
    )

    private val keywordCache = HashMap<Rule, List<String>>()
    private val patternCache = HashMap<Rule, String>()
    private fun kw(r: Rule) = keywordCache.getOrPut(r) { Keywords.split(r.pattern).map { Norm.text(it) } }
    private fun pat(r: Rule) = patternCache.getOrPut(r) { Norm.text(r.pattern.trim()) }

    fun evaluate(sender: String, body: String): Outcome {
        var cat: String? = null
        var ruleId: Long? = null
        var prio = 0
        var ruleName = ""
        var allow = false
        var keep = false
        val ids = mutableListOf<Long>()
        val forms = Norm.senderForms(sender)
        val bodyN = Norm.text(body)
        for (r in active) {
            if (!matchesN(r, forms, bodyN, body)) continue
            ids += r.id
            if (cat == null && r.categoryId != null) { cat = r.categoryId; ruleId = r.id; prio = r.priority; ruleName = r.name }
            allow = allow || r.allowSender
            keep = keep || r.forceKeep
            if (r.stopProcessing && cat != null) break
        }
        return Outcome(cat, ruleId, allow, keep, ids, prio, ruleName)
    }

    fun matches(r: Rule, sender: String, body: String): Boolean = matchesN(r, Norm.senderForms(sender), Norm.text(body), body)

    /**
     * SENDER rules look at the number as you'd type it: "starts with 0912", "contains 0000", "ends with 99" (Persian digits work too).
     * BODY rules look at the message text. Everything ignores case and Persian/Arabic spelling variants.
     */
    private fun matchesN(r: Rule, senderForms: List<String>, bodyN: String, bodyRaw: String): Boolean {
        val targets = if (r.field == MatchField.SENDER) senderForms else listOf(bodyN)
        return when (r.type) {
            MatchType.KEYWORDS -> kw(r).any { w -> targets.any { it.contains(w) } }
            MatchType.CONTAINS -> pat(r).let { p -> p.isNotEmpty() && targets.any { it.contains(p) } }
            MatchType.STARTS_WITH -> pat(r).let { p -> p.isNotEmpty() && targets.any { it.trim().startsWith(p) } }
            MatchType.ENDS_WITH -> pat(r).let { p -> p.isNotEmpty() && targets.any { it.trim().endsWith(p) } }
            MatchType.EQUALS -> pat(r).let { p -> targets.any { it.trim() == p } }
            MatchType.REGEX -> {
                val re = regexes.getOrPut(r) { compile(r.pattern) } ?: return false
                val raw = if (r.field == MatchField.SENDER) senderForms.first() else bodyRaw
                try { re.containsMatchIn(Budgeted(raw, REGEX_BUDGET)) } catch (_: IllegalStateException) { false }
            }
        }
    }

    companion object {
        private const val REGEX_BUDGET = 200_000

        private fun compile(p: String): Regex? =
            try { Regex(p, RegexOption.IGNORE_CASE) } catch (_: PatternSyntaxException) { null }

        /** Returns an error message, or null when the pattern is valid. */
        fun validateRegex(p: String): String? =
            try { Regex(p); null } catch (e: PatternSyntaxException) { e.description ?: "Invalid pattern" }
    }

    /** Aborts runaway (catastrophic-backtracking) user regexes instead of freezing the receiver. */
    private class Budgeted(private val s: CharSequence, private var budget: Int) : CharSequence {
        override val length get() = s.length
        override fun get(index: Int): Char {
            if (--budget < 0) throw IllegalStateException("regex budget exceeded")
            return s[index]
        }
        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = s.subSequence(startIndex, endIndex)
        override fun toString() = s.toString()
    }
}

/** Keyword lists are typed separated by commas (the Persian comma and new lines work too). Blank entries are ignored. */
object Keywords {
    private val sep = Regex("[,\u060C;\\n]")
    fun split(raw: String): List<String> = raw.split(sep).map { it.trim() }.filter { it.isNotEmpty() }
    fun join(words: List<String>): String = words.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(",")
}

object DefaultRules {
    const val BANK_RULE_NAME = "Word \"bank\""

    private fun r(name: String, pat: String, cat: String, prio: Int) =
        Rule(name = name, field = MatchField.BODY, type = MatchType.REGEX, pattern = pat, categoryId = cat, priority = prio, builtIn = true)

    /** Every message that contains the word "bank" goes to Finance (editable, deletable, priority above the OTP rule). */
    fun bankRule() = Rule(name = BANK_RULE_NAME, field = MatchField.BODY, type = MatchType.KEYWORDS, pattern = "bank,\u0628\u0627\u0646\u06A9",
        categoryId = Cats.FINANCE, priority = 110, builtIn = true)

    const val PERSIAN_OTP_RULE_NAME = "Persian code words"
    /** "رمز یک بار مصرف" in every common spelling (with/without space, Arabic or Persian ye), plus the usual code words. */
    val PERSIAN_OTP_WORDS: String = listOf(
        "\u06A9\u062F \u062A\u0627\u06CC\u06CC\u062F", "\u0631\u0645\u0632 \u06CC\u06A9 \u0628\u0627\u0631 \u0645\u0635\u0631\u0641", "\u0631\u0645\u0632 \u06CC\u06A9\u0628\u0627\u0631 \u0645\u0635\u0631\u0641",
        "\u0631\u0645\u0632 \u06CC\u06A9\u0628\u0627\u0631\u0645\u0635\u0631\u0641", "\u06A9\u062F \u06CC\u06A9 \u0628\u0627\u0631 \u0645\u0635\u0631\u0641", "\u06A9\u062F \u06CC\u06A9\u0628\u0627\u0631 \u0645\u0635\u0631\u0641",
        "\u0631\u0645\u0632 \u0639\u0628\u0648\u0631 \u06CC\u06A9 \u0628\u0627\u0631 \u0645\u0635\u0631\u0641", "\u0631\u0645\u0632 \u0639\u0628\u0648\u0631 \u06CC\u06A9\u0628\u0627\u0631 \u0645\u0635\u0631\u0641",
        "\u0631\u0645\u0632 \u067E\u0648\u06CC\u0627", "\u06A9\u062F \u0641\u0639\u0627\u0644\u0633\u0627\u0632\u06CC", "\u06A9\u062F \u0641\u0639\u0627\u0644 \u0633\u0627\u0632\u06CC", "\u06A9\u062F \u0648\u0631\u0648\u062F", "\u0631\u0645\u0632 \u0648\u0631\u0648\u062F",
    ).joinToString(", ")

    /** Texts saying "your verification code" in Persian go to OTPs. Typed as separate words, so you can add yours. */
    fun persianOtpRule() = Rule(name = PERSIAN_OTP_RULE_NAME, field = MatchField.BODY, type = MatchType.KEYWORDS,
        pattern = PERSIAN_OTP_WORDS,
        categoryId = Cats.OTP, priority = 105, builtIn = true)

    fun all(): List<Rule> = listOf(
        bankRule(),
        persianOtpRule(),
        r("OTP codes", "\\b(otp|one[- ]time (password|pin)|verification code|passcode|security code|login code)\\b", Cats.OTP, 100),
        r("Bank & payments", "\\b(debited|credited|a/c|acct|avl\\.? ?bal|upi|txn|withdrawn|spent|imps|neft)\\b", Cats.FINANCE, 80),
        r("Bills & reminders", "\\b(bill|due (on|by|date)|invoice|statement|recharge|expires?|premium|emi|outstanding)\\b", Cats.BILLS, 70),
        r("Promotions", "(\\d+% ?off|\\bsale\\b|\\boffer\\b|cashback|discount|coupon|voucher|free gift|limited time|shop now|bit\\.ly|tinyurl|t&c apply|unsubscribe)", Cats.PROMO, 60),
    )
}
