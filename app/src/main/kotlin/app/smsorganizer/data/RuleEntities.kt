package app.smsorganizer.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.smsorganizer.domain.rules.CombineOp
import app.smsorganizer.domain.rules.CombinedRule
import app.smsorganizer.domain.rules.ContentGroup
import app.smsorganizer.domain.rules.ContentRule
import app.smsorganizer.domain.rules.GroupAction
import app.smsorganizer.domain.rules.NumberGroup

@Entity(tableName = "number_groups")
data class NumberGroupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String,
    val action: String,
    val categoryId: String?,
    val label: String?,
    val enabled: Boolean,
    val builtIn: Boolean,
    val priority: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

/** One number / short code / sender ID inside a group. [entryKey] is the normalized identity (see NumberKey). */
@Entity(
    tableName = "number_entries",
    indices = [Index("entryKey"), Index(value = ["groupId", "entryKey"], unique = true)],
)
data class NumberEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val groupId: Long,
    val display: String,
    val entryKey: String,
    val addedAt: Long,
)

@Entity(tableName = "content_groups")
data class ContentGroupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String,
    val action: String,
    val categoryId: String?,
    val enabled: Boolean,
    val builtIn: Boolean,
    val priority: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "content_rules", indices = [Index("groupId")])
data class ContentRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val groupId: Long,
    val name: String,
    /** One entry per line. */
    val keywords: String,
    val phrases: String,
    val excluded: String,
    val regex: String,
    val matchAll: Boolean,
    val caseSensitive: Boolean,
    val wholeWord: Boolean,
    val enabled: Boolean,
    val categoryId: String?,
)

@Entity(tableName = "combined_rules")
data class CombinedRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Comma separated group ids. */
    val senderGroupIds: String,
    val contentGroupIds: String,
    val unknownSender: Boolean,
    val op: String,
    val priority: Int,
    val action: String,
    val categoryId: String?,
    val enabled: Boolean,
)

/**
 * The New & Unrecognized queue. One row per unknown sender (patternKey = ""), and one row per (known sender, unfamiliar pattern).
 * Messages never create extra rows: they only raise [messageCount].
 */
@Entity(
    tableName = "discovery_observations",
    indices = [Index(value = ["senderKey", "patternKey"], unique = true), Index("status")],
)
data class DiscoveryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String,
    val senderKey: String,
    /** The sender as it appeared (for display). */
    val sender: String,
    val patternKey: String,
    /** Content patterns seen from this sender, one per line (sender rows only). */
    val patterns: String,
    val messageCount: Int,
    val firstSeen: Long,
    val lastSeen: Long,
    /** One short example. Cleared when the item is resolved. */
    val example: String?,
    val aiCategoryId: String?,
    val aiConfidence: Float,
    val userCategoryId: String?,
    val status: String,
    val resolution: String?,
    val resolvedAt: Long?,
)

/** Classification Control settings (mode, confidence policy, one-time migration flags). */
@Entity(tableName = "classification_settings")
data class ClassificationSettingEntity(
    @PrimaryKey val settingKey: String,
    val settingValue: String,
)

private fun parseAction(s: String): GroupAction = runCatching { GroupAction.valueOf(s) }.getOrDefault(GroupAction.NONE)
private fun lines(s: String): List<String> = s.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
private fun ids(s: String): Set<Long> = s.split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()

fun NumberGroupEntity.toDomain() = NumberGroup(id, name, description, parseAction(action), categoryId, label, enabled, builtIn, priority, createdAt, updatedAt)
fun NumberGroup.toEntity() = NumberGroupEntity(id, name, description, action.name, categoryId, label, enabled, builtIn, priority, createdAt, updatedAt)

fun ContentGroupEntity.toDomain() = ContentGroup(id, name, description, parseAction(action), categoryId, enabled, builtIn, priority, createdAt, updatedAt)
fun ContentGroup.toEntity() = ContentGroupEntity(id, name, description, action.name, categoryId, enabled, builtIn, priority, createdAt, updatedAt)

fun ContentRuleEntity.toDomain() = ContentRule(
    id, groupId, name, lines(keywords), lines(phrases), lines(excluded), regex, matchAll, caseSensitive, wholeWord, enabled, categoryId,
)

fun ContentRule.toEntity() = ContentRuleEntity(
    id, groupId, name, keywords.joinToString("\n"), phrases.joinToString("\n"), excluded.joinToString("\n"), regex,
    matchAll, caseSensitive, wholeWord, enabled, categoryId,
)

fun CombinedRuleEntity.toDomain() = CombinedRule(
    id, name, ids(senderGroupIds), ids(contentGroupIds), unknownSender,
    runCatching { CombineOp.valueOf(op) }.getOrDefault(CombineOp.SENDER_AND_CONTENT), priority, parseAction(action), categoryId, enabled,
)

fun CombinedRule.toEntity() = CombinedRuleEntity(
    id, name, senderGroupIds.joinToString(","), contentGroupIds.joinToString(","), unknownSender, op.name, priority, action.name, categoryId, enabled,
)
