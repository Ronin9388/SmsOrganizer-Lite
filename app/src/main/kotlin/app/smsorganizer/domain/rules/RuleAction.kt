package app.smsorganizer.domain

/** What a rule does with a message. Only BLOCK, JUNK, MOVE_TO_CATEGORY and REVIEW decide where a message goes; the others add to it. */
enum class RuleAction(val decides: Boolean) {
    /** Local quarantine in Junk, silent. Only honoured when it comes from a sender condition you approved. */
    BLOCK(true),
    JUNK(true),
    MOVE_TO_CATEGORY(true),
    /** Protected from automatic junk handling and counted as an approved sender. Never moves the message by itself. */
    TRUST(false),
    /** Tags the message in the classification history. Never moves it. */
    LABEL(false),
    /** The group or rule is only a condition inside combined rules. */
    NO_ACTION(false),
    /** Send to New & Unrecognized for you to decide. */
    REVIEW(true),
}
