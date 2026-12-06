package app.smsorganizer.domain

/**
 * Picks the few words of a deleted message that say what kind of message it was ("تخفیف", "jackpot"), so similar ones can be
 * sorted by themselves next time. Skips numbers, links, very short words and everyday words (English and Persian).
 */
object ContentWords {
    private val stop: Set<String> = (
        "the and for you your are was with this that from have has not but can will our out all any new now get just more one two " +
        "dear hello thanks thank please call click here visit reply stop send sent message text sms dial " +
        "که را این آن از با به در برای شما شده است بود می های ها یا تا هم ولی اگر باشد کرد کنید کنم خود یک دو سه " +
        "سلام ممنون لطفا لطفاً پیام پیامک تماس بگیرید ارسال کنید"
        ).split(' ').map { Norm.text(it) }.toSet()

    fun fromBody(body: String, max: Int = 4): List<String> {
        val cleaned = Norm.text(body).replace(Regex("""https?://\S+|www\.\S+|\S+\.(com|ir|net|org)\S*"""), " ")
        val words = cleaned.split(Regex("""[^\p{L}]+""")).filter { it.length >= 4 && it !in stop }
        if (words.isEmpty()) return emptyList()
        // Longer words are usually more specific; keep the first occurrence order for ties.
        return words.distinct().withIndex().sortedWith(compareByDescending<IndexedValue<String>> { it.value.length }.thenBy { it.index })
            .take(max).sortedBy { it.index }.map { it.value }
    }

    /** Adds [new] words to a comma separated keyword list without repeats (compared in normalized form). */
    fun merge(existing: String, new: List<String>, cap: Int = 200): String {
        val have = Keywords.split(existing).toMutableList()
        val seen = have.map { Norm.text(it) }.toHashSet()
        for (w in new) if (seen.add(Norm.text(w))) have += w
        return Keywords.join(if (have.size > cap) have.takeLast(cap) else have)
    }
}
