package app.smsorganizer.domain.discovery

import app.smsorganizer.domain.Norm

enum class DiscoveryKind { NEW_SENDER, NEW_CONTENT, NEW_SENDER_AND_CONTENT }
enum class DiscoveryStatus { PENDING, RESOLVED, DISMISSED }

/**
 * What the pipeline learned about a message.
 *  senderKnown   = person, contact, approved sender, sender memory or a sender group.
 *  senderGrouped = the sender is in a sender group (only then is unfamiliar content worth a review item).
 *  contentKnown  = a content rule, one of your rules or a learned pattern recognized the text.
 */
data class DiscoverySignal(val senderKnown: Boolean, val senderGrouped: Boolean, val contentKnown: Boolean)

object DiscoveryEngine {
    fun kindFor(s: DiscoverySignal): DiscoveryKind? = when {
        !s.senderKnown && !s.contentKnown -> DiscoveryKind.NEW_SENDER_AND_CONTENT
        !s.senderKnown -> DiscoveryKind.NEW_SENDER
        s.senderGrouped && !s.contentKnown -> DiscoveryKind.NEW_CONTENT
        else -> null
    }

    fun strongerKind(a: DiscoveryKind, b: DiscoveryKind): DiscoveryKind =
        if (a == DiscoveryKind.NEW_SENDER_AND_CONTENT || b == DiscoveryKind.NEW_SENDER_AND_CONTENT) DiscoveryKind.NEW_SENDER_AND_CONTENT else b

    private val url = Regex("(?i)https?://\\S+|www\\.\\S+")
    private val nonLetters = Regex("[^\\p{L}]+")

    /** A fingerprint of the wording: numbers and links are ignored, so "your code is 123" and "your code is 987" are one pattern. */
    fun patternKey(body: String): String {
        val words = Norm.text(body).replace(url, " ").replace(nonLetters, " ").split(' ').filter { it.length >= 2 }.take(5)
        return if (words.isEmpty()) "~" else words.joinToString(" ").take(64)
    }

    /** One short example kept for the review screen. Cleared when the item is resolved. */
    fun example(body: String): String = body.trim().take(160)

    fun mergePatterns(existing: String, add: String, cap: Int = 10): String {
        if (add.isBlank()) return existing
        val list = existing.split('\n').filter { it.isNotBlank() }
        if (add in list) return existing
        return (list + add).takeLast(cap).joinToString("\n")
    }
}
