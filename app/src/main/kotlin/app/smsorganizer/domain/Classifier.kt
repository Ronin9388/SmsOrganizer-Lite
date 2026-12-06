package app.smsorganizer.domain

object Extractor {
    private val otpCtx = Regex("(?i)\\b(otp|one[- ]time|verification|passcode|security code|login code|code)\\b")
    private val digits = Regex("\\b\\d{4,8}\\b")
    private val amount = Regex("(?i)(?:rs\\.?|inr|₹|usd|\\$|eur|€)\\s?([\\d,]+(?:\\.\\d{1,2})?)")
    private val due = Regex("(?i)\\bdue\\s+(?:on|by|date:?)?\\s*(\\d{1,2}[\\s/-](?:[A-Za-z]{3,9}|\\d{1,2})(?:[\\s/-]\\d{2,4})?)")

    /** [forceOtp]: the message was filed under OTPs by hand, so take its first 4 to 8 digit number as the code even without "OTP" wording. */
    fun extract(rawBody: String, forceOtp: Boolean = false): Extracted {
        val body = TextNorm.asciiDigits(rawBody)
        val amounts = amount.findAll(body).map { it.groupValues[1].replace(",", "") }.toList()
        val otp = if (forceOtp || otpCtx.containsMatchIn(body))
            digits.findAll(body).map { it.value }.firstOrNull { it !in amounts } else null
        return Extracted(otp, amount.find(body)?.groupValues?.get(1), due.find(body)?.groupValues?.get(1))
    }
}

/** The fast, synchronous "AI core" contract. Implementations must be pure: no I/O, no network. */
interface AiClassifier {
    fun suggest(sender: String, body: String): Suggestion?
}

/**
 * Bundled, dependency-free classifier: weighted keyword signals for the built-in lists, plus per-sender corrections
 * the user made (learned: senderCore -> categoryId). Slower, smarter engines (on-device LLM, remote API) run
 * asynchronously through ai/AiAgent and produce reviewable proposals instead.
 */
class BundledClassifier(
    private val learned: Map<String, String> = emptyMap(),
    /** What the user taught by moving messages (words + sender). Beats the built-in keywords once it is confident. */
    private val model: LearnedModel? = null,
    /** Lists that still exist; the learner never answers with a deleted list. */
    private val allowed: Set<String>? = null,
) : AiClassifier {
    private val keywords: Map<String, List<String>> = mapOf(
        Cats.FINANCE to listOf("debited", "credited", "a/c", "account", "balance", "avl bal", "upi", "txn", "transaction", "withdrawn", "spent", "card ending", "payment received", "imps", "neft", "واریز", "برداشت", "مانده حساب", "موجودی", "انتقال وجه", "کارت"),
        Cats.BILLS to listOf("bill", "due", "invoice", "statement", "recharge", "expires", "expiry", "renew", "reminder", "emi", "premium", "outstanding", "قبض", "صورتحساب", "سررسید"),
        Cats.OTP to listOf("otp", "one time password", "verification code", "passcode", "do not share", "کد تایید", "رمز یکبار", "رمز یک بار", "رمز پویا", "کد فعال"),
        Cats.PROMO to listOf("% off", "sale", "offer", "discount", "cashback", "win ", "free", "coupon", "voucher", "limited time", "hurry", "shop now", "bit.ly", "claim", "exclusive", "t&c", "unsubscribe", "تخفیف", "جشنواره", "فروش ویژه", "قرعه کشی", "لغو 11"),
    )

    override fun suggest(sender: String, body: String): Suggestion? {
        learned[Senders.core(sender)]?.takeIf { allowed == null || it in allowed }?.let { return Suggestion(it, 0.97f, "Matches a correction you made", learned = true) }
        model?.predict(sender, body, allowed)?.let { g ->
            if (g.confidence >= 0.8f) return Suggestion(g.categoryId, g.confidence, "Learned from ${g.examples} of your moves", learned = true)
        }
        val l = TextNorm.normalize(body)
        val scores = keywords.mapValues { (_, words) -> words.count { l.contains(it) } }.toMutableMap()
        if (Extractor.extract(body).amount != null) scores[Cats.FINANCE] = scores.getValue(Cats.FINANCE) + 1
        if (l.contains("http")) scores[Cats.PROMO] = scores.getValue(Cats.PROMO) + 1
        val sorted = scores.entries.sortedByDescending { it.value }
        val best = sorted[0]
        if (best.value == 0) return null
        val second = sorted[1].value
        val conf = (0.5f + 0.12f * best.value - 0.15f * (second.toFloat() / best.value)).coerceIn(0.5f, 0.97f)
        return Suggestion(best.key, conf, "Matched ${best.value} signals")
    }
}
