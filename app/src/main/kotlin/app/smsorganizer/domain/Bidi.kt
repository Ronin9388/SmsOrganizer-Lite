package app.smsorganizer.domain

/**
 * Helpers for showing mixed Persian / Latin / number text in a right-to-left screen without the order getting scrambled
 * (for example "+98 912 345 6789" or "12:30" inside a Persian sentence, or a trailing "…").
 */
object Bidi {
    const val LRI = '⁦'
    const val PDI = '⁩'

    private fun isRtlLetter(c: Char) = c in '֐'..'ࣿ' || c in 'יִ'..'﷿' || c in 'ﹰ'..'﻿'
    private fun isLatinLetter(c: Char) = c in 'A'..'Z' || c in 'a'..'z'

    fun hasRtl(s: String) = s.any { isRtlLetter(it) }

    /** True when the paragraph should run right-to-left: any Persian/Arabic letter, or no letters at all (numbers and symbols only). */
    fun isRtlParagraph(s: String): Boolean {
        if (hasRtl(s)) return true
        return s.none { isLatinLetter(it) }
    }

    // Latin, Persian (\u06F0-\u06F9) and Arabic-Indic (\u0660-\u0669) digits; a trailing % or \u066A stays with its number.
    private const val D = "0-9\u06F0-\u06F9\u0660-\u0669"
    private val numberRun = Regex("""\+?\(?[$D](?:[$D \-().:/,]*[$D])?[%\u066A]?""")

    /** Keeps every number (phone numbers with "+", digits separated by spaces, times, dates) in its own left-to-right island. */
    fun isolateNumbers(s: String): String {
        if (s.none { it.isDigit() }) return s
        return numberRun.replace(s) { LRI + it.value + PDI }
    }

    /** Text for an RTL paragraph: numbers isolated. Idempotent. */
    fun forRtl(s: String): String = if (s.contains(LRI)) s else isolateNumbers(s)
}
