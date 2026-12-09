package app.smsorganizer.domain

enum class FeedbackKind { ACCEPTED, CORRECTED, RULE_APPROVED, SUGGESTION_REJECTED }

/** What you did with a classification. Stored locally, never uploaded. */
data class Feedback(
    val id: Long = 0,
    val ts: Long,
    val kind: FeedbackKind,
    val senderCore: String,
    val patternKey: String,
    val fromCategoryId: String?,
    val toCategoryId: String?,
    /** Which suggestion it was about, when it was one ("sender:<core>:<cat>" etc.). */
    val ref: String = "",
)

/** One classification decision and why it was made. */
data class HistoryEntry(
    val id: Long = 0,
    val ts: Long,
    val messageId: Long? = null,
    val senderCore: String,
    val patternKey: String,
    val action: RuleAction,
    val categoryId: String?,
    val source: ClassificationSource,
    val confidence: Float,
    val explanation: String,
    val label: String? = null,
)

enum class SuggestionKind { SENDER_TO_CATEGORY, CONTENT_RULE, BLOCK_SENDER }

/** A proposed reusable rule. Nothing happens until you approve it. */
data class RuleSuggestion(
    val ref: String,
    val kind: SuggestionKind,
    val senderCore: String? = null,
    val keywords: List<String> = emptyList(),
    val categoryId: String? = null,
    val count: Int,
    val reason: String,
)

/** Reusable patterns you approved, so their texts count as familiar from then on. */
class PatternMemory(approved: Map<String, String>) {
    private val map = approved
    fun knows(patternKey: String) = patternKey.isNotEmpty() && patternKey in map
    fun categoryOf(patternKey: String): String? = map[patternKey]
}

object RuleSuggestionEngine {
    const val MIN_COUNT = 3
    const val BLOCK_MIN_COUNT = 5
    private const val CONSISTENT = 0.9

    /**
     * Looks for repeated, consistent decisions:
     * - a sender you keep sorting into the same list, whose other messages go there too, becomes "add to a group";
     * - a kind of text you keep sorting into one list becomes a text rule (also when the sender is mixed);
     * - a sender you keep sending to Junk by hand becomes a "block" suggestion (only ever a suggestion).
     * Senders that send several kinds of message (OTP, ads, receipts) are never suggested as a whole.
     */
    fun suggest(
        feedback: List<Feedback>, history: List<HistoryEntry>, junkCategoryId: String?,
        existingSenderCores: Set<String>, rejectedRefs: Set<String>, knownPatterns: Set<String> = emptySet(),
    ): List<RuleSuggestion> {
        val out = ArrayList<RuleSuggestion>()
        val corrections = feedback.filter { it.kind == FeedbackKind.CORRECTED && it.toCategoryId != null }

        // Senders.
        for ((core, list) in corrections.groupBy { it.senderCore }) {
            if (core.isEmpty() || core in existingSenderCores) continue
            val top = list.groupingBy { it.toCategoryId!! }.eachCount().maxByOrNull { it.value } ?: continue
            if (top.value < MIN_COUNT) continue
            val seen = history.filter { it.senderCore == core && it.categoryId != null }
            val total = seen.size.coerceAtLeast(list.size)
            val same = seen.count { it.categoryId == top.key }.coerceAtLeast(top.value)
            if (same.toDouble() / total < CONSISTENT) continue
            if (top.key == junkCategoryId && top.value >= BLOCK_MIN_COUNT) {
                val ref = "block:$core"
                if (ref !in rejectedRefs) out += RuleSuggestion(ref, SuggestionKind.BLOCK_SENDER, core, emptyList(), top.key, top.value,
                    "You sent this sender to Junk ${top.value} times. Block it?")
            }
            val ref = "sender:$core:${top.key}"
            if (ref !in rejectedRefs) out += RuleSuggestion(ref, SuggestionKind.SENDER_TO_CATEGORY, core, emptyList(), top.key, top.value,
                "You moved this sender to the same list ${top.value} times.")
        }

        // Kinds of text.
        for ((pattern, list) in corrections.filter { it.patternKey.isNotEmpty() }.groupBy { it.patternKey }) {
            if (pattern in knownPatterns) continue
            val top = list.groupingBy { it.toCategoryId!! }.eachCount().maxByOrNull { it.value } ?: continue
            if (top.value < MIN_COUNT) continue
            if (top.value.toDouble() / list.size < CONSISTENT) continue
            val ref = "content:$pattern:${top.key}"
            if (ref in rejectedRefs) continue
            out += RuleSuggestion(ref, SuggestionKind.CONTENT_RULE, null, pattern.split('+'), top.key, top.value,
                "Messages about “${pattern.replace('+', ' ')}” went to the same list ${top.value} times.")
        }
        return out.sortedByDescending { it.count }
    }
}

data class CalibrationBucket(val from: Float, val to: Float, val decisions: Int, val kept: Int) {
    val accuracy get() = if (decisions == 0) 0f else kept.toFloat() / decisions
}
data class CalibrationReport(val buckets: List<CalibrationBucket>, val suggestedAutoAt: Float?, val samples: Int)

/** Compares automatic decisions with what you later did: were they kept or corrected? */
object ConfidenceCalibrator {
    const val MIN_SAMPLES = 20
    /** (confidence of an automatic decision, true when you left it alone). */
    fun calibrate(samples: List<Pair<Float, Boolean>>, targetAccuracy: Float = 0.95f): CalibrationReport {
        val edges = listOf(0.7f, 0.8f, 0.9f, 1.01f)
        val buckets = edges.dropLast(1).indices.map { i ->
            val inB = samples.filter { it.first >= edges[i] && it.first < edges[i + 1] }
            CalibrationBucket(edges[i], minOf(edges[i + 1], 1f), inB.size, inB.count { it.second })
        }
        var suggested: Float? = null
        for (i in edges.dropLast(1).indices) {
            val tail = samples.filter { it.first >= edges[i] }
            if (tail.size >= MIN_SAMPLES && tail.count { it.second }.toFloat() / tail.size >= targetAccuracy) { suggested = edges[i]; break }
        }
        return CalibrationReport(buckets, suggested, samples.size)
    }
}
