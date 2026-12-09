package app.smsorganizer.domain

enum class ObservationKind { NEW_SENDER, NEW_CONTENT, NEW_SENDER_AND_CONTENT }
enum class ReviewStatus { PENDING, RESOLVED, DISMISSED }

/** What you decided about an observation. Kept as the audit record. */
enum class ReviewDecision {
    ADD_TO_GROUP, NEW_GROUP, CONTENT_RULE, ADD_TO_CONTENT_GROUP, COMBINED_RULE, ASSIGN_CATEGORY, JUNK, BLOCK, TRUST, DISMISS,
}

/**
 * One record in New & Unrecognized. A sender gets ONE record however many messages it sends; a new kind of text gets ONE record
 * however many senders use it.
 */
data class Observation(
    val id: Long = 0,
    /** "S|<senderCore>" for senders, "C|<patternKey>" for texts from known senders. */
    val key: String,
    val kind: ObservationKind,
    val sender: String = "",
    val senderCore: String = "",
    val patternKey: String = "",
    val firstSeen: Long,
    val lastSeen: Long,
    val count: Int = 1,
    val examples: List<String> = emptyList(),
    /** Text patterns seen from this sender (for senders whose messages are also unfamiliar). */
    val patterns: List<String> = emptyList(),
    /** Other senders that used the same unfamiliar text (for NEW_CONTENT). */
    val senders: List<String> = emptyList(),
    val aiCategoryId: String? = null,
    val aiConfidence: Float = 0f,
    val userCategoryId: String? = null,
    val decision: ReviewDecision? = null,
    val status: ReviewStatus = ReviewStatus.PENDING,
    val resolvedAt: Long = 0,
)

object DiscoveryEngine {
    const val MAX_EXAMPLES = 3
    const val MAX_PATTERNS = 8
    const val MAX_SENDERS = 8
    const val EXAMPLE_LENGTH = 160

    /** A short fingerprint of what a message is about (its most telling words), the same for similar texts from different senders. */
    fun patternKey(body: String): String {
        val words = ContentWords.fromBody(body, 3)
        return if (words.isEmpty()) "" else words.sorted().joinToString("+")
    }

    fun senderKey(core: String) = "S|$core"
    fun contentKey(pattern: String) = "C|$pattern"

    /** Which kind of observation a message creates, or null when both the sender and the text are already known. */
    fun kindFor(senderKnown: Boolean, contentKnown: Boolean, watchKnownSenderContent: Boolean): ObservationKind? = when {
        !senderKnown && contentKnown -> ObservationKind.NEW_SENDER
        !senderKnown -> ObservationKind.NEW_SENDER_AND_CONTENT
        !contentKnown && watchKnownSenderContent -> ObservationKind.NEW_CONTENT
        else -> null
    }

    private fun example(body: String) = body.trim().replace(Regex("\\s+"), " ").take(EXAMPLE_LENGTH)

    /** Adds one message to an existing observation or starts a new one. [existing] must have the same key. */
    fun observe(
        existing: Observation?, kind: ObservationKind, sender: String, body: String, ts: Long,
        aiCategoryId: String?, aiConfidence: Float, keepExamples: Boolean = true,
    ): Observation {
        val core = Senders.core(sender)
        val pattern = patternKey(body)
        val key = if (kind == ObservationKind.NEW_CONTENT) contentKey(pattern.ifEmpty { "(other)" }) else senderKey(core)
        val ex = if (keepExamples) example(body) else ""
        if (existing == null) {
            return Observation(
                key = key, kind = kind, sender = sender, senderCore = core, patternKey = pattern, firstSeen = ts, lastSeen = ts, count = 1,
                examples = if (ex.isNotEmpty()) listOf(ex) else emptyList(),
                patterns = if (kind != ObservationKind.NEW_CONTENT && pattern.isNotEmpty()) listOf(pattern) else emptyList(),
                senders = if (kind == ObservationKind.NEW_CONTENT) listOf(core) else emptyList(),
                aiCategoryId = aiCategoryId, aiConfidence = aiConfidence,
            )
        }
        val examples = if (ex.isNotEmpty() && ex !in existing.examples && existing.examples.size < MAX_EXAMPLES) existing.examples + ex else existing.examples
        val patterns = if (kind != ObservationKind.NEW_CONTENT && pattern.isNotEmpty() && pattern !in existing.patterns && existing.patterns.size < MAX_PATTERNS)
            existing.patterns + pattern else existing.patterns
        val senders = if (kind == ObservationKind.NEW_CONTENT && core !in existing.senders && existing.senders.size < MAX_SENDERS)
            existing.senders + core else existing.senders
        val betterAi = aiCategoryId != null && aiConfidence >= existing.aiConfidence
        return existing.copy(
            count = existing.count + 1, lastSeen = maxOf(existing.lastSeen, ts), examples = examples, patterns = patterns, senders = senders,
            kind = if (existing.kind == ObservationKind.NEW_SENDER_AND_CONTENT || kind == ObservationKind.NEW_SENDER_AND_CONTENT) ObservationKind.NEW_SENDER_AND_CONTENT else existing.kind,
            aiCategoryId = if (betterAi) aiCategoryId else existing.aiCategoryId,
            aiConfidence = if (betterAi) aiConfidence else existing.aiConfidence,
            // A new message re-opens a dismissed or resolved sender only if it brings something new; plain repeats stay closed.
            status = if (existing.status != ReviewStatus.PENDING && patterns.size > existing.patterns.size) ReviewStatus.PENDING else existing.status,
        )
    }

    /** Key of the record a message would update. */
    fun keyFor(kind: ObservationKind, sender: String, body: String): String =
        if (kind == ObservationKind.NEW_CONTENT) contentKey(patternKey(body).ifEmpty { "(other)" }) else senderKey(Senders.core(sender))

    /** Users may keep examples off (privacy): then only counts and times are stored. */
    fun stripExamples(o: Observation) = o.copy(examples = emptyList())
}
