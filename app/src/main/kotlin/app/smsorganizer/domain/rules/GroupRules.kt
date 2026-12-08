package app.smsorganizer.domain.rules

import app.smsorganizer.domain.Norm
import app.smsorganizer.domain.SenderKind
import app.smsorganizer.domain.Senders
import java.util.regex.PatternSyntaxException

/** What a group (or combined rule) does to a message. BLOCK only ever comes from a group the user filled by hand. */
enum class GroupAction { NONE, BLOCK, JUNK, MOVE_TO_CATEGORY, TRUST, LABEL }

enum class RuleSource { SENDER_GROUP, CONTENT_GROUP, COMBINED_RULE }

enum class CombineOp { SENDER_AND_CONTENT, SENDER_OR_CONTENT, SENDER_AND_NOT_CONTENT }

object BuiltInGroups {
    const val BLOCKED = "Blocked Senders"
    const val PROMOTIONAL = "Promotional Senders"
    const val TRUSTED = "Trusted Senders"
}

/**
 * Stable identity of a sender inside a group. The kind is part of the key so that a short code, an alphanumeric ID and a phone
 * number can never be merged by accident: "P:" person number, "S:" short code, "A:" alphanumeric sender ID.
 */
object NumberKey {
    fun of(address: String): String {
        val a = address.trim()
        if (a.isEmpty()) return ""
        val core = Senders.core(a)
        if (core.isEmpty()) return ""
        val tag = when (Senders.kind(a)) {
            SenderKind.ALPHANUMERIC -> "A"
            SenderKind.SHORT_CODE -> "S"
            SenderKind.PERSON -> "P"
        }
        return "$tag:$core"
    }

    fun coreOf(key: String): String = key.substringAfter(':')
}

/** One reusable collection of senders with one behavior. Never one rule per number. */
data class NumberGroup(
    val id: Long = 0,
    val name: String,
    val description: String = "",
    val action: GroupAction = GroupAction.NONE,
    val categoryId: String? = null,
    val label: String? = null,
    val enabled: Boolean = true,
    val builtIn: Boolean = false,
    /** Higher wins. Same priority with different results is a conflict, never an arbitrary pick. */
    val priority: Int = 50,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)

data class NumberEntry(val id: Long = 0, val groupId: Long, val display: String, val key: String, val addedAt: Long = 0)

data class ContentGroup(
    val id: Long = 0,
    val name: String,
    val description: String = "",
    val action: GroupAction = GroupAction.NONE,
    val categoryId: String? = null,
    val enabled: Boolean = true,
    val builtIn: Boolean = false,
    val priority: Int = 40,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)

/** Matches message text only. Independent of any phone number, so it works for unknown senders too. */
data class ContentRule(
    val id: Long = 0,
    val groupId: Long,
    val name: String,
    val keywords: List<String> = emptyList(),
    val phrases: List<String> = emptyList(),
    val excluded: List<String> = emptyList(),
    val regex: String = "",
    /** true = every keyword/phrase/regex must match, false = any of them. */
    val matchAll: Boolean = false,
    val caseSensitive: Boolean = false,
    val wholeWord: Boolean = false,
    val enabled: Boolean = true,
    /** Overrides the destination of the content group for this rule only. */
    val categoryId: String? = null,
)

/** References groups by id. It never copies their numbers or keywords, so editing a group updates every rule that uses it. */
data class CombinedRule(
    val id: Long = 0,
    val name: String,
    val senderGroupIds: Set<Long> = emptySet(),
    val contentGroupIds: Set<Long> = emptySet(),
    /** Also matches senders that are in no group at all. A verification code from such a sender does NOT make it trusted. */
    val unknownSender: Boolean = false,
    val op: CombineOp = CombineOp.SENDER_AND_CONTENT,
    val priority: Int = 70,
    val action: GroupAction = GroupAction.MOVE_TO_CATEGORY,
    val categoryId: String? = null,
    val enabled: Boolean = true,
)

data class GroupOutcome(
    val action: GroupAction? = null,
    val categoryId: String? = null,
    val priority: Int = Int.MIN_VALUE,
    val source: RuleSource? = null,
    val trusted: Boolean = false,
    val label: String? = null,
    /** The sender is in at least one enabled group. */
    val senderGrouped: Boolean = false,
    /** At least one enabled content rule matched the text. */
    val contentMatched: Boolean = false,
    val conflict: Boolean = false,
    val explanation: String? = null,
)

internal data class RuleCandidate(
    val source: RuleSource,
    val action: GroupAction,
    val categoryId: String?,
    val priority: Int,
    val label: String?,
    val ref: String,
)

/**
 * The one place that decides between competing group results.
 *  - A block and a trust on the same message is a conflict (a deliberate block never silently disappears).
 *  - A block beats every non-block result.
 *  - Trusted protects from Junk (not from being moved to a category you chose).
 *  - Otherwise the highest priority wins; two different results at the top priority are a conflict.
 */
internal object GroupResolution {
    class Result(val winner: RuleCandidate?, val trusted: Boolean, val label: String?, val conflict: String?)

    fun resolve(all: List<RuleCandidate>): Result {
        val trusts = all.filter { it.action == GroupAction.TRUST }
        val blocks = all.filter { it.action == GroupAction.BLOCK }
        val label = all.firstOrNull { it.action == GroupAction.LABEL }?.label
        if (blocks.isNotEmpty() && trusts.isNotEmpty()) {
            return Result(null, false, label, "blocked by ${blocks.first().ref} but trusted by ${trusts.first().ref}")
        }
        val trusted = trusts.isNotEmpty()
        val pool = if (blocks.isNotEmpty()) blocks else {
            val moving = all.filter { it.action == GroupAction.MOVE_TO_CATEGORY || it.action == GroupAction.JUNK }
            if (trusted) moving.filter { it.action != GroupAction.JUNK } else moving
        }
        if (pool.isEmpty()) return Result(null, trusted, label, null)
        val top = pool.maxOf { it.priority }
        val tops = pool.filter { it.priority == top }
        if (tops.map { it.action to it.categoryId }.distinct().size > 1) {
            return Result(null, trusted, label, "different results at the same priority: " + tops.joinToString(" / ") { it.ref })
        }
        return Result(tops.first(), trusted, label, null)
    }
}

data class SenderConflict(val key: String, val groupIds: List<Long>, val reason: String)

object GroupConflicts {
    /** Senders that sit in several groups whose behaviors contradict each other. Shown to the user to resolve. */
    fun find(groups: List<NumberGroup>, entryKeys: Map<Long, Set<String>>): List<SenderConflict> {
        val enabled = groups.filter { it.enabled }.associateBy { it.id }
        val byKey = HashMap<String, MutableList<NumberGroup>>()
        for ((gid, keys) in entryKeys) {
            val g = enabled[gid] ?: continue
            for (k in keys) byKey.getOrPut(k) { mutableListOf() }.add(g)
        }
        val out = ArrayList<SenderConflict>()
        for ((key, gs) in byKey) {
            if (gs.size < 2) continue
            val cands = gs.filter { it.action != GroupAction.NONE }
                .map { RuleCandidate(RuleSource.SENDER_GROUP, it.action, it.categoryId, it.priority, it.label, "\"${it.name}\"") }
            val reason = GroupResolution.resolve(cands).conflict ?: continue
            out += SenderConflict(key, gs.map { it.id }, reason)
        }
        return out
    }
}

/** Compiled matcher for one [ContentRule]. */
class ContentMatcher(private val r: ContentRule) {
    private fun prep(s: String) = if (r.caseSensitive) s.trim() else Norm.text(s.trim())
    private val terms = (r.keywords + r.phrases).filter { it.isNotBlank() }.map { prep(it) }
    private val excluded = r.excluded.filter { it.isNotBlank() }.map { prep(it) }
    private val re: Regex? = if (r.regex.isBlank()) null else try {
        Regex(r.regex, if (r.caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE))
    } catch (_: PatternSyntaxException) { null }
    private val brokenRegex = r.regex.isNotBlank() && re == null

    /** [bodyNorm] is Norm.text(body), computed once per message by the engine. */
    fun matches(bodyRaw: String, bodyNorm: String): Boolean {
        if (brokenRegex) return false
        if (terms.isEmpty() && re == null) return false
        val text = if (r.caseSensitive) bodyRaw else bodyNorm
        if (excluded.any { has(text, it) }) return false
        val checks = ArrayList<Boolean>(terms.size + 1)
        for (t in terms) checks += has(text, t)
        if (re != null) checks += regexFind(re, bodyRaw)
        return if (r.matchAll) checks.all { it } else checks.any { it }
    }

    private fun has(text: String, term: String): Boolean {
        if (!r.wholeWord) return text.contains(term)
        var from = 0
        while (true) {
            val i = text.indexOf(term, from)
            if (i < 0) return false
            val before = if (i == 0) ' ' else text[i - 1]
            val end = i + term.length
            val after = if (end >= text.length) ' ' else text[end]
            if (!before.isLetterOrDigit() && !after.isLetterOrDigit()) return true
            from = i + 1
        }
    }

    private fun regexFind(rx: Regex, raw: String): Boolean =
        try { rx.containsMatchIn(Budgeted(raw, REGEX_BUDGET)) } catch (_: IllegalStateException) { false }

    private companion object { const val REGEX_BUDGET = 200_000 }

    /** Aborts runaway (catastrophic-backtracking) user regexes instead of freezing the SMS receiver. */
    private class Budgeted(private val s: CharSequence, private var budget: Int) : CharSequence {
        override val length get() = s.length
        override fun get(index: Int): Char {
            if (--budget < 0) throw IllegalStateException("regex budget exceeded")
            return s[index]
        }
        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = s.subSequence(startIndex, endIndex)
        override fun toString() = s.toString()
    }
}

/**
 * Evaluates number groups, content groups and combined rules for one message. Pure Kotlin (no Android), fully unit-testable.
 * It only reads what the user approved; it never creates or changes rules.
 */
class GroupRuleEngine(
    numberGroups: List<NumberGroup>,
    /** groupId -> normalized [NumberKey]s of that group. */
    entryKeys: Map<Long, Set<String>>,
    contentGroups: List<ContentGroup>,
    contentRules: List<ContentRule>,
    combined: List<CombinedRule>,
) {
    private val senderGroups = numberGroups.filter { it.enabled }.associateBy { it.id }
    private val keyIndex: Map<String, List<NumberGroup>> = HashMap<String, MutableList<NumberGroup>>().also { m ->
        for ((gid, keys) in entryKeys) {
            val g = senderGroups[gid] ?: continue
            for (k in keys) m.getOrPut(k) { mutableListOf() }.add(g)
        }
    }
    private val cGroups = contentGroups.filter { it.enabled }.associateBy { it.id }
    private val matchers: Map<Long, List<Pair<ContentRule, ContentMatcher>>> =
        contentRules.filter { it.enabled && cGroups.containsKey(it.groupId) }
            .groupBy { it.groupId }
            .mapValues { (_, rs) -> rs.map { it to ContentMatcher(it) } }
    private val activeCombined = combined.filter { it.enabled }

    fun evaluate(sender: String, body: String): GroupOutcome {
        if (keyIndex.isEmpty() && matchers.isEmpty() && activeCombined.isEmpty()) return GroupOutcome()
        val key = NumberKey.of(sender)
        val sGroups: List<NumberGroup> = if (key.isEmpty()) emptyList() else keyIndex[key].orEmpty()
        val sIds = sGroups.map { it.id }.toSet()
        val bodyNorm = Norm.text(body)

        // content group id -> category override of the first rule that matched
        val matchedContent = LinkedHashMap<Long, String?>()
        for ((gid, list) in matchers) {
            for ((rule, m) in list) {
                if (m.matches(body, bodyNorm)) { matchedContent[gid] = rule.categoryId; break }
            }
        }

        val cands = ArrayList<RuleCandidate>()
        for (g in sGroups) {
            if (g.action == GroupAction.NONE) continue
            cands += RuleCandidate(RuleSource.SENDER_GROUP, g.action, g.categoryId, g.priority, g.label, "sender group \"${g.name}\"")
        }
        for ((gid, override) in matchedContent) {
            val g = cGroups.getValue(gid)
            if (g.action == GroupAction.NONE) continue
            cands += RuleCandidate(RuleSource.CONTENT_GROUP, g.action, override ?: g.categoryId, g.priority, null, "content group \"${g.name}\"")
        }
        for (r in activeCombined) {
            val hasS = r.senderGroupIds.isNotEmpty() || r.unknownSender
            val hasC = r.contentGroupIds.isNotEmpty()
            if (!hasS && !hasC) continue
            val sMatch = hasS && (r.senderGroupIds.any { it in sIds } || (r.unknownSender && sGroups.isEmpty()))
            val cMatch = hasC && r.contentGroupIds.any { matchedContent.containsKey(it) }
            val ok = when (r.op) {
                CombineOp.SENDER_AND_CONTENT -> (!hasS || sMatch) && (!hasC || cMatch)
                CombineOp.SENDER_OR_CONTENT -> sMatch || cMatch
                CombineOp.SENDER_AND_NOT_CONTENT -> hasS && sMatch && !cMatch
            }
            if (ok && r.action != GroupAction.NONE) {
                cands += RuleCandidate(RuleSource.COMBINED_RULE, r.action, r.categoryId, r.priority, null, "combined rule \"${r.name}\"")
            }
        }

        val res = GroupResolution.resolve(cands)
        val senderGrouped = sGroups.isNotEmpty()
        val contentMatched = matchedContent.isNotEmpty()
        if (res.conflict != null) {
            return GroupOutcome(
                trusted = false, label = res.label, senderGrouped = senderGrouped, contentMatched = contentMatched,
                conflict = true, explanation = "Conflicting rules (${res.conflict}). Choose which one should apply.",
            )
        }
        val w = res.winner
        val explanation = when {
            w != null && res.trusted -> "Matched ${w.ref}; the sender is trusted"
            w != null -> "Matched ${w.ref}"
            res.trusted -> "The sender is in a trusted group"
            else -> null
        }
        return GroupOutcome(
            action = w?.action, categoryId = w?.categoryId, priority = w?.priority ?: Int.MIN_VALUE, source = w?.source,
            trusted = res.trusted, label = res.label, senderGrouped = senderGrouped, contentMatched = contentMatched,
            conflict = false, explanation = explanation,
        )
    }
}
