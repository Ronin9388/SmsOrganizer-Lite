package app.smsorganizer.domain

/**
 * Order of the tabs in the Inbox. "New" stays first; the tail (Archive, Junk, Pending) stays last in that order
 * (Junk always comes after the lists and just before Pending). Only the list tabs in between move.
 * With [autoMove], lists that have unread messages go to the front of that middle part (keeping their order).
 * A tab in [locked] never moves: it keeps the slot it has in the normal order.
 */
object TabOrder {
    fun arrange(lists: List<String>, unread: Map<String, Int>, locked: Set<String>, autoMove: Boolean): List<String> {
        if (!autoMove) return lists
        val moving = lists.filter { it !in locked }
        val ordered = moving.filter { (unread[it] ?: 0) > 0 } + moving.filter { (unread[it] ?: 0) <= 0 }
        val it = ordered.iterator()
        return lists.map { id -> if (id in locked) id else it.next() }
    }
}
