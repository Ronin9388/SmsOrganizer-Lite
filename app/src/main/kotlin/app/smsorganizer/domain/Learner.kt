package app.smsorganizer.domain

import kotlin.math.ln

/**
 * A tiny on-device Naive Bayes learner. Every time you move a message (or approve an AI suggestion) it is trained
 * with the words of that message, the sender and the sender's number prefix. Later, similar messages are routed
 * the way you did it. Works for English and Persian because tokens go through [TextNorm]. Pure Kotlin.
 */
class LearnedModel private constructor(
    private val docs: MutableMap<String, Int>,
    private val counts: MutableMap<String, MutableMap<String, Int>>,
) {
    constructor() : this(HashMap(), HashMap())

    val totalDocs get() = docs.values.sum()
    fun isEmpty() = docs.isEmpty()
    fun forget() { docs.clear(); counts.clear() }
    fun examples(categoryId: String) = docs[categoryId] ?: 0

    fun train(categoryId: String, sender: String, body: String) {
        docs[categoryId] = (docs[categoryId] ?: 0) + 1
        val m = counts.getOrPut(categoryId) { HashMap() }
        for (t in tokens(sender, body)) m[t] = (m[t] ?: 0) + 1
    }

    /** Removes what a deleted list taught, so it can never be suggested again. */
    fun dropCategory(categoryId: String) { docs.remove(categoryId); counts.remove(categoryId) }

    data class Guess(val categoryId: String, val confidence: Float, val examples: Int)

    /** Null when nothing has been learned yet or there is no clear winner. [allowed] limits answers to lists that still exist. */
    fun predict(sender: String, body: String, allowed: Set<String>? = null): Guess? {
        val cats = docs.keys.filter { allowed == null || it in allowed }
        if (cats.isEmpty()) return null
        val toks = tokens(sender, body).toSet()
        if (toks.isEmpty()) return null
        val vocab = counts.values.flatMapTo(HashSet()) { it.keys }.size + 1
        val total = cats.sumOf { docs.getValue(it) }.toDouble()
        val scores = cats.map { c ->
            val m = counts[c].orEmpty()
            val n = m.values.sum().toDouble()
            var s = ln(docs.getValue(c) / total)
            for (t in toks) s += ln(((m[t] ?: 0) + 0.5) / (n + 0.5 * vocab))
            c to s
        }.sortedByDescending { it.second }
        val best = scores[0]
        val exp = scores.sumOf { Math.exp(it.second - best.second) }
        val p = (1.0 / exp).toFloat()
        // Few examples never decide alone: confidence is capped until the list has been taught a few times.
        val ex = docs.getValue(best.first)
        val cap = when { ex >= 5 -> 0.97f; ex >= 3 -> 0.92f; ex >= 2 -> 0.8f; else -> 0.6f }
        return Guess(best.first, minOf(p, cap), ex)
    }

    fun serialize(): String = buildString {
        for ((c, n) in docs) {
            append("D\t").append(c).append('\t').append(n).append('\n')
            val m = counts[c] ?: continue
            for ((t, k) in m) if (k >= 1) append("T\t").append(c).append('\t').append(t).append('\t').append(k).append('\n')
        }
    }

    companion object {
        private const val MAX_TOKENS_PER_LIST = 4000

        fun parse(text: String): LearnedModel {
            val d = HashMap<String, Int>(); val c = HashMap<String, MutableMap<String, Int>>()
            for (line in text.lineSequence()) {
                val p = line.split('\t')
                when {
                    p.size == 3 && p[0] == "D" -> p[2].toIntOrNull()?.let { d[p[1]] = it }
                    p.size == 4 && p[0] == "T" -> p[3].toIntOrNull()?.let { c.getOrPut(p[1]) { HashMap() }[p[2]] = it }
                }
            }
            val model = LearnedModel(d, c)
            model.trim()
            return model
        }

        /** Words, plus the sender (number prefix for phones, whole ID for names). Digits inside a message become "#" so codes don't matter. */
        fun tokens(sender: String, body: String): List<String> {
            val out = ArrayList<String>()
            val core = Senders.core(sender)
            if (core.isNotEmpty()) {
                out += "s:$core"
                if (Senders.kind(sender) == SenderKind.PERSON && core.length >= 10) { out += "p:" + core.take(4); out += "p:" + core.take(6) }
            }
            val norm = TextNorm.normalize(body)
            val sb = StringBuilder()
            fun flush() { if (sb.isNotEmpty()) { val w = sb.toString(); if (w.length in 2..24 || w == "#") out += w; sb.clear() } }
            var digitRun = false
            for (ch in norm) {
                if (ch.isDigit()) { if (!digitRun) { flush(); out += "#"; digitRun = true }; continue }
                digitRun = false
                if (ch.isLetter() || ch == '%') sb.append(ch) else flush()
            }
            flush()
            return out.take(120)
        }
    }

    private fun trim() {
        for ((_, m) in counts) if (m.size > MAX_TOKENS_PER_LIST) {
            val keep = m.entries.sortedByDescending { it.value }.take(MAX_TOKENS_PER_LIST)
            m.clear(); keep.forEach { m[it.key] = it.value }
        }
    }
}
