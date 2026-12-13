package app.smsorganizer.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [MessageEntity::class, CategoryEntity::class, RuleEntity::class, PersonEntity::class, ApprovedSender::class,
        Correction::class, ProposalEntity::class, AiLogEntity::class,
        NumberGroupEntity::class, NumberEntryEntity::class, ContentGroupEntity::class, ContentRuleEntity::class, CombinedRuleEntity::class,
        ObservationEntity::class, HistoryEntity::class, FeedbackEntity::class, PatternEntity::class, RuleVersionEntity::class],
    version = 4, exportSchema = true,
)
abstract class AppDb : RoomDatabase() {
    abstract fun messages(): MessageDao
    abstract fun categories(): CategoryDao
    abstract fun rules(): RuleDao
    abstract fun people(): PersonDao
    abstract fun approved(): ApprovedDao
    abstract fun corrections(): CorrectionDao
    abstract fun proposals(): ProposalDao
    abstract fun aiLog(): AiLogDao
    abstract fun numberGroups(): NumberGroupDao
    abstract fun contentRules(): ContentRuleDao
    abstract fun discovery(): DiscoveryDao
    abstract fun learning(): LearningDao
    abstract fun ruleVersions(): RuleVersionDao

    companion object {
        /** v1 -> v2: sent messages, pinning, hand-made archive/trash, and an index for conversation lookups. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN outgoing INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN manualBucket TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_messages_senderCore ON messages (senderCore)")
            }
        }

        /** v2 -> v3: reusable number groups, text rules, combined rules, New & Unrecognized, learning history and rule versions. Existing tables are untouched. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS number_groups (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, description TEXT NOT NULL, kind TEXT NOT NULL, action TEXT NOT NULL, categoryId TEXT, label TEXT, enabled INTEGER NOT NULL, priority INTEGER NOT NULL, allowSender INTEGER NOT NULL, forceKeep INTEGER NOT NULL, stopProcessing INTEGER NOT NULL, createdAt INTEGER NOT NULL, modifiedAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS number_entries (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, groupId INTEGER NOT NULL, value TEXT NOT NULL, `match` TEXT NOT NULL, `key` TEXT NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_number_entries_groupId ON number_entries (groupId)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_number_entries_groupId_match_key ON number_entries (groupId, `match`, `key`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS content_groups (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, description TEXT NOT NULL, enabled INTEGER NOT NULL, createdAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS content_rules (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, groupId INTEGER, name TEXT NOT NULL, keywords TEXT NOT NULL, phrases TEXT NOT NULL, excluded TEXT NOT NULL, regex TEXT, matchAll INTEGER NOT NULL, caseSensitive INTEGER NOT NULL, wholeWord INTEGER NOT NULL, kind TEXT NOT NULL, action TEXT NOT NULL, categoryId TEXT, label TEXT, enabled INTEGER NOT NULL, priority INTEGER NOT NULL, allowSender INTEGER NOT NULL, forceKeep INTEGER NOT NULL, stopProcessing INTEGER NOT NULL, builtIn INTEGER NOT NULL, createdAt INTEGER NOT NULL, modifiedAt INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_content_rules_groupId ON content_rules (groupId)")
                db.execSQL("CREATE TABLE IF NOT EXISTS combined_rules (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, senderGroupIds TEXT NOT NULL, includeUnknownSenders INTEGER NOT NULL, contentGroupIds TEXT NOT NULL, op TEXT NOT NULL, priority INTEGER NOT NULL, action TEXT NOT NULL, categoryId TEXT, label TEXT, enabled INTEGER NOT NULL, allowSender INTEGER NOT NULL, forceKeep INTEGER NOT NULL, createdAt INTEGER NOT NULL, modifiedAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS discovery_observations (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `key` TEXT NOT NULL, kind TEXT NOT NULL, sender TEXT NOT NULL, senderCore TEXT NOT NULL, patternKey TEXT NOT NULL, firstSeen INTEGER NOT NULL, lastSeen INTEGER NOT NULL, count INTEGER NOT NULL, examples TEXT NOT NULL, patterns TEXT NOT NULL, senders TEXT NOT NULL, aiCategoryId TEXT, aiConfidence REAL NOT NULL, userCategoryId TEXT, decision TEXT, status TEXT NOT NULL, resolvedAt INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_discovery_observations_key ON discovery_observations (`key`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_discovery_observations_status ON discovery_observations (status)")
                db.execSQL("CREATE TABLE IF NOT EXISTS classification_history (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, ts INTEGER NOT NULL, messageId INTEGER, senderCore TEXT NOT NULL, patternKey TEXT NOT NULL, action TEXT NOT NULL, categoryId TEXT, source TEXT NOT NULL, confidence REAL NOT NULL, explanation TEXT NOT NULL, label TEXT)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_classification_history_senderCore ON classification_history (senderCore)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_classification_history_ts ON classification_history (ts)")
                db.execSQL("CREATE TABLE IF NOT EXISTS user_feedback (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, ts INTEGER NOT NULL, kind TEXT NOT NULL, senderCore TEXT NOT NULL, patternKey TEXT NOT NULL, fromCategoryId TEXT, toCategoryId TEXT, ref TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_user_feedback_senderCore ON user_feedback (senderCore)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_user_feedback_patternKey ON user_feedback (patternKey)")
                db.execSQL("CREATE TABLE IF NOT EXISTS learning_patterns (patternKey TEXT PRIMARY KEY NOT NULL, categoryId TEXT NOT NULL, approvedAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS rule_versions (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, ts INTEGER NOT NULL, label TEXT NOT NULL, snapshot TEXT NOT NULL, size INTEGER NOT NULL)")
            }
        }

        /** v3 -> v4: delivery status of messages you send. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN sendStatus INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN sendError TEXT")
            }
        }

        // No destructive-migration fallback: when not the default app this DB may hold the only copy of the user's state.
        fun build(ctx: Context): AppDb = Room.databaseBuilder(ctx, AppDb::class.java, "organizer.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).build()
    }
}
