package app.smsorganizer.domain

import kotlin.math.exp
import kotlin.math.ln

/**
 * Learns from what YOU did: every message you moved by hand (or approved) is a lesson "texts like this belong in that list".
 * A small Naive Bayes over words (Persian and English) plus the sender, trained on the device, never sent anywhere.
 * It only answers when the evidence is clear, so it stays quiet instead of guessing.
 */
class LearnedModel private constructor(
    private val classCount: Map<String, Int>,
    private val wordCount: Map<String, Map<String, Int>>,   // list -> word -> count
    private val wordTotal: Map<String, Int>,
    private val vocab: Int,
    private val total: Int,
) {
    val examples: Int get() = total
    val isEmpty: Boolean get() = total == 0

    fun predict(sender: String, body: String): Suggestion? {
        if (total < MIN_EXAMPLES || classCount.size < 1) return null
        val feats = features(sender, body)
        if (feats.isEmpty()) return null
        // log P(list) + sum log P(word | list), with add-one smoothing
        val scores = classCount.mapValues { (c, n) ->
            val words = wordCount[c].orEmpty(); val denom = (wordTotal[c] ?: 0) + vocab + 1
            var s = ln(n.toDouble() / total)
            for (f in feats) s += ln(((words[f] ?: 0) + 1).toDouble() / denom)
            s
        }
        val best = scores.maxByOrNull { it.value } ?: return null
        val seen = classCount.getValue(best.key)
        if (seen < MIN_PER_LIST) return null
        val denomExp = scores.values.sumOf { exp(it - best.value) }
        val p = (1.0 / denomExp).toFloat()
        // With a single list taught so far, require real overlap with what it was taught (not just "any text").
        if (classCount.size == 1 && feats.count { (wordCount[best.key]?.get(it) ?: 0) > 0 } < 2) return null
        val conf = (p * (1f - 1f / (seen + 1))).coerceIn(0f, 0.97f)
        return Suggestion(best.key, conf, "Learned from how you sorted similar messages")
    }

    class Builder {
        private val classCount = HashMap<String, Int>()
        private val wordCount = HashMap<String, HashMap<String, Int>>()
        private val wordTotal = HashMap<String, Int>()
        private val vocab = HashSet<String>()
        private var total = 0
        fun add(sender: String, body: String, listId: String): Builder {
            val feats = features(sender, body)
            if (feats.isEmpty()) return this
            classCount.merge(listId, 1, Int::plus); total++
            val m = wordCount.getOrPut(listId) { HashMap() }
            for (f in feats) { m.merge(f, 1, Int::plus); wordTotal.merge(listId, 1, Int::plus); vocab += f }
            return this
        }
        fun build() = LearnedModel(classCount, wordCount, wordTotal, vocab.size, total)
    }

    companion object {
        const val MIN_EXAMPLES = 3
        const val MIN_PER_LIST = 2
        private val splitter = Regex("[^\\p{L}]+")

        fun empty() = Builder().build()

        /** Words (3+ letters, digits ignored so codes and amounts don't matter) and the sender itself. */
        fun features(sender: String, body: String): Set<String> {
            val out = LinkedHashSet<String>()
            for (w in Norm.text(body).split(splitter)) if (w.length >= 3) out += w
            val s = Norm.text(sender).trim()
            val digits = s.filter { it.isDigit() }
            out += if (digits.length >= 7) "#" + digits.takeLast(7) else "#$s"
            if (digits.length >= 7) out += "^" + digits.takeLast(10).take(5)   // same prefix, e.g. one operator or company range
            return out
        }
    }
}
