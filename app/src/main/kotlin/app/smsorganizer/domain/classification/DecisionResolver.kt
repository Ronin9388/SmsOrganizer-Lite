package app.smsorganizer.domain.classification

import app.smsorganizer.domain.rules.GroupAction
import app.smsorganizer.domain.rules.GroupOutcome
import app.smsorganizer.domain.rules.RuleSource

/**
 * Turns rule results into final, validated actions. Safety rules live here:
 *  - a conflict never produces an action, it goes to review;
 *  - blocking never comes from AI or learning, only from groups the user filled;
 *  - a category must exist before anything is moved into it;
 *  - nothing is ever deleted: BLOCK and JUNK both end in the recoverable Junk list.
 */
object DecisionResolver {
    fun fromGroups(g: GroupOutcome, validCategories: Set<String>, junkCategoryId: String?): ClassificationResult? {
        if (g.conflict) {
            return ClassificationResult(
                ResolvedAction.REVIEW, null, ClassificationSource.SENDER_GROUP, null,
                g.explanation ?: "Conflicting rules", needsReview = true,
            )
        }
        val src = when (g.source) {
            RuleSource.CONTENT_GROUP -> ClassificationSource.CONTENT_GROUP
            RuleSource.COMBINED_RULE -> ClassificationSource.COMBINED_RULE
            else -> ClassificationSource.SENDER_GROUP
        }
        val why = g.explanation ?: "Matched a rule group"
        val r = when (g.action) {
            GroupAction.BLOCK -> junkResult(ResolvedAction.BLOCK, src, junkCategoryId, why)
            GroupAction.JUNK -> junkResult(ResolvedAction.JUNK, src, junkCategoryId, why)
            GroupAction.MOVE_TO_CATEGORY -> ClassificationResult(ResolvedAction.MOVE_TO_CATEGORY, g.categoryId, src, 1f, why)
            else -> return null
        }
        return sanitize(r, validCategories)
    }

    private fun junkResult(action: ResolvedAction, src: ClassificationSource, junk: String?, why: String) =
        if (junk == null) ClassificationResult(ResolvedAction.REVIEW, null, src, null, "$why, but there is no Junk list to move it to", needsReview = true)
        else ClassificationResult(action, junk, src, 1f, why)

    fun sanitize(r: ClassificationResult, validCategories: Set<String>): ClassificationResult {
        val automatic = r.source == ClassificationSource.AI || r.source == ClassificationSource.LEARNED
        if (r.action == ResolvedAction.BLOCK && automatic) {
            return r.copy(action = ResolvedAction.REVIEW, categoryId = null, needsReview = true, explanation = "Blocking needs your approval. ${r.explanation}")
        }
        val cat = r.categoryId
        if ((r.action == ResolvedAction.MOVE_TO_CATEGORY || r.action == ResolvedAction.JUNK || r.action == ResolvedAction.BLOCK) && (cat == null || cat !in validCategories)) {
            return r.copy(action = ResolvedAction.REVIEW, categoryId = null, needsReview = true, explanation = "${r.explanation}, but its list no longer exists")
        }
        return r
    }
}
