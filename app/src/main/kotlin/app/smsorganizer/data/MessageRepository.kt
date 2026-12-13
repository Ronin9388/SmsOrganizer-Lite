package app.smsorganizer.data

import android.content.Context
import androidx.room.withTransaction
import app.smsorganizer.domain.*
import app.smsorganizer.sms.SmsProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

data class Incoming(
    val sender: String, val body: String, val timestamp: Long,
    val subscriptionId: Int = -1, val providerId: Long? = null, val alreadyRead: Boolean = false,
    /** A message you sent (the sender field then holds the recipient). */
    val outgoing: Boolean = false,
)

/**
 * All message / list / rule / people logic. Everything heavy runs off the main thread and writes in batched transactions:
 * the old version re-sorted thousands of messages one by one on the main thread, which froze the app until Android killed it
 * (that was the "Allow sender closes the app" crash).
 */
class MessageRepository(
    private val ctx: Context,
    private val db: AppDb,
    private val settings: SettingsStore,
    private val contacts: ContactsLookup,
) {
    /** Group-based rules, New & Unrecognized, learning history. */
    val rules = RulesRepository(db, settings)
    private val seedLock = Mutex()
    private val resortLock = Mutex()

    // =========================================================== setup ==
    /** First run: create the default lists and rules. After that they are yours to edit or delete. Later versions add new defaults once. */
    suspend fun ensureSeeded() = seedLock.withLock {
        val st = settings.flow.first()
        if (!st.defaultsSeeded) {
            db.categories().insertIfMissing(DefaultCategories.all().map { it.toEntity() })
            if (db.rules().all().none { it.builtIn }) db.rules().insertAll(DefaultRules.all().map { it.toEntity() })
            settings.update { copy(defaultsSeeded = true, defaultsVersion = DEFAULTS_VERSION) }
        } else if (st.defaultsVersion < DEFAULTS_VERSION) {
            // v2: the "bank" -> Finance rule. Added once, never re-added if you delete or edit it.
            if (db.rules().all().none { it.name == DefaultRules.BANK_RULE_NAME }) db.rules().insert(DefaultRules.bankRule().toEntity())
            // v3: the separate People list and the Persian "verification code" rule. Added once; yours to edit or delete afterwards.
            db.categories().insertIfMissing(listOf(DefaultCategories.peopleCategory().toEntity()))
            if (db.rules().all().none { it.name == DefaultRules.PERSIAN_OTP_RULE_NAME }) db.rules().insert(DefaultRules.persianOtpRule().toEntity())
            // v4: more spellings of "رمز یک بار مصرف". Merged into the rule you already have, so your own words and edits stay.
            db.rules().all().firstOrNull { it.name == DefaultRules.PERSIAN_OTP_RULE_NAME }?.let { old ->
                db.rules().update(old.copy(pattern = ContentWords.merge(old.pattern, Keywords.split(DefaultRules.PERSIAN_OTP_WORDS))))
            }
            settings.update { copy(defaultsVersion = DEFAULTS_VERSION) }
        }
    }

    /** Called when the app starts. The Trash was removed: anything still in it from older versions goes back to its list. */
    suspend fun housekeeping() {
        val ids = db.messages().trashIds()
        if (ids.isNotEmpty()) restore(ids)
    }

    @Volatile private var modelCache: LearnedModel? = null
    @Volatile private var modelAt = 0L

    /** Trained from your manual moves; rebuilt when stale (every couple of minutes) or after you move something. */
    private suspend fun learnedModel(): LearnedModel {
        val now = System.currentTimeMillis()
        modelCache?.let { if (now - modelAt < 120_000) return it }
        val b = LearnedModel.Builder()
        db.messages().lessons(1500).forEach { b.add(it.sender, it.body, it.categoryId) }
        return b.build().also { modelCache = it; modelAt = now }
    }

    /** How many of your moves the app can learn from right now. */
    suspend fun lessonCount(): Int = learnedModel().examples
    fun forgetLessons() { modelCache = null; modelAt = 0 }

    private suspend fun buildPipeline(s: AppSettings): Pipeline {
        ensureSeeded()
        rules.ensureReady()
        val ruleSet = rules.loadRuleSet()
        val prof = Perf.profile(s.perfMode)
        val cats = db.categories().all().map { it.toDomain() }
        val engine = RuleEngine(db.rules().all().map { it.toDomain() })
        val people = PeopleIndex(db.people().all().map { it.toDomain() })
        val learned = db.corrections().all().associate { it.senderCore to it.categoryId }
        val approved = db.approved().all().map { it.senderCore }.toHashSet()
        val memory: Map<String, String> = if (s.senderMemory) db.messages().senderMemory().associate { it.senderCore to it.categoryId } else emptyMap()
        val aiOn = s.pipeline.aiEnabled && "categorize" in s.aiCaps && prof.keywordAiOnArrival
        val cfg = s.pipeline.copy(aiEnabled = aiOn)
        val model = if (s.pipeline.learnAuto && prof.keywordAiOnArrival) learnedModel() else null
        val catIds = cats.map { it.id }.toHashSet()
        val policy = ConfidencePolicy(autoAt = s.confAutoAt, reviewAt = s.confReviewAt, allowMidAuto = s.confMidAuto, learnAt = s.pipeline.learnThreshold)
        return Pipeline(engine, cats, people, BundledClassifier(learned), cfg, { contacts.isKnown(it) }, { it in approved }, { memory[it] },
            redesign = Pipeline.RedesignConfig(ruleSet, s.classificationMode, policy),
            learner = model?.let { m -> { snd: String, body: String -> m.predict(snd, body)?.takeIf { it.categoryId in catIds } } })
    }

    // ===================================================== decisions ==
    private fun newEntity(i: Incoming, d: Decision, seen: Boolean, aiState: Int) = MessageEntity(
        id = 0, providerId = i.providerId, sender = i.sender, senderCore = Senders.core(i.sender), body = i.body,
        timestamp = i.timestamp, subscriptionId = i.subscriptionId, categoryId = d.categoryId, bucket = d.bucket.name,
        confidence = d.confidence, source = d.source.name, seen = seen, otp = d.extracted.otp, amount = d.extracted.amount,
        dueDate = d.extracted.dueDate, matchedRuleId = d.matchedRuleId,
        suggestedCategoryId = d.suggestion?.categoryId, suggestedConfidence = d.suggestion?.confidence ?: 0f,
        silenced = d.silence, priority = d.priority, locked = d.locked, personId = d.personId, aiState = aiState,
    )

    private fun outgoingEntity(i: Incoming) = MessageEntity(
        id = 0, providerId = i.providerId, sender = i.sender, senderCore = Senders.core(i.sender), body = i.body,
        timestamp = i.timestamp, subscriptionId = i.subscriptionId, categoryId = Cats.PERSONAL, bucket = Bucket.PRIMARY.name,
        confidence = 1f, source = Source.DEFAULT.name, seen = true, otp = null, amount = null, dueDate = null, matchedRuleId = null,
        suggestedCategoryId = null, suggestedConfidence = 0f, silenced = true, priority = false, locked = false, personId = null,
        aiState = 0, outgoing = true,
    )

    /** Re-runs the pipeline for one stored message. Hand-made moves, pins, archive and trash are kept. */
    private fun redecide(p: Pipeline, m: MessageEntity): MessageEntity {
        if (m.outgoing) return m
        val handMade = m.source == Source.USER.name || m.source == Source.USER_ONE.name
        val d = p.decide(m.sender, m.body, if (handMade) m.categoryId else null)
        return m.copy(
            categoryId = d.categoryId, bucket = m.manualBucket ?: d.bucket.name, confidence = d.confidence,
            source = if (m.source == Source.USER_ONE.name) m.source else d.source.name,
            seen = m.seen || d.markRead, otp = d.extracted.otp, amount = d.extracted.amount, dueDate = d.extracted.dueDate,
            matchedRuleId = d.matchedRuleId, suggestedCategoryId = d.suggestion?.categoryId, suggestedConfidence = d.suggestion?.confidence ?: 0f,
            silenced = d.silence, priority = d.priority, locked = d.locked, personId = d.personId,
        )
    }

    private suspend fun resort(p: Pipeline, rows: List<MessageEntity>) {
        rows.asSequence().filter { !it.outgoing && it.bucket != Bucket.TRASH.name }.chunked(200).forEach { chunk ->
            val changed = chunk.mapNotNull { m -> redecide(p, m).takeIf { it != m } }
            if (changed.isNotEmpty()) db.withTransaction { db.messages().updateAll(changed) }
            yield()
        }
    }

    /**
     * Re-run the pipeline after a list / rule / people / strict change. Runs in the background in small batches. In the lighter
     * performance modes only the newest messages are re-sorted automatically; "Re-sort everything" in Settings does the rest.
     */
    suspend fun reclassifyAll(everything: Boolean = false) = withContext(Dispatchers.Default) {
        resortLock.withLock {
            val s = settings.flow.first()
            val limit = if (everything) 0 else Perf.profile(s.perfMode).autoResortLimit
            val p = buildPipeline(s)
            resort(p, if (limit > 0) db.messages().newest(limit) else db.messages().all())
        }
    }

    /** Re-sorts only the messages of these senders (used by Allow sender, People and moves, so they stay instant). */
    private suspend fun reclassifyCores(cores: Collection<String>) = withContext(Dispatchers.Default) {
        resortLock.withLock {
            val p = buildPipeline(settings.flow.first())
            resort(p, cores.distinct().flatMap { db.messages().bySender(it) })
        }
    }

    /** Re-sorts these senders' messages (used after a sender is put in a group). */
    suspend fun resortSenders(cores: Collection<String>) = reclassifyCores(cores.filter { it.isNotEmpty() })

    /** "Why would this message go there?": runs the real sorting on a sample without saving anything. */
    suspend fun explain(sender: String, body: String): Decision = withContext(Dispatchers.Default) {
        buildPipeline(settings.flow.first()).decide(sender, body)
    }

    // ============================================================ ingest ==
    /** Returns the rows that were actually new (duplicates are skipped). Unsorted messages from NEW numbers are queued for the AI manager. */
    suspend fun ingestAll(items: List<Incoming>): List<MessageEntity> = withContext(Dispatchers.Default) {
        if (items.isEmpty()) return@withContext emptyList()
        val s = settings.flow.first()
        val prof = Perf.profile(s.perfMode)
        val p = buildPipeline(s)
        val pending = ArrayList<MessageEntity>(items.size)
        val coresSeenInBatch = HashSet<String>()
        val seen = ArrayList<ObservationInput>()
        val history = ArrayList<HistoryEntry>()
        for (i in items) {
            // Same sender+body within 2 minutes = same message (provider vs broadcast timestamps differ slightly).
            if (db.messages().countNear(i.sender, i.body, i.outgoing, i.timestamp - 120_000, i.timestamp + 120_000) > 0) continue
            if (i.outgoing) { pending += outgoingEntity(i); continue }
            val d = p.decide(i.sender, i.body)
            val core = Senders.core(i.sender)
            val isNewNumber = coresSeenInBatch.add(core) && db.messages().countBySender(core) == 0
            // Only unsorted messages from numbers we have never seen go to the AI manager. Everything else is sorted without it.
            val queue = if (prof.backgroundReview && d.source == Source.DEFAULT && d.personId == null && isNewNumber) 1 else 0
            pending += newEntity(i, d, seen = i.alreadyRead || d.markRead, aiState = queue)
            val senderKnown = d.senderListed || !isNewNumber || d.personId != null || d.source == Source.USER || d.source == Source.PERSON
            val contentKnown = d.contentKnown || (d.source != Source.DEFAULT && d.source != Source.AI && d.source != Source.LEARNED)
            seen += ObservationInput(i.sender, i.body, i.timestamp, senderKnown, contentKnown, d.suggestion?.categoryId ?: if (d.source == Source.AI) d.categoryId else null,
                d.suggestion?.confidence ?: if (d.source == Source.AI) d.confidence else 0f)
            history += HistoryEntry(ts = i.timestamp, senderCore = core, patternKey = DiscoveryEngine.patternKey(i.body),
                action = if (d.blocked) RuleAction.BLOCK else if (d.requiresReview) RuleAction.REVIEW else RuleAction.MOVE_TO_CATEGORY,
                categoryId = d.categoryId, source = d.ruleSource ?: when (d.source) {
                    Source.AI -> ClassificationSource.AI; Source.LEARNED -> ClassificationSource.LEARNED; Source.MEMORY -> ClassificationSource.MEMORY
                    Source.PERSON -> ClassificationSource.PERSON; Source.USER, Source.USER_ONE -> ClassificationSource.USER_DECISION
                    else -> if (d.conflict) ClassificationSource.CONFLICT else ClassificationSource.REVIEW },
                confidence = d.confidence, explanation = d.explanation, label = d.labels.firstOrNull())
        }
        if (pending.isEmpty()) return@withContext emptyList()
        val ids = db.withTransaction { db.messages().insertAll(pending) }
        val inserted = pending.zip(ids).filter { it.second != -1L }.map { (e, id) -> e.copy(id = id) }
        runCatching {
            // Only messages that were really new are recorded; a failure here must never lose a message.
            val okKeys = inserted.map { it.sender to it.timestamp }.toHashSet()
            rules.observe(seen.filter { (it.sender to it.ts) in okKeys }, s.keepExamples, s.watchKnownSenders)
            rules.addHistory(history.mapNotNull { h -> inserted.firstOrNull { it.senderCore == h.senderCore && it.timestamp == h.ts }?.let { m -> h.copy(messageId = m.id) } })
        }
        inserted
    }

    suspend fun ingest(i: Incoming): MessageEntity? = ingestAll(listOf(i)).firstOrNull()

    /** A message you just sent: kept in the conversation. Not de-duplicated (you may send the same text twice). */
    suspend fun recordOutgoing(to: String, body: String, subId: Int, providerId: Long?): Long = withContext(Dispatchers.IO) {
        val e = outgoingEntity(Incoming(to, body, System.currentTimeMillis(), subId, providerId, outgoing = true)).copy(sendStatus = 1)
        db.messages().insert(e)
    }

    /** The SIM this conversation last came in on, so replies leave through the same SIM. */
    suspend fun preferredSubscription(core: String): Int = db.messages().lastSubscription(core) ?: -1

    suspend fun markSeen(id: Long) = db.messages().markSeen(id)
    suspend fun markThreadSeen(core: String) = db.messages().markSenderSeen(core)

    // ============================================================ bulk ==
    private suspend fun forChunks(ids: List<Long>, f: suspend (List<Long>) -> Unit) { ids.distinct().chunked(500).forEach { f(it) } }

    suspend fun setSeen(ids: List<Long>, seen: Boolean) = forChunks(ids) { db.messages().setSeen(it, seen) }
    suspend fun setPinned(ids: List<Long>, pinned: Boolean) = forChunks(ids) { db.messages().setPinned(it, pinned) }
    suspend fun archive(ids: List<Long>) = forChunks(ids) { db.messages().setManualBucket(it, Bucket.ARCHIVE.name) }
    suspend fun trash(ids: List<Long>) = forChunks(ids) { db.messages().setManualBucket(it, Bucket.TRASH.name) }

    /** Takes messages out of Archive / Trash and sorts them again. */
    suspend fun restore(ids: List<Long>) = withContext(Dispatchers.Default) {
        val p = buildPipeline(settings.flow.first())
        forChunks(ids) { chunk ->
            val rows = db.messages().getAll(chunk).map { it.copy(manualBucket = null) }
            db.withTransaction { db.messages().updateAll(rows.map { redecide(p, it) }) }
        }
    }

    /** Erases messages for good, from this app and (when we are the default SMS app) from the phone's own SMS store. */
    suspend fun deleteForever(ids: List<Long>) = withContext(Dispatchers.IO) {
        forChunks(ids) { chunk ->
            SmsProvider.deleteByProviderIds(ctx, db.messages().providerIds(chunk))
            db.messages().deleteIds(chunk)
        }
    }


    /** Pinned state of the given rows (true when ALL are pinned). Used to toggle. */
    suspend fun allPinned(ids: List<Long>): Boolean = ids.chunked(500).flatMap { db.messages().getAll(it) }.let { r -> r.isNotEmpty() && r.all { it.pinned } }
    suspend fun allSeen(ids: List<Long>): Boolean = ids.chunked(500).flatMap { db.messages().getAll(it) }.let { r -> r.isNotEmpty() && r.all { it.seen } }

    /**
     * Files messages under [to]. With [wholeSender] every message from the same senders moves too (the new default: sending
     * one contact to a list sends all of them). Future messages follow through sender memory, or through an editable rule with [always].
     */
    suspend fun moveMessages(ids: List<Long>, to: String, wholeSender: Boolean, always: Boolean = false) = withContext(Dispatchers.Default) {
        resortLock.withLock {
            val s = settings.flow.first()
            val picked = ids.distinct().chunked(500).flatMap { db.messages().getAll(it) }
            if (picked.isEmpty()) return@withLock
            val cores = picked.map { it.senderCore }.filter { it.isNotEmpty() }.toSet()
            if (always) for (c in cores) upsertAlwaysRule(c, to)
            val pickedIds = picked.map { it.id }.toHashSet()
            val extra = if (wholeSender) cores.flatMap { db.messages().bySender(it) }.filter { !it.outgoing && it.id !in pickedIds } else emptyList()
            val p = buildPipeline(s)
            val one = if (wholeSender) Source.USER else Source.USER_ONE
            val updated = picked.filter { !it.outgoing }.map {
                redecide(p, it.copy(categoryId = to, source = one.name, suggestedCategoryId = null, aiState = 0, manualBucket = null))
            } + extra.map {
                redecide(p, it.copy(categoryId = to, source = Source.USER.name, suggestedCategoryId = null, aiState = 0))
            }
            updated.chunked(300).forEach { c -> db.withTransaction { db.messages().updateAll(c) } }
            if ("learn" in s.aiCaps) { for (c in cores) db.corrections().upsert(Correction(c, to)) }
            runCatching {
                val now = System.currentTimeMillis()
                for (m in picked.filter { !it.outgoing }) {
                    if (m.categoryId == to) continue
                    rules.addFeedback(Feedback(ts = now, kind = FeedbackKind.CORRECTED, senderCore = m.senderCore, patternKey = DiscoveryEngine.patternKey(m.body), fromCategoryId = m.categoryId, toCategoryId = to))
                }
            }
            modelAt = 0   // retrain from this move
        }
    }

    private suspend fun upsertAlwaysRule(core: String, to: String) {
        val name = "Always: $core"
        val old = db.rules().all().firstOrNull { it.name == name }
        if (old != null) db.rules().update(old.copy(categoryId = to))
        else db.rules().insert(Rule(name = name, field = MatchField.SENDER, type = MatchType.CONTAINS, pattern = core, categoryId = to, priority = 150).toEntity())
    }

    /** The list used for "Junk" actions and for rejected AI proposals: the first list that goes to the Junk log. */
    suspend fun junkCategoryId(): String? {
        val all = db.categories().all().map { it.toDomain() }
        return (all.firstOrNull { it.id == Cats.PROMO && it.isLogged } ?: all.firstOrNull { it.isLogged && CatAction.ARCHIVE !in it.actions } ?: all.firstOrNull { it.isLogged })?.id
    }

    // ======================================================= notification buttons ==
    /** "Delete" on a notification: the text goes to the Junk list, its typical words become a junk rule, and it is marked read. */
    suspend fun deleteToJunk(id: Long): Boolean = withContext(Dispatchers.Default) {
        val m = db.messages().getAll(listOf(id)).firstOrNull() ?: return@withContext false
        val junk = junkCategoryId()
        if (junk == null) { setSeen(listOf(id), true); return@withContext false }
        moveMessages(listOf(id), junk, wholeSender = false)
        setSeen(listOf(id), true)
        val words = ContentWords.fromBody(m.body)
        if (words.isNotEmpty()) {
            val old = db.rules().all().firstOrNull { it.name == DELETED_RULE }
            if (old != null) db.rules().update(old.copy(pattern = ContentWords.merge(old.pattern, words), categoryId = junk))
            else db.rules().insert(Rule(name = DELETED_RULE, field = MatchField.BODY, type = MatchType.KEYWORDS, pattern = Keywords.join(words), categoryId = junk, priority = 90).toEntity())
            // No full re-sort here: that made the button slow. The rule applies to every message that arrives from now on.
        }
        true
    }

    /** "Read" on a notification. */
    suspend fun markRead(id: Long) { setSeen(listOf(id), true) }

    /** Sends everything from this message's sender to Junk, keeps future messages there (editable "Always" rule) and silences them. Returns the notification ids to cancel. */
    suspend fun junkSender(id: Long): List<Long> = withContext(Dispatchers.Default) {
        val m = db.messages().getAll(listOf(id)).firstOrNull() ?: return@withContext emptyList()
        val junk = junkCategoryId() ?: return@withContext emptyList()
        moveMessages(listOf(id), junk, wholeSender = true, always = true)
        val ids = db.messages().bySender(m.senderCore).map { it.id }
        setSeen(ids, true)
        ids
    }

    suspend fun message(id: Long): MessageEntity? = db.messages().getAll(listOf(id)).firstOrNull()

    // ----- single-message helpers kept for the existing screens -----
    suspend fun approveSender(m: MessageEntity) {
        db.approved().insert(ApprovedSender(m.senderCore, System.currentTimeMillis()))
        contacts.clear()
        reclassifyCores(listOf(m.senderCore))
    }

    /** Moves a message (and, per your setting, everything else from its sender) into a list. */
    suspend fun correct(m: MessageEntity, to: String) = moveMessages(listOf(m.id), to, wholeSender = settings.flow.first().moveWholeSender)

    suspend fun alwaysSort(m: MessageEntity, to: String) = moveMessages(listOf(m.id), to, wholeSender = true, always = true)

    // ======================================================= lists ==
    /** Creates (blank id) or updates a list. Optional keywords (comma separated) become one editable rule. Returns the list id. */
    suspend fun saveCategory(c: Category, keywords: List<String> = emptyList()): String {
        ensureSeeded()
        val id = c.id.ifBlank { "c_" + java.util.UUID.randomUUID().toString().take(8) }
        val pos = if (c.id.isBlank()) db.categories().maxPosition() + 1 else c.position
        db.categories().upsert(c.copy(id = id, position = pos).toEntity())
        val kw = Keywords.join(keywords)
        if (kw.isNotEmpty()) db.rules().insert(Rule(name = "${c.name}: keywords", field = MatchField.BODY, type = MatchType.KEYWORDS,
            pattern = kw, categoryId = id, priority = 55).toEntity())
        reclassifyAll()
        return id
    }

    /** Deletes a list. Its messages move to Personal (or the first remaining list); rules pointing at it are removed. */
    suspend fun deleteCategory(id: String): Boolean {
        val all = db.categories().all()
        if (all.size <= 1 || all.none { it.id == id }) return false
        val target = all.firstOrNull { it.id == Cats.PERSONAL && it.id != id } ?: all.first { it.id != id }
        db.messages().reassign(id, target.id)
        db.rules().deleteForCategory(id)
        db.people().detachCategory(id)
        db.categories().delete(id)
        reclassifyAll()
        return true
    }

    suspend fun moveCategory(id: String, delta: Int) {
        val all = db.categories().all()
        val i = all.indexOfFirst { it.id == id }; val j = i + delta
        if (i < 0 || j !in all.indices) return
        val a = all[i]; val b = all[j]
        db.withTransaction { db.categories().upsert(a.copy(position = b.position)); db.categories().upsert(b.copy(position = a.position)) }
    }

    /** Re-adds any missing built-in lists without touching the ones you changed. */
    suspend fun restoreDefaultCategories() { db.categories().insertIfMissing(DefaultCategories.all().map { it.toEntity() }); reclassifyAll() }

    suspend fun restoreDefaultRules() { db.rules().deleteBuiltIns(); db.rules().insertAll(DefaultRules.all().map { it.toEntity() }); reclassifyAll() }

    // ======================================================= rules ==
    suspend fun saveRule(r: Rule) { if (r.id == 0L) db.rules().insert(r.toEntity()) else db.rules().update(r.toEntity()); reclassifyAll() }
    suspend fun deleteRule(r: RuleEntity) { db.rules().delete(r); reclassifyAll() }
    suspend fun setRuleEnabled(r: RuleEntity, on: Boolean) { db.rules().update(r.copy(enabled = on)); reclassifyAll() }

    // ====================================================== people ==
    suspend fun savePerson(p: Person) { if (p.id == 0L) db.people().insert(p.toEntity()) else db.people().update(p.toEntity()); reclassifyAll() }
    /** Files a set of people in one list: sets their list (so future messages follow), then moves what they already sent. */
    suspend fun filePeople(people: List<PersonEntity>, listId: String): Int = withContext(Dispatchers.Default) {
        val ents = people.map { it.copy(categoryId = listId) }
        db.withTransaction { ents.forEach { db.people().update(it) } }
        val cores = ents.flatMap { it.toDomain().numbers }.map { Senders.core(it) }.filter { it.isNotEmpty() }.distinct()
        val ids = cores.flatMap { db.messages().bySender(it) }.filter { !it.outgoing }.map { it.id }
        if (ids.isNotEmpty()) moveMessages(ids, listId, wholeSender = false)
        ents.size
    }
    suspend fun deletePerson(p: PersonEntity) { db.people().delete(p); reclassifyAll() }

    /** Adds contacts as people, skipping numbers you already have. Returns how many people were added. */
    suspend fun importPeople(items: List<DeviceContact>): Int = withContext(Dispatchers.Default) {
        val known = db.people().all().flatMap { it.toDomain().numbers }.map { Senders.core(it) }.toHashSet()
        val fresh = ArrayList<PersonEntity>()
        for ((name, group) in items.groupBy { it.name.ifBlank { it.number } }) {
            val nums = group.map { it.number }.filter { Senders.core(it) !in known }.distinctBy { Senders.core(it) }
            if (nums.isEmpty()) continue
            fresh += Person(name = name, numbers = nums).toEntity(); known += nums.map { Senders.core(it) }
        }
        if (fresh.isNotEmpty()) { db.withTransaction { fresh.forEach { db.people().insert(it) } }; reclassifyAll() }
        fresh.size
    }

    suspend fun addPersonFromMessage(m: MessageEntity) = savePerson(Person(name = contacts.nameFor(m.sender) ?: m.sender, numbers = listOf(m.sender)))

    // ================================================== AI manager ==
    suspend fun propose(p: ProposalEntity) = db.proposals().insert(p)

    /** Rejecting clears the proposal and, per your setting, sends its message to the Junk list. */
    suspend fun reject(p: ProposalEntity) {
        db.proposals().setStatus(p.id, "REJECTED")
        val s = settings.flow.first()
        val kind = ProposalKind.valueOf(p.kind)
        val mid = p.messageId
        if (s.rejectToJunk && mid != null && (kind == ProposalKind.SET_CATEGORY || kind == ProposalKind.NEW_CATEGORY)) {
            junkCategoryId()?.let { moveMessages(listOf(mid), it, wholeSender = s.moveWholeSender) }
        }
    }

    /** Applies a proposal, optionally to a different list than the AI chose. Only these four typed actions exist. */
    suspend fun approve(p: ProposalEntity, overrideCategory: String? = null) {
        val s = settings.flow.first()
        when (ProposalKind.valueOf(p.kind)) {
            ProposalKind.SET_CATEGORY -> {
                val cat = overrideCategory ?: p.categoryId
                val mid = p.messageId
                if (mid != null && cat != null) moveMessages(listOf(mid), cat, wholeSender = s.moveWholeSender)
            }
            ProposalKind.NEW_CATEGORY -> {
                val dest = overrideCategory ?: p.newName?.let { saveCategory(Category("", it, "folder", 3)) }
                val mid = p.messageId
                if (mid != null && dest != null) moveMessages(listOf(mid), dest, wholeSender = s.moveWholeSender)
            }
            ProposalKind.NEW_RULE -> {
                val core = p.senderCore; val cat = overrideCategory ?: p.categoryId
                if (core != null && cat != null) saveRule(Rule(name = "Sender $core", field = MatchField.SENDER, type = MatchType.CONTAINS, pattern = core, categoryId = cat, priority = 120))
            }
            ProposalKind.ALLOW_SENDER -> p.senderCore?.let { db.approved().insert(ApprovedSender(it, System.currentTimeMillis())); reclassifyCores(listOf(it)) }
        }
        db.proposals().setStatus(p.id, "APPLIED")
    }

    /** Local, deterministic "manager" step: propose rules for senders you keep sorting the same way. */
    suspend fun mineRules(): Int {
        val history = db.messages().senderHistory().map { it.senderCore to it.categoryId }
        val existing = db.rules().all().filter { it.field == MatchField.SENDER.name }.map { it.pattern }
        val valid = db.categories().all().map { it.id }.toSet()
        var n = 0
        for (m in RuleMiner.mine(history, existing)) {
            if (m.categoryId !in valid || db.proposals().pendingRuleFor(ProposalKind.NEW_RULE.name, m.senderCore) > 0) continue
            db.proposals().insert(ProposalEntity(kind = ProposalKind.NEW_RULE.name, messageId = null, categoryId = m.categoryId, newName = null,
                senderCore = m.senderCore, confidence = 0.9f, reason = "${m.count} messages, always the same list", provider = "local", status = "PENDING", createdAt = System.currentTimeMillis()))
            n++
        }
        return n
    }

    suspend fun clearLearning() { db.corrections().clear(); rules.clearLearning(); forgetLessons() }

    companion object { private const val DEFAULTS_VERSION = 4; const val DELETED_RULE = "From deleted messages" }

}
