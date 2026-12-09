package app.smsorganizer.domain

/**
 * Who sorts messages that no approved rule decides.
 * AI: the on-device learning and the AI manager may sort them by themselves (also at medium confidence when the policy allows it).
 * BALANCED (default): rules first; learning and AI sort only when they are confident; anything unsure goes to review.
 * MANUAL: rules (and your own earlier choices) sort; everything else waits in New & Unrecognized for you. AI may only suggest.
 */
enum class ClassificationMode { AI, BALANCED, MANUAL }

enum class ConfidenceGrade { AUTO, REVIEW, UNSURE }

/** Starting values, not calibrated probabilities: see ConfidenceCalibrator for what your own outcomes say. */
data class ConfidencePolicy(
    val autoAt: Float = 0.90f,
    val reviewAt: Float = 0.70f,
    /** Also sort automatically between [reviewAt] and [autoAt]. Off by default. */
    val allowMidAuto: Boolean = false,
    /** Confidence needed for the on-device model (learned from your own moves) to sort by itself. */
    val learnAt: Float = 0.85f,
) {
    fun grade(confidence: Float, mode: ClassificationMode): ConfidenceGrade = when {
        mode == ClassificationMode.MANUAL -> if (confidence >= reviewAt) ConfidenceGrade.REVIEW else ConfidenceGrade.UNSURE
        confidence >= autoAt -> ConfidenceGrade.AUTO
        confidence >= reviewAt -> if (allowMidAuto) ConfidenceGrade.AUTO else ConfidenceGrade.REVIEW
        else -> ConfidenceGrade.UNSURE
    }
}
