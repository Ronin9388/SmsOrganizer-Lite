package app.smsorganizer.domain.classification

import app.smsorganizer.domain.AiMode

/**
 * Central coordinator: decides which source is permitted to classify what no approved rule resolved.
 * Existing explicit user decisions, people, approved rules and sender memory are never affected by the mode.
 */
class ClassificationController(
    val mode: ClassificationMode = ClassificationMode.BALANCED,
    val policy: ConfidencePolicy = ConfidencePolicy(),
) {
    /** Anything that sorts a message without asking you (learned moves, AI). Off in Manual mode. */
    fun mayAutoApply(): Boolean = mode != ClassificationMode.MANUAL

    /**
     * May an AI result be applied silently?
     *  - MANUAL: never, AI can only suggest.
     *  - AI: yes when the confidence policy says AUTO.
     *  - BALANCED: only when you configured AI to act automatically and the confidence reaches your threshold (and is not below the review floor).
     */
    fun allowsAutoApply(confidence: Float, configuredAiMode: AiMode, configuredThreshold: Float): Boolean = when (mode) {
        ClassificationMode.MANUAL -> false
        ClassificationMode.AI -> policy.band(confidence) == ConfidenceBand.AUTO
        ClassificationMode.BALANCED ->
            configuredAiMode == AiMode.AUTO && confidence >= configuredThreshold && policy.band(confidence) != ConfidenceBand.UNRECOGNIZED
    }
}
