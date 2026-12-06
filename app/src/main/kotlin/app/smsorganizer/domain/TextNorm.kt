package app.smsorganizer.domain

import java.util.Locale

/**
 * Makes English and Persian text comparable. Rules, keywords and the learner all go through here, so
 * "کد تأیید شما", "کد تایید شما" and "كد تاييد شما" are the same text, and ۰۰۰۰ equals 0000.
 * Pure Kotlin, no Android imports.
 */
object TextNorm {
    /** Persian (U+06F0..06F9) and Arabic-Indic (U+0660..0669) digits become 0-9. Everything else is untouched. */
    fun asciiDigits(s: String): String {
        if (s.none { it in '۰'..'۹' || it in '٠'..'٩' }) return s
        return buildString(s.length) {
            for (c in s) append(when (c) {
                in '۰'..'۹' -> '0' + (c - '۰')
                in '٠'..'٩' -> '0' + (c - '٠')
                else -> c
            })
        }
    }

    /** Lower-case, Persian/Arabic letter variants unified, digits to ASCII, half-spaces to spaces, extra spaces removed. */
    fun normalize(s: String): String {
        val sb = StringBuilder(s.length)
        var lastSpace = true
        for (raw in s) {
            val c: Char = when (raw) {
                in '۰'..'۹' -> '0' + (raw - '۰')
                in '٠'..'٩' -> '0' + (raw - '٠')
                'ي', 'ى' -> 'ی'          // ي ى -> ی
                'ك' -> 'ک'                      // ك -> ک
                'ة', 'ۀ' -> 'ه'            // ة ۀ -> ه
                'أ', 'إ', 'ٱ' -> 'ا'  // أ إ ٱ -> ا
                '‌', ' ', ' ', ' ' -> ' '
                else -> raw
            }
            // Dropped completely: tatweel, Arabic diacritics, joiners and direction marks.
            if (c == 'ـ' || c in 'ً'..'ٟ' || c == 'ٰ' || c == '‍' || c == '‎' || c == '‏' || c == '؜') continue
            if (c.isWhitespace()) { if (!lastSpace) sb.append(' '); lastSpace = true; continue }
            lastSpace = false
            sb.append(c.lowercaseChar())
        }
        return sb.toString().trimEnd().lowercase(Locale.ROOT)
    }

    /** Only the digits of [s] (Persian digits count), e.g. "+98 (912) ۰۰۰-۱۲۳" -> "989120001 23" without the space. */
    fun digitsOnly(s: String): String = buildString { for (c in asciiDigits(s)) if (c in '0'..'9') append(c) }

    /** Splits a comma-separated list (English or Persian comma, semicolon, new line) and normalizes every entry. */
    fun terms(raw: String): List<String> = Keywords.split(raw).map { normalize(it) }.filter { it.isNotEmpty() }
}

/** How a sender number can be written, so "0912", "912" and "+98912" are all found by the same rule. */
object SenderNumber {
    /** Every spelling of the sender's digits worth comparing at the start (international, national, without 00). */
    fun forms(sender: String): List<String> {
        val d = TextNorm.digitsOnly(sender)
        if (d.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        out += d
        val noZeros = if (d.startsWith("00")) d.drop(2) else d
        out += noZeros
        // Iran: +98 912 xxx xxxx is also written 0912 xxx xxxx or 912 xxx xxxx.
        if (noZeros.startsWith("98") && noZeros.length >= 11) { val n = noZeros.drop(2); out += n; out += "0$n" }
        if (noZeros.length > 10) out += noZeros.takeLast(10)
        return out.toList()
    }

    fun starts(sender: String, prefix: String): Boolean {
        val p = TextNorm.digitsOnly(prefix); if (p.isEmpty()) return false
        return forms(sender).any { it.startsWith(p) }
    }

    fun contains(sender: String, part: String): Boolean {
        val p = TextNorm.digitsOnly(part); if (p.isEmpty()) return false
        return TextNorm.digitsOnly(sender).contains(p)
    }

    fun ends(sender: String, suffix: String): Boolean {
        val p = TextNorm.digitsOnly(suffix); if (p.isEmpty()) return false
        return TextNorm.digitsOnly(sender).endsWith(p)
    }
}

/** Plain colour maths, kept here so it can be tested without Android. */
object ColorMath {
    /** [hue] 0..360, [s] and [v] 0..1. Returns red, green, blue in 0..1. */
    fun hsv(hue: Float, s: Float, v: Float): FloatArray {
        val h = ((hue % 360f) + 360f) % 360f / 60f
        val c = v * s
        val x = c * (1f - kotlin.math.abs(h % 2f - 1f))
        val m = v - c
        val (r, g, b) = when (h.toInt()) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return floatArrayOf(r + m, g + m, b + m)
    }
}
