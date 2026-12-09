package app.smsorganizer.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import app.smsorganizer.domain.*
import kotlinx.coroutines.flow.Flow

private fun enumOr(name: String, d: RuleAction) = runCatching { RuleAction.valueOf(name) }.getOrDefault(d)
private const val SEP = "\u001F"
private fun List<String>.pack() = joinToString(SEP)
private fun String.unpack(): List<String> = if (isEmpty()) emptyList() else split(SEP)

// ---------------------------------------------------------------- number groups
@Entity(tableName = "number_groups")
data class NumberGroupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String, val description: String, val kind: String, val action: String, val categoryId: String?, val label: String?,
    val enabled: Boolean, val priority: Int, val allowSender: Boolean, val forceKeep: Boolean, val stopProcessing: Boolean,
    val createdAt: Long, val modifiedAt: Long,
)

@Entity(
    tableName = "number_entries",
    indices = [Index("groupId"), Index(value = ["groupId", "match", "key"], unique = true)],
)
data class NumberEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val groupId: Long, val value: String,
    @ColumnInfo(name = "match") val matchType: String,
    val key: String, val note: String,
)

fun NumberGroupEntity.toDomain() = NumberGroup(
    id, name, description, runCatching { GroupKind.valueOf(kind) }.getOrDefault(GroupKind.CUSTOM), enumOr(action, RuleAction.NO_ACTION),
    categoryId, label, enabled, priority, allowSender, forceKeep, stopProcessing, createdAt, modifiedAt,
)
fun NumberGroup.toEntity() = NumberGroupEntity(id, name, description, kind.name, action.name, categoryId, label, enabled, priority, allowSender, forceKeep, stopProcessing, createdAt, modifiedAt)
fun NumberEntryEntity.toDomain() = NumberEntry(id, groupId, value, runCatching { EntryMatch.valueOf(matchType) }.getOrDefault(EntryMatch.EXACT), key, note)
fun NumberEntry.toEntity() = NumberEntryEntity(id, groupId, value, match.name, key, note)

@Dao
interface NumberGroupDao {
    @Query("SELECT * FROM number_groups ORDER BY priority DESC, id") fun observeGroups(): Flow<List<NumberGroupEntity>>
    @Query("SELECT * FROM number_groups") suspend fun groups(): List<NumberGroupEntity>
    @Query("SELECT * FROM number_entries") suspend fun entries(): List<NumberEntryEntity>
    @Query("SELECT * FROM number_entries WHERE groupId=:g ORDER BY value COLLATE NOCASE LIMIT :limit OFFSET :offset")
    suspend fun page(g: Long, limit: Int, offset: Int): List<NumberEntryEntity>
    @Query("SELECT * FROM number_entries WHERE groupId=:g AND (value LIKE '%' || :q || '%' OR note LIKE '%' || :q || '%') ORDER BY value COLLATE NOCASE LIMIT :limit")
    suspend fun search(g: Long, q: String, limit: Int): List<NumberEntryEntity>
    @Query("SELECT groupId, COUNT(*) AS n FROM number_entries GROUP BY groupId") fun observeCounts(): Flow<List<GroupCount>>
    @Query("SELECT COUNT(*) FROM number_entries WHERE groupId=:g") suspend fun count(g: Long): Int
    @Insert suspend fun insertGroup(g: NumberGroupEntity): Long
    @Update suspend fun updateGroup(g: NumberGroupEntity)
    @Query("DELETE FROM number_groups WHERE id=:id") suspend fun deleteGroup(id: Long)
    @Query("DELETE FROM number_entries WHERE groupId=:id") suspend fun deleteEntriesOf(id: Long)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertEntries(e: List<NumberEntryEntity>): List<Long>
    @Query("DELETE FROM number_entries WHERE id IN (:ids)") suspend fun deleteEntries(ids: List<Long>)
    @Query("UPDATE OR IGNORE number_entries SET groupId=:to WHERE id IN (:ids)") suspend fun moveEntries(ids: List<Long>, to: Long)
    @Query("UPDATE OR IGNORE number_entries SET groupId=:to WHERE groupId=:from") suspend fun moveAll(from: Long, to: Long)
    @Query("UPDATE number_entries SET note=:note WHERE id=:id") suspend fun setNote(id: Long, note: String)
}
data class GroupCount(val groupId: Long, val n: Int)

// ---------------------------------------------------------------- content rules
@Entity(tableName = "content_groups")
data class ContentGroupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String, val description: String, val enabled: Boolean, val createdAt: Long,
)

@Entity(tableName = "content_rules", indices = [Index("groupId")])
data class ContentRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val groupId: Long?, val name: String, val keywords: String, val phrases: String, val excluded: String, val regex: String?,
    val matchAll: Boolean, val caseSensitive: Boolean, val wholeWord: Boolean, val kind: String, val action: String,
    val categoryId: String?, val label: String?, val enabled: Boolean, val priority: Int, val allowSender: Boolean,
    val forceKeep: Boolean, val stopProcessing: Boolean, val builtIn: Boolean, val createdAt: Long, val modifiedAt: Long,
)

fun ContentGroupEntity.toDomain() = ContentGroup(id, name, description, enabled)
fun ContentGroup.toEntity() = ContentGroupEntity(id, name, description, enabled, 0)
fun ContentRuleEntity.toDomain() = ContentRule(
    id, groupId, name, keywords.unpack(), phrases.unpack(), excluded.unpack(), regex, matchAll, caseSensitive, wholeWord,
    runCatching { ContentMatchKind.valueOf(kind) }.getOrDefault(ContentMatchKind.TERMS), enumOr(action, RuleAction.NO_ACTION),
    categoryId, label, enabled, priority, allowSender, forceKeep, stopProcessing, builtIn, createdAt, modifiedAt,
)
fun ContentRule.toEntity() = ContentRuleEntity(
    id, groupId, name, keywords.pack(), phrases.pack(), excluded.pack(), regex, matchAll, caseSensitive, wholeWord, kind.name, action.name,
    categoryId, label, enabled, priority, allowSender, forceKeep, stopProcessing, builtIn, createdAt, modifiedAt,
)

@Entity(tableName = "combined_rules")
data class CombinedRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String, val senderGroupIds: String, val includeUnknownSenders: Boolean, val contentGroupIds: String, val op: String,
    val priority: Int, val action: String, val categoryId: String?, val label: String?, val enabled: Boolean,
    val allowSender: Boolean, val forceKeep: Boolean, val createdAt: Long, val modifiedAt: Long,
)

private fun String.longs(): List<Long> = if (isEmpty()) emptyList() else split(',').mapNotNull { it.toLongOrNull() }
fun CombinedRuleEntity.toDomain() = CombinedRule(
    id, name, senderGroupIds.longs(), includeUnknownSenders, contentGroupIds.longs(),
    runCatching { CombineOp.valueOf(op) }.getOrDefault(CombineOp.AND), priority, enumOr(action, RuleAction.NO_ACTION),
    categoryId, label, enabled, allowSender, forceKeep, createdAt, modifiedAt,
)
fun CombinedRule.toEntity() = CombinedRuleEntity(
    id, name, senderGroupIds.joinToString(","), includeUnknownSenders, contentGroupIds.joinToString(","), op.name, priority, action.name,
    categoryId, label, enabled, allowSender, forceKeep, createdAt, modifiedAt,
)

@Dao
interface ContentRuleDao {
    @Query("SELECT * FROM content_groups ORDER BY name COLLATE NOCASE") fun observeGroups(): Flow<List<ContentGroupEntity>>
    @Query("SELECT * FROM content_groups") suspend fun groups(): List<ContentGroupEntity>
    @Insert suspend fun insertGroup(g: ContentGroupEntity): Long
    @Update suspend fun updateGroup(g: ContentGroupEntity)
    @Query("DELETE FROM content_groups WHERE id=:id") suspend fun deleteGroup(id: Long)
    @Query("UPDATE content_rules SET groupId=NULL WHERE groupId=:id") suspend fun detachRules(id: Long)

    @Query("SELECT * FROM content_rules ORDER BY priority DESC, id") fun observeRules(): Flow<List<ContentRuleEntity>>
    @Query("SELECT * FROM content_rules") suspend fun rules(): List<ContentRuleEntity>
    @Insert suspend fun insertRule(r: ContentRuleEntity): Long
    @Insert suspend fun insertRules(r: List<ContentRuleEntity>)
    @Update suspend fun updateRule(r: ContentRuleEntity)
    @Query("DELETE FROM content_rules WHERE id=:id") suspend fun deleteRule(id: Long)

    @Query("SELECT * FROM combined_rules ORDER BY priority DESC, id") fun observeCombined(): Flow<List<CombinedRuleEntity>>
    @Query("SELECT * FROM combined_rules") suspend fun combined(): List<CombinedRuleEntity>
    @Insert suspend fun insertCombined(r: CombinedRuleEntity): Long
    @Update suspend fun updateCombined(r: CombinedRuleEntity)
    @Query("DELETE FROM combined_rules WHERE id=:id") suspend fun deleteCombined(id: Long)
}

// ---------------------------------------------------------------- discovery
@Entity(tableName = "discovery_observations", indices = [Index(value = ["key"], unique = true), Index("status")])
data class ObservationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val key: String, val kind: String, val sender: String, val senderCore: String, val patternKey: String,
    val firstSeen: Long, val lastSeen: Long, val count: Int, val examples: String, val patterns: String, val senders: String,
    val aiCategoryId: String?, val aiConfidence: Float, val userCategoryId: String?, val decision: String?, val status: String, val resolvedAt: Long,
)

fun ObservationEntity.toDomain() = Observation(
    id, key, runCatching { ObservationKind.valueOf(kind) }.getOrDefault(ObservationKind.NEW_SENDER), sender, senderCore, patternKey, firstSeen, lastSeen, count,
    examples.unpack(), patterns.unpack(), senders.unpack(), aiCategoryId, aiConfidence, userCategoryId,
    decision?.let { runCatching { ReviewDecision.valueOf(it) }.getOrNull() },
    runCatching { ReviewStatus.valueOf(status) }.getOrDefault(ReviewStatus.PENDING), resolvedAt,
)
fun Observation.toEntity() = ObservationEntity(
    id, key, kind.name, sender, senderCore, patternKey, firstSeen, lastSeen, count, examples.pack(), patterns.pack(), senders.pack(),
    aiCategoryId, aiConfidence, userCategoryId, decision?.name, status.name, resolvedAt,
)

@Dao
interface DiscoveryDao {
    @Query("SELECT * FROM discovery_observations WHERE status='PENDING' ORDER BY lastSeen DESC") fun observePending(): Flow<List<ObservationEntity>>
    @Query("SELECT COUNT(*) FROM discovery_observations WHERE status='PENDING'") fun observePendingCount(): Flow<Int>
    @Query("SELECT * FROM discovery_observations WHERE status!='PENDING' ORDER BY resolvedAt DESC LIMIT 200") fun observeResolved(): Flow<List<ObservationEntity>>
    @Query("SELECT * FROM discovery_observations WHERE `key`=:key LIMIT 1") suspend fun byKey(key: String): ObservationEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(o: ObservationEntity): Long
    @Query("DELETE FROM discovery_observations WHERE status!='PENDING' AND resolvedAt<:before") suspend fun purgeResolved(before: Long)
    @Query("DELETE FROM discovery_observations") suspend fun clear()
    @Query("UPDATE discovery_observations SET examples=''") suspend fun clearExamples()
}

// ---------------------------------------------------------------- learning / history
@Entity(tableName = "classification_history", indices = [Index("senderCore"), Index("ts")])
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long, val messageId: Long?, val senderCore: String, val patternKey: String, val action: String, val categoryId: String?,
    val source: String, val confidence: Float, val explanation: String, val label: String?,
)

@Entity(tableName = "user_feedback", indices = [Index("senderCore"), Index("patternKey")])
data class FeedbackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long, val kind: String, val senderCore: String, val patternKey: String, val fromCategoryId: String?, val toCategoryId: String?, val ref: String,
)

@Entity(tableName = "learning_patterns")
data class PatternEntity(
    @PrimaryKey val patternKey: String,
    val categoryId: String, val approvedAt: Long,
)

fun HistoryEntry.toEntity() = HistoryEntity(id, ts, messageId, senderCore, patternKey, action.name, categoryId, source.name, confidence, explanation, label)
fun HistoryEntity.toDomain() = HistoryEntry(
    id, ts, messageId, senderCore, patternKey, enumOr(action, RuleAction.NO_ACTION),
    categoryId, runCatching { ClassificationSource.valueOf(source) }.getOrDefault(ClassificationSource.REVIEW), confidence, explanation, label,
)
fun Feedback.toEntity() = FeedbackEntity(id, ts, kind.name, senderCore, patternKey, fromCategoryId, toCategoryId, ref)
fun FeedbackEntity.toDomain() = Feedback(id, ts, runCatching { FeedbackKind.valueOf(kind) }.getOrDefault(FeedbackKind.CORRECTED), senderCore, patternKey, fromCategoryId, toCategoryId, ref)

@Dao
interface LearningDao {
    @Insert suspend fun addHistory(h: HistoryEntity)
    @Insert suspend fun addHistory(h: List<HistoryEntity>)
    @Query("SELECT * FROM classification_history ORDER BY ts DESC LIMIT :n") fun observeHistory(n: Int): Flow<List<HistoryEntity>>
    @Query("SELECT * FROM classification_history WHERE senderCore=:core ORDER BY ts DESC LIMIT :n") suspend fun historyFor(core: String, n: Int): List<HistoryEntity>
    @Query("SELECT * FROM classification_history ORDER BY ts DESC LIMIT :n") suspend fun recentHistory(n: Int): List<HistoryEntity>
    @Query("SELECT * FROM classification_history WHERE messageId=:id ORDER BY ts DESC LIMIT 1") suspend fun historyOfMessage(id: Long): HistoryEntity?
    @Query("DELETE FROM classification_history WHERE ts<:before") suspend fun purgeHistory(before: Long)
    @Query("DELETE FROM classification_history") suspend fun clearHistory()

    @Insert suspend fun addFeedback(f: FeedbackEntity)
    @Query("SELECT * FROM user_feedback ORDER BY ts DESC LIMIT :n") suspend fun feedback(n: Int): List<FeedbackEntity>
    @Query("SELECT * FROM user_feedback WHERE kind='SUGGESTION_REJECTED'") suspend fun rejected(): List<FeedbackEntity>
    @Query("DELETE FROM user_feedback") suspend fun clearFeedback()

    @Query("SELECT * FROM learning_patterns") suspend fun patterns(): List<PatternEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun addPattern(p: PatternEntity)
    @Query("DELETE FROM learning_patterns") suspend fun clearPatterns()
}

// ---------------------------------------------------------------- versions
@Entity(tableName = "rule_versions")
data class RuleVersionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long, val label: String, val snapshot: String, val size: Int,
)

@Dao
interface RuleVersionDao {
    @Query("SELECT id, ts, label, size FROM rule_versions ORDER BY ts DESC") fun observe(): Flow<List<VersionRow>>
    @Query("SELECT * FROM rule_versions WHERE id=:id") suspend fun get(id: Long): RuleVersionEntity?
    @Insert suspend fun insert(v: RuleVersionEntity): Long
    @Query("DELETE FROM rule_versions WHERE id NOT IN (SELECT id FROM rule_versions ORDER BY ts DESC LIMIT :keep)") suspend fun trim(keep: Int)
}
data class VersionRow(val id: Long, val ts: Long, val label: String, val size: Int)
