package app.smsorganizer.domain

/**
 * Makes Persian/Arabic text and numbers comparable: Persian and Arabic-Indic digits become 0-9, Arabic ya/kaf become the Persian
 * letters, hamza forms of alef become alef, and invisible joiners / diacritics / tatweel are dropped. Then a rule written as
 * "کد تایید شما" also matches "کد تأیید شما", and "۰۰۰۰" matches "0000".
 */
object Norm {
    fun text(s: String): String {
        var plain = true
        for (c in s) if (c.code > 0x5FF || c.isUpperCase()) { plain = false; break }
        if (plain) return s
        val out = StringBuilder(s.length)
        for (c in s) {
            when (c) {
                in '\u06F0'..'\u06F9' -> out.append('0' + (c - '\u06F0'))
                in '\u0660'..'\u0669' -> out.append('0' + (c - '\u0660'))
                '\u064A', '\u0649' -> out.append('\u06CC')       // Arabic ya / alef maksura -> Persian ya
                '\u0643' -> out.append('\u06A9')                  // Arabic kaf -> Persian kaf
                '\u0623', '\u0625', '\u0671' -> out.append('\u0627') // hamza alef forms -> alef
                '\u200C', '\u200B', '\u200D', '\u0640', '\u061C' -> {}
                in '\u064B'..'\u065F', '\u0670' -> {}
                else -> out.append(c.lowercaseChar())
            }
        }
        return out.toString()
    }

    /** The ways a sender can be written, so "0912", "+98912" and "98912" all line up. Letters-only IDs return just themselves. */
    fun senderForms(sender: String): List<String> {
        val raw = text(sender).trim()
        val digits = raw.filter { it.isDigit() }
        if (digits.length < 5) return listOf(raw)
        val forms = LinkedHashSet<String>()
        forms += raw; forms += digits
        when {
            digits.startsWith("0098") && digits.length > 6 -> { forms += "0" + digits.drop(4); forms += digits.drop(2) }
            digits.startsWith("98") && digits.length > 9 -> forms += "0" + digits.drop(2)
            digits.startsWith("0") && digits.length > 9 && !digits.startsWith("00") -> { forms += "98" + digits.drop(1); forms += "+98" + digits.drop(1) }
        }
        return forms.toList()
    }
}
