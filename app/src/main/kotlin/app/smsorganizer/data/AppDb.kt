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
        NumberGroupEntity::class, NumberEntryEntity::class, ContentGroupEntity::class, ContentRuleEntity::class,
        CombinedRuleEntity::class, DiscoveryEntity::class, ClassificationSettingEntity::class],
    version = 3, exportSchema = true,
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
    abstract fun content(): ContentDao
    abstract fun combined(): CombinedRuleDao
    abstract fun discovery(): DiscoveryDao
    abstract fun classificationSettings(): ClassificationSettingsDao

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

        /**
         * v2 -> v3: sender groups, content groups, combined rules, the New & Unrecognized queue, Classification Control settings,
         * and the "why was this sorted here" text on every message. Purely additive: no existing row is changed or removed.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN reason TEXT")
                db.execSQL("CREATE TABLE IF NOT EXISTS `number_groups` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `action` TEXT NOT NULL, `categoryId` TEXT, `label` TEXT, `enabled` INTEGER NOT NULL, `builtIn` INTEGER NOT NULL, `priority` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `number_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `groupId` INTEGER NOT NULL, `display` TEXT NOT NULL, `entryKey` TEXT NOT NULL, `addedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_number_entries_entryKey` ON `number_entries` (`entryKey`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_number_entries_groupId_entryKey` ON `number_entries` (`groupId`, `entryKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `content_groups` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `action` TEXT NOT NULL, `categoryId` TEXT, `enabled` INTEGER NOT NULL, `builtIn` INTEGER NOT NULL, `priority` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `content_rules` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `groupId` INTEGER NOT NULL, `name` TEXT NOT NULL, `keywords` TEXT NOT NULL, `phrases` TEXT NOT NULL, `excluded` TEXT NOT NULL, `regex` TEXT NOT NULL, `matchAll` INTEGER NOT NULL, `caseSensitive` INTEGER NOT NULL, `wholeWord` INTEGER NOT NULL, `enabled` INTEGER NOT NULL, `categoryId` TEXT)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_content_rules_groupId` ON `content_rules` (`groupId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `combined_rules` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `senderGroupIds` TEXT NOT NULL, `contentGroupIds` TEXT NOT NULL, `unknownSender` INTEGER NOT NULL, `op` TEXT NOT NULL, `priority` INTEGER NOT NULL, `action` TEXT NOT NULL, `categoryId` TEXT, `enabled` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `discovery_observations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `kind` TEXT NOT NULL, `senderKey` TEXT NOT NULL, `sender` TEXT NOT NULL, `patternKey` TEXT NOT NULL, `patterns` TEXT NOT NULL, `messageCount` INTEGER NOT NULL, `firstSeen` INTEGER NOT NULL, `lastSeen` INTEGER NOT NULL, `example` TEXT, `aiCategoryId` TEXT, `aiConfidence` REAL NOT NULL, `userCategoryId` TEXT, `status` TEXT NOT NULL, `resolution` TEXT, `resolvedAt` INTEGER)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_discovery_observations_senderKey_patternKey` ON `discovery_observations` (`senderKey`, `patternKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_discovery_observations_status` ON `discovery_observations` (`status`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `classification_settings` (`settingKey` TEXT NOT NULL, `settingValue` TEXT NOT NULL, PRIMARY KEY(`settingKey`))")
            }
        }

        // No destructive-migration fallback: when not the default app this DB may hold the only copy of the user's state.
        fun build(ctx: Context): AppDb = Room.databaseBuilder(ctx, AppDb::class.java, "organizer.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()
    }
}
