package app.smsorganizer.domain.classification

enum class ResolvedAction { BLOCK, JUNK, MOVE_TO_CATEGORY, TRUST, LABEL, NO_ACTION, REVIEW }

enum class ClassificationSource {
    USER_OVERRIDE, PERSON, SENDER_GROUP, CONTENT_GROUP, COMBINED_RULE, LEGACY_RULE, MEMORY, LEARNED, AI, NONE,
}

/** Final, explainable outcome of one classification step. [explanation] is what the user sees as "why". */
data class ClassificationResult(
    val action: ResolvedAction,
    val categoryId: String?,
    val source: ClassificationSource,
    val confidence: Float?,
    val explanation: String,
    val needsReview: Boolean = false,
    val suggestRule: Boolean = false,
)
