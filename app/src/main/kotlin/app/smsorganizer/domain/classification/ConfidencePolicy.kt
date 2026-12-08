package app.smsorganizer.domain.classification

enum class ConfidenceBand { AUTO, REVIEW, UNRECOGNIZED }

/**
 * Starting values, not calibrated probabilities. 90-100% may be automatic, 70-89% only when [autoMiddleBand] is on, below 70% goes to
 * New & Unrecognized. Confidence alone never authorizes blocking.
 */
data class ConfidencePolicy(
    val autoAt: Float = 0.90f,
    val reviewAt: Float = 0.70f,
    val autoMiddleBand: Boolean = false,
) {
    fun band(confidence: Float): ConfidenceBand = when {
        confidence >= autoAt -> ConfidenceBand.AUTO
        confidence >= reviewAt -> if (autoMiddleBand) ConfidenceBand.AUTO else ConfidenceBand.REVIEW
        else -> ConfidenceBand.UNRECOGNIZED
    }
}
