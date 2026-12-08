package app.smsorganizer.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class GroupKey(val groupId: Long, val entryKey: String)

@Dao
interface NumberGroupDao {
    @Query("SELECT * FROM number_groups ORDER BY builtIn DESC, name COLLATE NOCASE") fun observeAll(): Flow<List<NumberGroupEntity>>
    @Query("SELECT * FROM number_groups") suspend fun all(): List<NumberGroupEntity>
    @Query("SELECT * FROM number_groups WHERE id = :id") suspend fun get(id: Long): NumberGroupEntity?
    @Insert suspend fun insert(g: NumberGroupEntity): Long
    @Update suspend fun update(g: NumberGroupEntity)
    @Query("DELETE FROM number_groups WHERE id = :id") suspend fun delete(id: Long)

    // ---- entries. Lists are paged and searched in SQL, never loaded whole into the UI. ----
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertEntries(e: List<NumberEntryEntity>): List<Long>
    @Query("SELECT groupId, entryKey FROM number_entries") suspend fun allKeys(): List<GroupKey>
    @Query("SELECT COUNT(*) FROM number_entries WHERE groupId = :gid") fun observeCount(gid: Long): Flow<Int>
    @Query("SELECT COUNT(*) FROM number_entries WHERE groupId = :gid") suspend fun countEntries(gid: Long): Int
    @Query("SELECT * FROM number_entries WHERE groupId = :gid AND (:q = '' OR display LIKE '%' || :q || '%') ORDER BY id DESC LIMIT :limit OFFSET :offset")
    suspend fun page(gid: Long, q: String, limit: Int, offset: Int): List<NumberEntryEntity>
    @Query("SELECT id FROM number_entries WHERE groupId = :gid") suspend fun entryIds(gid: Long): List<Long>
    @Query("SELECT * FROM number_entries WHERE entryKey = :key") suspend fun entriesForKey(key: String): List<NumberEntryEntity>
    @Query("DELETE FROM number_entries WHERE id IN (:ids)") suspend fun deleteEntries(ids: List<Long>)
    @Query("DELETE FROM number_entries WHERE groupId = :gid") suspend fun deleteEntriesOfGroup(gid: Long)
    /** Duplicates inside the target group are skipped (the unique index); the leftovers are removed by [idsNotInGroup] + [deleteEntries]. */
    @Query("UPDATE OR IGNORE number_entries SET groupId = :to WHERE id IN (:ids)") suspend fun moveEntries(ids: List<Long>, to: Long)
    @Query("SELECT id FROM number_entries WHERE id IN (:ids) AND groupId != :gid") suspend fun idsNotInGroup(ids: List<Long>, gid: Long): List<Long>
}

@Dao
interface ContentDao {
    @Query("SELECT * FROM content_groups ORDER BY name COLLATE NOCASE") fun observeGroups(): Flow<List<ContentGroupEntity>>
    @Query("SELECT * FROM content_groups") suspend fun allGroups(): List<ContentGroupEntity>
    @Query("SELECT * FROM content_groups WHERE id = :id") suspend fun getGroup(id: Long): ContentGroupEntity?
    @Insert suspend fun insertGroup(g: ContentGroupEntity): Long
    @Update suspend fun updateGroup(g: ContentGroupEntity)
    @Query("DELETE FROM content_groups WHERE id = :id") suspend fun deleteGroup(id: Long)

    @Query("SELECT * FROM content_rules") suspend fun allRules(): List<ContentRuleEntity>
    @Query("SELECT * FROM content_rules WHERE groupId = :gid ORDER BY id") fun observeRules(gid: Long): Flow<List<ContentRuleEntity>>
    @Insert suspend fun insertRule(r: ContentRuleEntity): Long
    @Update suspend fun updateRule(r: ContentRuleEntity)
    @Query("DELETE FROM content_rules WHERE id = :id") suspend fun deleteRule(id: Long)
    @Query("DELETE FROM content_rules WHERE groupId = :gid") suspend fun deleteRulesOfGroup(gid: Long)
}

@Dao
interface CombinedRuleDao {
    @Query("SELECT * FROM combined_rules ORDER BY priority DESC, id") fun observeAll(): Flow<List<CombinedRuleEntity>>
    @Query("SELECT * FROM combined_rules") suspend fun all(): List<CombinedRuleEntity>
    @Insert suspend fun insert(r: CombinedRuleEntity): Long
    @Update suspend fun update(r: CombinedRuleEntity)
    @Query("DELETE FROM combined_rules WHERE id = :id") suspend fun delete(id: Long)
}

@Dao
interface DiscoveryDao {
    @Query("SELECT * FROM discovery_observations WHERE senderKey = :sk AND patternKey = :pk LIMIT 1") suspend fun find(sk: String, pk: String): DiscoveryEntity?
    @Query("SELECT * FROM discovery_observations WHERE id = :id") suspend fun get(id: Long): DiscoveryEntity?
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(e: DiscoveryEntity): Long
    @Update suspend fun update(e: DiscoveryEntity)
    @Query("SELECT * FROM discovery_observations WHERE status = 'PENDING' ORDER BY lastSeen DESC LIMIT :n") fun observePending(n: Int): Flow<List<DiscoveryEntity>>
    @Query("SELECT COUNT(*) FROM discovery_observations WHERE status = 'PENDING'") fun pendingCount(): Flow<Int>
    @Query("UPDATE discovery_observations SET status = :status, resolution = :resolution, resolvedAt = :ts, example = NULL WHERE id = :id")
    suspend fun resolve(id: Long, status: String, resolution: String, ts: Long)
}

@Dao
interface ClassificationSettingsDao {
    @Query("SELECT settingValue FROM classification_settings WHERE settingKey = :k") suspend fun get(k: String): String?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(e: ClassificationSettingEntity)
}
