package app.smsorganizer.data

import androidx.room.withTransaction
import app.smsorganizer.domain.MatchField
import app.smsorganizer.domain.MatchType
import app.smsorganizer.domain.Pipeline
import app.smsorganizer.domain.classification.ClassificationMode
import app.smsorganizer.domain.classification.ConfidencePolicy
import app.smsorganizer.domain.discovery.DiscoveryEngine
import app.smsorganizer.domain.discovery.DiscoveryKind
import app.smsorganizer.domain.discovery.DiscoverySignal
import app.smsorganizer.domain.discovery.DiscoveryStatus
import app.smsorganizer.domain.rules.BuiltInGroups
import app.smsorganizer.domain.rules.GroupAction
import app.smsorganizer.domain.rules.GroupConflicts
import app.smsorganizer.domain.rules.GroupRuleEngine
import app.smsorganizer.domain.rules.NumberKey
import app.smsorganizer.domain.rules.SenderConflict
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Everything about sender groups, content groups, combined rules, Classification Control and the New & Unrecognized queue.
 * Nothing here is called by AI: every group change starts from something the user did.
 */
class RulesRepository(private val db: AppDb) {
    private val setupLock = Mutex()
    @Volatile private var ready = false

    // ======================================================== settings ==
    private suspend fun get(k: String): String? = db.classificationSettings().get(k)
    private suspend fun put(k: String, v: String) = db.classificationSettings().put(ClassificationSettingEntity(k, v))

    suspend fun mode(): ClassificationMode {
        val v = get(K_MODE)
        return ClassificationMode.values().firstOrNull { it.name == v } ?: ClassificationMode.BALANCED
    }

    /** Changing the mode never touches rules, groups or history. */
    suspend fun setMode(m: ClassificationMode) = put(K_MODE, m.name)

    suspend fun policy(): ConfidencePolicy {
        val d = ConfidencePolicy()
        return ConfidencePolicy(
            autoAt = get(K_AUTO_AT)?.toFloatOrNull() ?: d.autoAt,
            reviewAt = get(K_REVIEW_AT)?.toFloatOrNull() ?: d.reviewAt,
            autoMiddleBand = get(K_AUTO_MID) == "1",
        )
    }

    suspend fun setPolicy(p: ConfidencePolicy) {
        put(K_AUTO_AT, p.autoAt.toString()); put(K_REVIEW_AT, p.reviewAt.toString()); put(K_AUTO_MID, if (p.autoMiddleBand) "1" else "0")
    }

    // ===================================================== first run ==
    /** Creates the three built-in groups and migrates old one-rule-per-number rules. Runs once; safe to call repeatedly. */
    suspend fun ensureSetup() {
        if (ready) return
        setupLock.withLock {
            if (ready) return
            seedBuiltIns()
            migrateLegacyRules()
            ready = true
        }
    }

    private suspend fun seedBuiltIns() {
        if (get(K_GROUPS_SEEDED) == "1") return
        val now = System.currentTimeMillis()
        val have = db.numberGroups().all().filter { it.builtIn }.map { it.name }.toSet()
        db.withTransaction {
            fun mk(name: String, desc: String, action: GroupAction, prio: Int) = NumberGroupEntity(
                name = name, description = desc, action = action.name, categoryId = null, label = null,
                enabled = true, builtIn = true, priority = prio, createdAt = now, updatedAt = now,
            )
            if (BuiltInGroups.BLOCKED !in have) db.numberGroups().insert(mk(BuiltInGroups.BLOCKED, "Senders you blocked. Their messages go to Junk, silently.", GroupAction.BLOCK, 1000))
            if (BuiltInGroups.TRUSTED !in have) db.numberGroups().insert(mk(BuiltInGroups.TRUSTED, "Senders protected from automatic junk sorting.", GroupAction.TRUST, 900))
            if (BuiltInGroups.PROMOTIONAL !in have) db.numberGroups().insert(mk(BuiltInGroups.PROMOTIONAL, "Senders whose messages go to Junk.", GroupAction.JUNK, 60))
        }
        put(K_GROUPS_SEEDED, "1")
    }

    /**
     * Old versions made one rule per number ("Always: 9123456789"). Those become entries of ONE group per (list, priority, enabled),
     * keeping their list, priority and enabled state. Anything that is not a plain number or sender ID (starts-with, keywords,
     * regex, trusted / never-junk rules, built-ins) is left exactly as it is.
     */
    private suspend fun migrateLegacyRules() {
        if (get(K_LEGACY_MIGRATED) == "1") return
        val mine = db.rules().all().filter { isMigratable(it) }
        if (mine.isNotEmpty()) {
            val names = db.categories().all().associate { it.id to it.name }
            val now = System.currentTimeMillis()
            db.withTransaction {
                for ((tuple, rules) in mine.groupBy { Triple(it.categoryId!!, it.priority, it.enabled) }) {
                    val (cat, prio, enabled) = tuple
                    val name = "Migrated: ${names[cat] ?: cat} (priority $prio)" + if (enabled) "" else " - disabled"
                    val gid = db.numberGroups().insert(NumberGroupEntity(
                        name = name, description = "Created from individual sender rules.", action = GroupAction.MOVE_TO_CATEGORY.name,
                        categoryId = cat, label = null, enabled = enabled, builtIn = false, priority = prio, createdAt = now, updatedAt = now,
                    ))
                    val entries = rules.map { NumberEntryEntity(groupId = gid, display = it.pattern.trim(), entryKey = NumberKey.of(it.pattern.trim()), addedAt = now) }
                        .filter { it.entryKey.isNotEmpty() }
                    db.numberGroups().insertEntries(entries)
                    rules.forEach { db.rules().delete(it) }
                }
            }
        }
        put(K_LEGACY_MIGRATED, "1")
    }

    private fun isMigratable(r: RuleEntity): Boolean {
        if (r.builtIn || r.field != MatchField.SENDER.name || r.categoryId == null) return false
        if (r.forceKeep || r.allowSender || !r.stopProcessing) return false
        if (r.type != MatchType.CONTAINS.name && r.type != MatchType.EQUALS.name) return false
        return isCoreLike(r.pattern.trim())
    }

    /** A stored sender core: an uppercase sender ID, or exactly 10 digits. Prefix patterns like "0912" are NOT cores and stay as rules. */
    private fun isCoreLike(p: String): Boolean {
        if (p.isEmpty() || p.length > 24 || !p.all { it.isLetterOrDigit() }) return false
        return if (p.any { it.isLetter() }) p == p.uppercase() else p.length == 10 && p.all { it.isDigit() }
    }

    // ======================================================== engine ==
    suspend fun loadEngine(): GroupRuleEngine {
        ensureSetup()
        val groups = db.numberGroups().all().map { it.toDomain() }
        val keys: Map<Long, Set<String>> = db.numberGroups().allKeys().groupBy({ it.groupId }, { it.entryKey }).mapValues { it.value.toHashSet() }
        val cGroups = db.content().allGroups().map { it.toDomain() }
        val cRules = db.content().allRules().map { it.toDomain() }
        val combined = db.combined().all().map { it.toDomain() }
        return GroupRuleEngine(groups, keys, cGroups, cRules, combined)
    }

    /** Senders that sit in groups with contradicting behaviors. The UI asks the user to resolve each one. */
    suspend fun conflicts(): List<SenderConflict> {
        val groups = db.numberGroups().all().map { it.toDomain() }
        val keys: Map<Long, Set<String>> = db.numberGroups().allKeys().groupBy({ it.groupId }, { it.entryKey }).mapValues { it.value.toHashSet() }
        return GroupConflicts.find(groups, keys)
    }

    /** Cores of every sender that is in a group (used so the rule miner does not propose what already exists). */
    suspend fun groupedCores(): List<String> = db.numberGroups().allKeys().map { NumberKey.coreOf(it.entryKey) }

    // ================================================= number groups ==
    suspend fun saveNumberGroup(g: NumberGroupEntity): Long {
        val now = System.currentTimeMillis()
        return if (g.id == 0L) db.numberGroups().insert(g.copy(createdAt = now, updatedAt = now))
        else { db.numberGroups().update(g.copy(updatedAt = now)); g.id }
    }

    /** Adds many numbers at once. Duplicates inside the group are skipped. Returns how many were really added. */
    suspend fun addNumbers(groupId: Long, raw: List<String>): Int {
        val now = System.currentTimeMillis()
        val entries = raw.map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { v ->
            val k = NumberKey.of(v)
            if (k.isEmpty()) null else NumberEntryEntity(groupId = groupId, display = v, entryKey = k, addedAt = now)
        }.distinctBy { it.entryKey }
        var added = 0
        for (chunk in entries.chunked(500)) added += db.numberGroups().insertEntries(chunk).count { it != -1L }
        if (added > 0) touch(groupId)
        return added
    }

    suspend fun removeEntries(ids: List<Long>) { for (c in ids.distinct().chunked(500)) db.numberGroups().deleteEntries(c) }

    /** Moves entries to another group. An entry already present in the target is dropped instead of duplicated. */
    suspend fun moveEntries(ids: List<Long>, toGroup: Long) {
        for (c in ids.distinct().chunked(500)) {
            db.withTransaction {
                db.numberGroups().moveEntries(c, toGroup)
                val left = db.numberGroups().idsNotInGroup(c, toGroup)
                if (left.isNotEmpty()) db.numberGroups().deleteEntries(left)
            }
        }
        touch(toGroup)
    }

    /** Merges [from] into [into] and removes [from] (built-in groups cannot be removed). */
    suspend fun mergeGroups(from: Long, into: Long): Boolean {
        if (from == into) return false
        val src = db.numberGroups().get(from) ?: return false
        if (src.builtIn) return false
        moveEntries(db.numberGroups().entryIds(from), into)
        return deleteGroup(from)
    }

    suspend fun deleteGroup(id: Long): Boolean {
        val g = db.numberGroups().get(id) ?: return false
        if (g.builtIn) return false
        db.withTransaction {
            db.numberGroups().deleteEntriesOfGroup(id)
            db.numberGroups().delete(id)
            // Combined rules lose the reference; a rule with nothing left to match is removed.
            for (r in db.combined().all()) {
                val d = r.toDomain()
                if (id !in d.senderGroupIds) continue
                val left = d.senderGroupIds - id
                if (left.isEmpty() && d.contentGroupIds.isEmpty() && !d.unknownSender) db.combined().delete(r.id)
                else db.combined().update(d.copy(senderGroupIds = left).toEntity())
            }
        }
        return true
    }

    private suspend fun touch(groupId: Long) {
        db.numberGroups().get(groupId)?.let { db.numberGroups().update(it.copy(updatedAt = System.currentTimeMillis())) }
    }

    // ============================================ content & combined ==
    suspend fun saveContentGroup(g: ContentGroupEntity): Long {
        val now = System.currentTimeMillis()
        return if (g.id == 0L) db.content().insertGroup(g.copy(createdAt = now, updatedAt = now))
        else { db.content().updateGroup(g.copy(updatedAt = now)); g.id }
    }

    suspend fun deleteContentGroup(id: Long): Boolean {
        val g = db.content().getGroup(id) ?: return false
        if (g.builtIn) return false
        db.withTransaction {
            db.content().deleteRulesOfGroup(id)
            db.content().deleteGroup(id)
            for (r in db.combined().all()) {
                val d = r.toDomain()
                if (id !in d.contentGroupIds) continue
                val left = d.contentGroupIds - id
                if (left.isEmpty() && d.senderGroupIds.isEmpty() && !d.unknownSender) db.combined().delete(r.id)
                else db.combined().update(d.copy(contentGroupIds = left).toEntity())
            }
        }
        return true
    }

    suspend fun saveContentRule(r: ContentRuleEntity): Long =
        if (r.id == 0L) db.content().insertRule(r) else { db.content().updateRule(r); r.id }

    suspend fun deleteContentRule(id: Long) = db.content().deleteRule(id)

    suspend fun saveCombinedRule(r: CombinedRuleEntity): Long =
        if (r.id == 0L) db.combined().insert(r) else { db.combined().update(r); r.id }

    suspend fun deleteCombinedRule(id: Long) = db.combined().delete(id)

    // ====================================== replaces "one rule per number" ==
    /** "Always file this sender here": adds the sender to ONE group per list instead of creating a rule per number. */
    suspend fun addSenderToCategoryGroup(core: String, categoryId: String) {
        val key = NumberKey.of(core)
        if (key.isEmpty()) return
        val now = System.currentTimeMillis()
        db.withTransaction {
            val always = db.numberGroups().all().filter { !it.builtIn && it.name.startsWith(ALWAYS_PREFIX) }
            val target = always.firstOrNull { it.categoryId == categoryId } ?: run {
                val catName = db.categories().all().firstOrNull { it.id == categoryId }?.name ?: categoryId
                val id = db.numberGroups().insert(NumberGroupEntity(
                    name = ALWAYS_PREFIX + catName, description = "Senders you always file here.", action = GroupAction.MOVE_TO_CATEGORY.name,
                    categoryId = categoryId, label = null, enabled = true, builtIn = false, priority = ALWAYS_PRIORITY, createdAt = now, updatedAt = now,
                ))
                db.numberGroups().get(id)!!
            }
            // A sender can be "always" in only one list: drop it from the others.
            val stale = db.numberGroups().entriesForKey(key).filter { e -> always.any { it.id == e.groupId && it.id != target.id } }
            if (stale.isNotEmpty()) db.numberGroups().deleteEntries(stale.map { it.id })
            db.numberGroups().insertEntries(listOf(NumberEntryEntity(groupId = target.id, display = core, entryKey = key, addedAt = now)))
            db.numberGroups().update(target.copy(updatedAt = now))
        }
    }

    // ===================================================== discovery ==
    /** Records a new sender / unfamiliar content. One row per unknown sender; later messages only raise the counter. */
    suspend fun observe(sender: String, body: String, d: Pipeline.Detailed, ts: Long) {
        val kind = DiscoveryEngine.kindFor(DiscoverySignal(d.senderKnown, d.senderGrouped, d.contentKnown)) ?: return
        val senderKey = NumberKey.of(sender)
        if (senderKey.isEmpty()) return
        val pattern = DiscoveryEngine.patternKey(body)
        val rowPattern = if (kind == DiscoveryKind.NEW_CONTENT) pattern else ""
        val seenPattern = if (rowPattern.isEmpty()) pattern else ""
        val dao = db.discovery()
        val old = dao.find(senderKey, rowPattern)
        if (old == null) {
            dao.insert(DiscoveryEntity(
                kind = kind.name, senderKey = senderKey, sender = sender, patternKey = rowPattern, patterns = seenPattern,
                messageCount = 1, firstSeen = ts, lastSeen = ts, example = DiscoveryEngine.example(body),
                aiCategoryId = d.aiCategoryId, aiConfidence = d.aiConfidence, userCategoryId = null,
                status = DiscoveryStatus.PENDING.name, resolution = null, resolvedAt = null,
            ))
            return
        }
        // Resolved or dismissed items are not re-opened by new messages.
        if (old.status != DiscoveryStatus.PENDING.name) return
        val oldKind = runCatching { DiscoveryKind.valueOf(old.kind) }.getOrDefault(kind)
        dao.update(old.copy(
            kind = DiscoveryEngine.strongerKind(oldKind, kind).name,
            messageCount = old.messageCount + 1,
            lastSeen = maxOf(old.lastSeen, ts),
            patterns = DiscoveryEngine.mergePatterns(old.patterns, seenPattern),
            aiCategoryId = d.aiCategoryId ?: old.aiCategoryId,
            aiConfidence = if (d.aiCategoryId != null) d.aiConfidence else old.aiConfidence,
        ))
    }

    private suspend fun resolve(id: Long, status: DiscoveryStatus, text: String) =
        db.discovery().resolve(id, status.name, text, System.currentTimeMillis())

    suspend fun dismiss(obsId: Long) = resolve(obsId, DiscoveryStatus.DISMISSED, "Dismissed")

    /** Adds the observed sender to a group you chose. */
    suspend fun addSenderToGroup(obsId: Long, groupId: Long): Boolean {
        val obs = db.discovery().get(obsId) ?: return false
        val g = db.numberGroups().get(groupId) ?: return false
        addNumbers(groupId, listOf(obs.sender))
        resolve(obsId, DiscoveryStatus.RESOLVED, "Added to \"${g.name}\"")
        return true
    }

    private suspend fun builtInGroup(name: String, action: GroupAction, prio: Int): Long {
        db.numberGroups().all().firstOrNull { it.builtIn && it.name == name }?.let { return it.id }
        val now = System.currentTimeMillis()
        return db.numberGroups().insert(NumberGroupEntity(
            name = name, description = "", action = action.name, categoryId = null, label = null,
            enabled = true, builtIn = true, priority = prio, createdAt = now, updatedAt = now,
        ))
    }

    /** Only ever called from a user tap. AI and learning can suggest this, never do it. */
    suspend fun blockSender(obsId: Long): Boolean {
        val obs = db.discovery().get(obsId) ?: return false
        addNumbers(builtInGroup(BuiltInGroups.BLOCKED, GroupAction.BLOCK, 1000), listOf(obs.sender))
        resolve(obsId, DiscoveryStatus.RESOLVED, "Blocked")
        return true
    }

    suspend fun trustSender(obsId: Long): Boolean {
        val obs = db.discovery().get(obsId) ?: return false
        addNumbers(builtInGroup(BuiltInGroups.TRUSTED, GroupAction.TRUST, 900), listOf(obs.sender))
        resolve(obsId, DiscoveryStatus.RESOLVED, "Trusted")
        return true
    }

    suspend fun markPromotional(obsId: Long): Boolean {
        val obs = db.discovery().get(obsId) ?: return false
        addNumbers(builtInGroup(BuiltInGroups.PROMOTIONAL, GroupAction.JUNK, 60), listOf(obs.sender))
        resolve(obsId, DiscoveryStatus.RESOLVED, "Moved to Junk")
        return true
    }

    /** Adds the observed wording to a content group as a new rule (all of its main words must appear). */
    suspend fun addContentToGroup(obsId: Long, contentGroupId: Long): Boolean {
        val obs = db.discovery().get(obsId) ?: return false
        val g = db.content().getGroup(contentGroupId) ?: return false
        val pattern = obs.patternKey.ifEmpty { obs.patterns.lineSequence().firstOrNull { it.isNotBlank() } ?: "" }
        val words = pattern.split(' ').filter { it.length >= 3 }.take(5)
        if (words.isEmpty()) return false
        db.content().insertRule(ContentRuleEntity(
            groupId = contentGroupId, name = "From review: $pattern", keywords = words.joinToString("\n"), phrases = "", excluded = "", regex = "",
            matchAll = true, caseSensitive = false, wholeWord = false, enabled = true, categoryId = null,
        ))
        resolve(obsId, DiscoveryStatus.RESOLVED, "Added to content group \"${g.name}\"")
        return true
    }

    private companion object {
        const val K_MODE = "mode"
        const val K_AUTO_AT = "auto_at"
        const val K_REVIEW_AT = "review_at"
        const val K_AUTO_MID = "auto_middle"
        const val K_GROUPS_SEEDED = "groups_seeded"
        const val K_LEGACY_MIGRATED = "legacy_migrated"
        const val ALWAYS_PREFIX = "Always filed in "
        const val ALWAYS_PRIORITY = 150
    }
}
