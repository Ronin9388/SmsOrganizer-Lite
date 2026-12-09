package app.smsorganizer.data

import androidx.room.withTransaction
import app.smsorganizer.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class BulkResult(val added: Int, val duplicates: Int, val invalid: Int, val conflicts: List<NumberConflict>)

/**
 * Everything about the group-based rules: seeding the built-in groups, moving the old rules in once, versions / rollback,
 * number and text rule editing, New & Unrecognized records, classification history, feedback and suggestions.
 */
class RulesRepository(private val db: AppDb, private val settings: SettingsStore) {
    private val lock = Mutex()
    private val numbers get() = db.numberGroups()
    private val content get() = db.contentRules()

    // ============================================================ setup ==
    /** Built-in groups (Blocked, Promotional, Trusted) once; then the old rules move into groups once, with a snapshot you can roll back to. */
    suspend fun ensureReady() = lock.withLock {
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            if (numbers.groups().none { it.kind != GroupKind.CUSTOM.name }) {
                numbers.insertGroup(NumberGroup(name = "Blocked", description = "Senders you never want to hear from. Kept in Junk, not deleted.", kind = GroupKind.BLOCKED,
                    action = RuleAction.BLOCK, categoryId = Cats.PROMO, priority = 90, createdAt = now, modifiedAt = now).toEntity())
                numbers.insertGroup(NumberGroup(name = "Promotional", description = "Ads and offers. Goes to Junk.", kind = GroupKind.PROMOTIONAL,
                    action = RuleAction.JUNK, categoryId = Cats.PROMO, priority = 60, createdAt = now, modifiedAt = now).toEntity())
                numbers.insertGroup(NumberGroup(name = "Trusted", description = "Senders that are never treated as junk.", kind = GroupKind.TRUSTED,
                    action = RuleAction.TRUST, priority = 95, allowSender = true, forceKeep = true, createdAt = now, modifiedAt = now).toEntity())
            }
            if (!settings.flow.first().rulesMigrated) migrateLegacy(now)
        }
    }

    private suspend fun migrateLegacy(now: Long) {
        val legacy = db.rules().all().map { it.toDomain() }
        val cats = db.categories().all().associate { it.id to it.name }
        val plan = LegacyMigration.plan(legacy, { cats[it] }, now)
        if (plan.migratedIds.isNotEmpty()) {
            snapshot("Before moving your rules into groups")
            db.withTransaction {
                for (mg in plan.groups) {
                    val gid = numbers.insertGroup(mg.group.copy(id = 0).toEntity())
                    numbers.insertEntries(mg.entries.map { it.copy(id = 0, groupId = gid).toEntity() })
                }
                content.insertRules(plan.contentRules.map { it.copy(id = 0).toEntity() })
                for (e in db.rules().all()) if (e.id in plan.migratedIds) db.rules().delete(e)
            }
        }
        settings.update { copy(rulesMigrated = true) }
    }

    // ===================================================== rule set ==
    suspend fun loadRuleSet(): RuleSet = withContext(Dispatchers.IO) {
        RuleSet(
            numbers.groups().map { it.toDomain() }, numbers.entries().map { it.toDomain() },
            content.groups().map { it.toDomain() }, content.rules().map { it.toDomain() }, content.combined().map { it.toDomain() },
        )
    }

    suspend fun patternMemory(): PatternMemory = PatternMemory(db.learning().patterns().associate { it.patternKey to it.categoryId })

    // ======================================================= numbers ==
    fun observeGroups() = numbers.observeGroups()
    fun observeCounts() = numbers.observeCounts()
    suspend fun entriesPage(groupId: Long, query: String, limit: Int, offset: Int): List<NumberEntry> = withContext(Dispatchers.IO) {
        (if (query.isBlank()) numbers.page(groupId, limit, offset) else numbers.search(groupId, query.trim(), limit)).map { it.toDomain() }
    }

    suspend fun saveGroup(g: NumberGroup): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (g.id == 0L) numbers.insertGroup(g.copy(createdAt = now, modifiedAt = now).toEntity())
        else { numbers.updateGroup(g.copy(modifiedAt = now).toEntity()); g.id }
    }

    /** Built-in groups can be emptied or switched off, never deleted. Returns false when refused. */
    suspend fun deleteGroup(id: Long): Boolean = withContext(Dispatchers.IO) {
        val g = numbers.groups().firstOrNull { it.id == id } ?: return@withContext false
        if (g.kind != GroupKind.CUSTOM.name) return@withContext false
        snapshot("Before deleting group “${g.name}”")
        db.withTransaction {
            numbers.deleteEntriesOf(id); numbers.deleteGroup(id)
            // Combined rules lose the group from their conditions.
            for (c in content.combined()) if (id.toString() in c.senderGroupIds.split(',')) {
                content.updateCombined(c.copy(senderGroupIds = c.senderGroupIds.split(',').filter { it != id.toString() }.joinToString(",")))
            }
        }
        true
    }

    /** Adds many numbers at once (paste a list; `0912*`, `*0000*`, `*99`, `/regex/` work). */
    suspend fun addNumbers(groupId: Long, text: String, note: String = ""): BulkResult = withContext(Dispatchers.IO) {
        val parsed = NumberEntries.parseBulk(text)
        val rawLines = text.lines().count { it.isNotBlank() }
        val entries = parsed.map { (v, m) -> NumberEntry(groupId = groupId, value = v, match = m, note = note).toEntity() }
        val ids = numbers.insertEntries(entries)
        val added = ids.count { it != -1L }
        BulkResult(added, parsed.size - added, (rawLines - parsed.size).coerceAtLeast(0), conflicts())
    }

    suspend fun removeEntries(ids: List<Long>) = withContext(Dispatchers.IO) { ids.chunked(500).forEach { numbers.deleteEntries(it) } }
    suspend fun moveEntries(ids: List<Long>, to: Long) = withContext(Dispatchers.IO) { ids.chunked(500).forEach { numbers.moveEntries(it, to) } }
    suspend fun mergeGroups(from: Long, into: Long) = withContext(Dispatchers.IO) {
        snapshot("Before merging groups")
        db.withTransaction { numbers.moveAll(from, into); numbers.deleteEntriesOf(from); if (numbers.groups().firstOrNull { it.id == from }?.kind == GroupKind.CUSTOM.name) numbers.deleteGroup(from) }
    }

    suspend fun conflicts(): List<NumberConflict> = withContext(Dispatchers.IO) {
        RuleConflicts.numberConflicts(numbers.groups().map { it.toDomain() }, numbers.entries().map { it.toDomain() })
    }

    /** Puts a sender into a built-in group (used by New & Unrecognized and the conversation menu). */
    suspend fun addSenderToKind(sender: String, kind: GroupKind): Long? = withContext(Dispatchers.IO) {
        val g = numbers.groups().firstOrNull { it.kind == kind.name } ?: return@withContext null
        addSender(g.id, sender)
        g.id
    }

    suspend fun addSender(groupId: Long, sender: String) = withContext(Dispatchers.IO) {
        val core = Senders.core(sender)
        // One group per sender: a number never sits in two groups from this action.
        val rows = numbers.entries().filter { it.matchType == EntryMatch.EXACT.name && it.key == NumberEntries.keyOf(core, EntryMatch.EXACT) && it.groupId != groupId }
        if (rows.isNotEmpty()) numbers.deleteEntries(rows.map { it.id })
        numbers.insertEntries(listOf(NumberEntry(groupId = groupId, value = sender.trim(), match = EntryMatch.EXACT).toEntity()))
    }

    // ===================================================== text rules ==
    fun observeContentGroups() = content.observeGroups()
    fun observeContentRules() = content.observeRules()
    fun observeCombined() = content.observeCombined()

    suspend fun saveContentGroup(g: ContentGroup): Long = withContext(Dispatchers.IO) {
        if (g.id == 0L) content.insertGroup(g.toEntity()) else { content.updateGroup(g.toEntity()); g.id }
    }
    suspend fun deleteContentGroup(id: Long) = withContext(Dispatchers.IO) { db.withTransaction { content.detachRules(id); content.deleteGroup(id) } }
    suspend fun saveContentRule(r: ContentRule): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (r.id == 0L) content.insertRule(r.copy(createdAt = now, modifiedAt = now).toEntity())
        else { content.updateRule(r.copy(modifiedAt = now).toEntity()); r.id }
    }
    suspend fun deleteContentRule(id: Long) = withContext(Dispatchers.IO) { content.deleteRule(id) }
    suspend fun saveCombined(r: CombinedRule): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (r.id == 0L) content.insertCombined(r.copy(createdAt = now, modifiedAt = now).toEntity())
        else { content.updateCombined(r.copy(modifiedAt = now).toEntity()); r.id }
    }
    suspend fun deleteCombined(id: Long) = withContext(Dispatchers.IO) { content.deleteCombined(id) }

    // ============================================== simulation / why ==
    suspend fun simulateContent(rule: ContentRule, limit: Int = 3000): SimResult = withContext(Dispatchers.Default) {
        RuleSimulator.contentRule(rule, db.messages().newest(limit).map { SimMessage(it.id, it.sender, it.body) })
    }
    suspend fun simulateNumbers(bulk: String, limit: Int = 3000): SimResult = withContext(Dispatchers.Default) {
        val es = NumberEntries.parseBulk(bulk).map { (v, m) -> NumberEntry(groupId = 1, value = v, match = m) }
        RuleSimulator.numberGroup(es, db.messages().newest(limit).map { SimMessage(it.id, it.sender, it.body) })
    }

    // ============================================================ versions ==
    fun observeVersions() = db.ruleVersions().observe()

    suspend fun snapshot(label: String): Long = withContext(Dispatchers.IO) {
        val j = JSONObject()
        j.put("groups", JSONArray(numbers.groups().map { g -> JSONObject().apply {
            put("id", g.id); put("name", g.name); put("description", g.description); put("kind", g.kind); put("action", g.action); put("categoryId", g.categoryId ?: JSONObject.NULL)
            put("label", g.label ?: JSONObject.NULL); put("enabled", g.enabled); put("priority", g.priority); put("allowSender", g.allowSender); put("forceKeep", g.forceKeep)
            put("stop", g.stopProcessing); put("createdAt", g.createdAt); put("modifiedAt", g.modifiedAt) } }))
        j.put("entries", JSONArray(numbers.entries().map { e -> JSONArray(listOf(e.groupId, e.value, e.matchType, e.key, e.note)) }))
        j.put("contentGroups", JSONArray(content.groups().map { g -> JSONObject().apply { put("id", g.id); put("name", g.name); put("description", g.description); put("enabled", g.enabled) } }))
        j.put("contentRules", JSONArray(content.rules().map { r -> JSONObject().apply {
            put("id", r.id); put("groupId", r.groupId ?: JSONObject.NULL); put("name", r.name); put("keywords", r.keywords); put("phrases", r.phrases); put("excluded", r.excluded)
            put("regex", r.regex ?: JSONObject.NULL); put("matchAll", r.matchAll); put("caseSensitive", r.caseSensitive); put("wholeWord", r.wholeWord); put("kind", r.kind)
            put("action", r.action); put("categoryId", r.categoryId ?: JSONObject.NULL); put("label", r.label ?: JSONObject.NULL); put("enabled", r.enabled); put("priority", r.priority)
            put("allowSender", r.allowSender); put("forceKeep", r.forceKeep); put("stop", r.stopProcessing); put("builtIn", r.builtIn); put("createdAt", r.createdAt); put("modifiedAt", r.modifiedAt) } }))
        j.put("combined", JSONArray(content.combined().map { c -> JSONObject().apply {
            put("id", c.id); put("name", c.name); put("senders", c.senderGroupIds); put("unknown", c.includeUnknownSenders); put("contents", c.contentGroupIds); put("op", c.op)
            put("priority", c.priority); put("action", c.action); put("categoryId", c.categoryId ?: JSONObject.NULL); put("label", c.label ?: JSONObject.NULL); put("enabled", c.enabled)
            put("allowSender", c.allowSender); put("forceKeep", c.forceKeep); put("createdAt", c.createdAt); put("modifiedAt", c.modifiedAt) } }))
        j.put("legacy", JSONArray(db.rules().all().map { r -> JSONObject().apply {
            put("id", r.id); put("name", r.name); put("field", r.field); put("type", r.type); put("pattern", r.pattern); put("categoryId", r.categoryId ?: JSONObject.NULL)
            put("priority", r.priority); put("enabled", r.enabled); put("forceKeep", r.forceKeep); put("allowSender", r.allowSender); put("stop", r.stopProcessing); put("builtIn", r.builtIn) } }))
        val text = j.toString()
        val id = db.ruleVersions().insert(RuleVersionEntity(ts = System.currentTimeMillis(), label = label, snapshot = text, size = text.length))
        db.ruleVersions().trim(30)
        id
    }

    private fun JSONObject.str(k: String): String? = if (isNull(k)) null else getString(k)
    private fun JSONArray.strings(): List<String> = (0 until length()).map { getString(it) }
    private fun JSONArray.longs(): List<Long> = (0 until length()).map { getLong(it) }

    /** Brings back an earlier version of all rules. The state before is saved first, so a rollback can be rolled back. */
    suspend fun restore(versionId: Long): Boolean = withContext(Dispatchers.IO) {
        val v = db.ruleVersions().get(versionId) ?: return@withContext false
        snapshot("Before returning to “${v.label}”")
        val j = JSONObject(v.snapshot)
        db.withTransaction {
            for (g in numbers.groups()) { numbers.deleteEntriesOf(g.id); numbers.deleteGroup(g.id) }
            for (g in content.groups()) content.deleteGroup(g.id)
            for (r in content.rules()) content.deleteRule(r.id)
            for (c in content.combined()) content.deleteCombined(c.id)
            for (e in db.rules().all()) db.rules().delete(e)
            val gs = j.getJSONArray("groups")
            for (i in 0 until gs.length()) gs.getJSONObject(i).let { o ->
                numbers.insertGroup(NumberGroupEntity(o.getLong("id"), o.getString("name"), o.getString("description"), o.getString("kind"), o.getString("action"), o.str("categoryId"), o.str("label"),
                    o.getBoolean("enabled"), o.getInt("priority"), o.getBoolean("allowSender"), o.getBoolean("forceKeep"), o.getBoolean("stop"), o.getLong("createdAt"), o.getLong("modifiedAt")))
            }
            val es = j.getJSONArray("entries")
            numbers.insertEntries((0 until es.length()).map { i -> es.getJSONArray(i).let { a -> NumberEntryEntity(0, a.getLong(0), a.getString(1), a.getString(2), a.getString(3), a.getString(4)) } })
            val cgs = j.getJSONArray("contentGroups")
            for (i in 0 until cgs.length()) cgs.getJSONObject(i).let { o -> content.insertGroup(ContentGroupEntity(o.getLong("id"), o.getString("name"), o.getString("description"), o.getBoolean("enabled"), 0)) }
            val crs = j.getJSONArray("contentRules")
            content.insertRules((0 until crs.length()).map { i -> crs.getJSONObject(i).let { o ->
                ContentRuleEntity(o.getLong("id"), if (o.isNull("groupId")) null else o.getLong("groupId"), o.getString("name"), o.getJSONArray("keywords").strings().joinToString("\u001F"),
                    o.getJSONArray("phrases").strings().joinToString("\u001F"), o.getJSONArray("excluded").strings().joinToString("\u001F"), o.str("regex"), o.getBoolean("matchAll"),
                    o.getBoolean("caseSensitive"), o.getBoolean("wholeWord"), o.getString("kind"), o.getString("action"), o.str("categoryId"), o.str("label"), o.getBoolean("enabled"),
                    o.getInt("priority"), o.getBoolean("allowSender"), o.getBoolean("forceKeep"), o.getBoolean("stop"), o.getBoolean("builtIn"), o.getLong("createdAt"), o.getLong("modifiedAt")) } })
            val cbs = j.getJSONArray("combined")
            for (i in 0 until cbs.length()) cbs.getJSONObject(i).let { o ->
                content.insertCombined(CombinedRuleEntity(o.getLong("id"), o.getString("name"), o.getJSONArray("senders").longs().joinToString(","), o.getBoolean("unknown"),
                    o.getJSONArray("contents").longs().joinToString(","), o.getString("op"), o.getInt("priority"), o.getString("action"), o.str("categoryId"), o.str("label"),
                    o.getBoolean("enabled"), o.getBoolean("allowSender"), o.getBoolean("forceKeep"), o.getLong("createdAt"), o.getLong("modifiedAt")))
            }
            val ls = j.getJSONArray("legacy")
            db.rules().insertAll((0 until ls.length()).map { i -> ls.getJSONObject(i).let { o ->
                RuleEntity(o.getLong("id"), o.getString("name"), o.getString("field"), o.getString("type"), o.getString("pattern"), o.str("categoryId"), o.getInt("priority"),
                    o.getBoolean("enabled"), o.getBoolean("forceKeep"), o.getBoolean("allowSender"), o.getBoolean("stop"), o.getBoolean("builtIn")) } })
        }
        true
    }

    // ===================================================== discovery ==
    fun observePending() = db.discovery().observePending()
    fun observePendingCount() = db.discovery().observePendingCount()
    fun observeResolved() = db.discovery().observeResolved()

    /** Records unfamiliar senders / texts. Called once per received message; the same sender never creates a second record. */
    suspend fun observe(items: List<ObservationInput>, keepExamples: Boolean, watchKnown: Boolean) = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext
        val patterns = patternMemory()
        db.withTransaction {
            for (i in items) {
                val pattern = DiscoveryEngine.patternKey(i.body)
                val contentKnown = i.contentKnown || patterns.knows(pattern)
                val kind = DiscoveryEngine.kindFor(i.senderKnown, contentKnown, watchKnown) ?: continue
                val key = DiscoveryEngine.keyFor(kind, i.sender, i.body)
                val old = db.discovery().byKey(key)?.toDomain()
                val o = DiscoveryEngine.observe(old, kind, i.sender, i.body, i.ts, i.aiCategoryId, i.aiConfidence, keepExamples)
                db.discovery().upsert(o.toEntity())
            }
        }
    }

    suspend fun resolve(o: Observation, decision: ReviewDecision, categoryId: String?) = withContext(Dispatchers.IO) {
        db.discovery().upsert(o.copy(status = if (decision == ReviewDecision.DISMISS) ReviewStatus.DISMISSED else ReviewStatus.RESOLVED,
            decision = decision, userCategoryId = categoryId, resolvedAt = System.currentTimeMillis()).toEntity())
        if (o.patternKey.isNotEmpty() && categoryId != null && decision != ReviewDecision.DISMISS)
            db.learning().addPattern(PatternEntity(o.patternKey, categoryId, System.currentTimeMillis()))
    }

    /** Turns a pending text record into a text rule from its pattern words. */
    suspend fun contentRuleFromObservation(o: Observation, categoryId: String, action: RuleAction): Long = withContext(Dispatchers.IO) {
        val words = o.patternKey.split('+').filter { it.isNotBlank() }
        saveContentRule(ContentRule(name = "Text: " + words.joinToString(" "), keywords = words, matchAll = true, action = action, categoryId = categoryId, priority = 55))
    }

    suspend fun clearDiscovery() = withContext(Dispatchers.IO) { db.discovery().clear() }
    suspend fun clearExamples() = withContext(Dispatchers.IO) { db.discovery().clearExamples() }

    // ============================================= history / learning ==
    fun observeHistory(n: Int = 200) = db.learning().observeHistory(n)
    suspend fun addHistory(h: List<HistoryEntry>) = withContext(Dispatchers.IO) { if (h.isNotEmpty()) db.learning().addHistory(h.map { it.toEntity() }) }
    suspend fun historyOf(messageId: Long) = withContext(Dispatchers.IO) { db.learning().historyOfMessage(messageId)?.toDomain() }
    suspend fun addFeedback(f: Feedback) = withContext(Dispatchers.IO) { db.learning().addFeedback(f.toEntity()) }

    suspend fun suggestions(): List<RuleSuggestion> = withContext(Dispatchers.IO) {
        val fb = db.learning().feedback(2000).map { it.toDomain() }
        val hist = db.learning().recentHistory(5000).map { it.toDomain() }
        val rejected = db.learning().rejected().map { it.ref }.toSet()
        val existing = numbers.entries().filter { it.matchType == EntryMatch.EXACT.name }.map { it.key }.toSet()
        RuleSuggestionEngine.suggest(fb, hist, Cats.PROMO, existing, rejected, db.learning().patterns().map { it.patternKey }.toSet())
    }

    suspend fun rejectSuggestion(ref: String) = addFeedback(Feedback(ts = System.currentTimeMillis(), kind = FeedbackKind.SUGGESTION_REJECTED, senderCore = "", patternKey = "", fromCategoryId = null, toCategoryId = null, ref = ref))

    /** Approves a suggestion: creates the group entry or text rule, and remembers the decision. */
    suspend fun approve(s: RuleSuggestion) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        when (s.kind) {
            SuggestionKind.SENDER_TO_CATEGORY -> {
                val gid = saveGroup(NumberGroup(name = "Learned: ${s.categoryId}", description = "Created from your own moves.", action = RuleAction.MOVE_TO_CATEGORY, categoryId = s.categoryId, priority = 55))
                numbers.insertEntries(listOf(NumberEntry(groupId = gid, value = s.senderCore ?: "", match = EntryMatch.EXACT).toEntity()))
            }
            SuggestionKind.BLOCK_SENDER -> addSenderToKind(s.senderCore ?: "", GroupKind.BLOCKED)
            SuggestionKind.CONTENT_RULE -> saveContentRule(ContentRule(name = "Learned: " + s.keywords.joinToString(" "), keywords = s.keywords, matchAll = true,
                action = RuleAction.MOVE_TO_CATEGORY, categoryId = s.categoryId, priority = 55))
        }
        addFeedback(Feedback(ts = now, kind = FeedbackKind.RULE_APPROVED, senderCore = s.senderCore ?: "", patternKey = s.keywords.sorted().joinToString("+"), fromCategoryId = null, toCategoryId = s.categoryId, ref = s.ref))
    }

    /** Confidence of automatic decisions against what you did afterwards. */
    suspend fun calibration(): CalibrationReport = withContext(Dispatchers.IO) {
        val hist = db.learning().recentHistory(5000).map { it.toDomain() }.filter { it.source == ClassificationSource.AI || it.source == ClassificationSource.LEARNED }
        val fb = db.learning().feedback(5000).map { it.toDomain() }.filter { it.kind == FeedbackKind.CORRECTED }
        val corrected = fb.groupBy { it.senderCore }.mapValues { e -> e.value.maxOf { it.ts } }
        ConfidenceCalibrator.calibrate(hist.map { it.confidence to ((corrected[it.senderCore] ?: 0L) <= it.ts) })
    }

    /** Wipes learning data (history, feedback, approved patterns). Rules and groups are not touched. */
    suspend fun clearLearning() = withContext(Dispatchers.IO) {
        db.learning().clearHistory(); db.learning().clearFeedback(); db.learning().clearPatterns()
    }
    suspend fun purgeOld(days: Int) = withContext(Dispatchers.IO) {
        db.learning().purgeHistory(System.currentTimeMillis() - days * 86_400_000L)
        db.discovery().purgeResolved(System.currentTimeMillis() - days * 86_400_000L)
    }
}

data class ObservationInput(
    val sender: String, val body: String, val ts: Long, val senderKnown: Boolean, val contentKnown: Boolean,
    val aiCategoryId: String?, val aiConfidence: Float,
)
