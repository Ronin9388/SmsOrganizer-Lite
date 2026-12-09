package app.smsorganizer.domain

enum class CombineOp { AND, OR, AND_NOT }

/**
 * A rule that points at existing number groups and content groups. It never copies their numbers or keywords, so editing a group
 * changes every combined rule that uses it.
 *
 * Sender side: the sender is in any of [senderGroupIds], or (when [includeUnknownSenders]) is not known at all.
 * Content side: the message matches any rule of any of [contentGroupIds].
 */
data class CombinedRule(
    val id: Long = 0,
    val name: String,
    val senderGroupIds: List<Long> = emptyList(),
    val includeUnknownSenders: Boolean = false,
    val contentGroupIds: List<Long> = emptyList(),
    val op: CombineOp = CombineOp.AND,
    val priority: Int = 50,
    val action: RuleAction = RuleAction.MOVE_TO_CATEGORY,
    val categoryId: String? = null,
    val label: String? = null,
    val enabled: Boolean = true,
    val allowSender: Boolean = false,
    val forceKeep: Boolean = false,
    val createdAt: Long = 0,
    val modifiedAt: Long = 0,
) {
    val hasSenderSide get() = senderGroupIds.isNotEmpty() || includeUnknownSenders
    val hasContentSide get() = contentGroupIds.isNotEmpty()
}
