package app.smsorganizer.domain

import org.junit.Assert.*
import org.junit.Test

class RulesRedesignTest {
    private val valid = setOf("finance", "otp", "promo", "people", "personal", "bills")
    private val policy = ConfidencePolicy()

    private fun blocked(vararg e: NumberEntry) = NumberGroup(1, "Blocked", kind = GroupKind.BLOCKED, action = RuleAction.BLOCK, categoryId = "promo", priority = 90) to e.toList()
    private fun entry(g: Long, v: String, m: EntryMatch = EntryMatch.EXACT) = NumberEntry(groupId = g, value = v, match = m)

    private fun rules(
        groups: List<NumberGroup> = emptyList(), entries: List<NumberEntry> = emptyList(),
        cg: List<ContentGroup> = emptyList(), cr: List<ContentRule> = emptyList(), comb: List<CombinedRule> = emptyList(),
    ) = RuleSet(groups, entries, cg, cr, comb)

    private fun ctx(
        rs: RuleSet, sender: String, body: String, mode: ClassificationMode = ClassificationMode.BALANCED, known: Boolean = true,
        forced: String? = null, ai: Suggestion? = null, learned: Suggestion? = null, memory: String? = null,
    ) = ClassificationContext(
        sender, body, forced, valid, "personal", "promo", mode, policy, rs.evaluate(sender, body, known),
        memoryCategoryId = memory, learned = learned?.let { l -> { l } }, ai = ai?.let { a -> { a } },
    )

    // A sender you sorted by hand stays in that list even when a general text rule matches a later message.
    @Test fun sortedSenderBeatsTextRule() {
        val cr = ContentRule(1, null, "Sale words", keywords = listOf("sale"), action = RuleAction.JUNK, categoryId = "promo", priority = 60)
        val rs = rules(cr = listOf(cr))
        val r = ClassificationController.classify(ctx(rs, "+989121110000", "Big sale today", memory = "personal"))
        assertEquals("personal", r.categoryId); assertEquals(ClassificationSource.MEMORY, r.source)
        val other = ClassificationController.classify(ctx(rs, "+989125550000", "Big sale today"))
        assertEquals("promo", other.categoryId)
    }

    // 1 & 2: 500 numbers are ONE group, and matching stays fast.
    @Test fun fiveHundredNumbersOneGroup() {
        val g = NumberGroup(1, "Spam", action = RuleAction.JUNK, categoryId = "promo")
        val es = (1..500).map { entry(1, "98912" + (1000000 + it)) }
        val rs = rules(listOf(g), es)
        assertTrue(rs.isListed("+98912" + 1000250))
        assertFalse(rs.isListed("+98913" + 1000250))
        val t = System.nanoTime(); repeat(1000) { rs.isListed("+989121000499") }
        assertTrue((System.nanoTime() - t) / 1_000_000 < 2000)
    }

    @Test fun bulkParse() {
        val p = NumberEntries.parseBulk("0912111*\n*0000*\n*99\n09120000001\n/^AD-.*/")
        assertEquals(EntryMatch.STARTS_WITH, p[0].second); assertEquals(EntryMatch.CONTAINS, p[1].second)
        assertEquals(EntryMatch.ENDS_WITH, p[2].second); assertEquals(EntryMatch.EXACT, p[3].second); assertEquals(EntryMatch.REGEX, p[4].second)
    }

    // 3: bank OTP vs transaction from the same sender via content rules.
    @Test fun sameSenderDifferentContent() {
        val cr = listOf(
            ContentRule(1, null, "otp", keywords = listOf("otp", "کد"), action = RuleAction.MOVE_TO_CATEGORY, categoryId = "otp", priority = 60),
            ContentRule(2, null, "txn", keywords = listOf("debited", "برداشت"), action = RuleAction.MOVE_TO_CATEGORY, categoryId = "finance", priority = 60),
        )
        val rs = rules(cr = cr)
        assertEquals("otp", ClassificationController.classify(ctx(rs, "HDFCBK", "Your OTP is 123456")).categoryId)
        assertEquals("finance", ClassificationController.classify(ctx(rs, "HDFCBK", "Rs 100 debited from a/c")).categoryId)
    }

    // 4: blocked sender is quarantined (Junk), recoverable (still junk category, not deleted)
    @Test fun blockedGoesToJunkRecoverable() {
        val (g, es) = blocked(entry(1, "AD-SPAM"))
        val r = ClassificationController.classify(ctx(rules(listOf(g), es), "AD-SPAM", "win a prize"))
        assertEquals(RuleAction.BLOCK, r.action); assertEquals("promo", r.categoryId)
    }

    // 5: trusted sender is never junked by content.
    @Test fun trustedBeatsContentJunk() {
        val g = NumberGroup(2, "Trusted", kind = GroupKind.TRUSTED, action = RuleAction.TRUST, priority = 95)
        val cr = ContentRule(1, null, "ad", keywords = listOf("sale"), action = RuleAction.JUNK, categoryId = "promo", priority = 50)
        val r = ClassificationController.classify(ctx(rules(listOf(g), listOf(entry(2, "MYBANK")), cr = listOf(cr)), "MYBANK", "big sale"))
        assertNotEquals("promo", r.categoryId); assertTrue(r.allowSender || r.action == RuleAction.TRUST)
    }

    // 6: block vs trust contradiction goes to review, not silently decided.
    @Test fun blockTrustConflictReview() {
        val b = NumberGroup(1, "B", action = RuleAction.BLOCK, categoryId = "promo", priority = 80)
        val t = NumberGroup(2, "T", action = RuleAction.TRUST, priority = 80)
        val rs = rules(listOf(b, t), listOf(entry(1, "XYZ"), entry(2, "XYZ")))
        val r = ClassificationController.classify(ctx(rs, "XYZ", "hello"))
        assertTrue(r.conflict); assertTrue(r.requiresReview)
    }

    @Test fun duplicateNumberConflictDetected() {
        val a = NumberGroup(1, "A", action = RuleAction.BLOCK); val b = NumberGroup(2, "B", action = RuleAction.TRUST)
        val c = RuleConflicts.numberConflicts(listOf(a, b), listOf(entry(1, "AAA"), entry(2, "AAA")))
        assertEquals(1, c.size); assertEquals(ConflictSeverity.HARD, c[0].severity)
    }

    // 7: manual mode never applies learning or AI by itself; AI may only suggest.
    @Test fun manualModeNeverAutoApplies() {
        val c = ClassificationContext("NEWCO", "hi", null, valid, "personal", "promo", ClassificationMode.MANUAL, policy,
            rules().evaluate("NEWCO", "hi", false), ai = { Suggestion("promo", 0.99f, "x") },
            learned = { Suggestion("promo", 0.99f, "x") })
        val r = ClassificationController.classify(c)
        assertTrue(r.requiresReview); assertEquals("personal", r.categoryId); assertEquals(RuleAction.REVIEW, r.action)
        assertEquals("promo", r.suggestion?.categoryId)
    }

    // 8: AI mode applies high confidence, reviews mid, never blocks.
    @Test fun aiModeConfidence() {
        val rs = rules()
        val hi = ClassificationController.classify(ctx(rs, "NEWCO", "hi", ClassificationMode.AI, false, ai = Suggestion("finance", 0.95f, "bank")))
        assertEquals("finance", hi.categoryId); assertFalse(hi.requiresReview); assertEquals(ClassificationSource.AI, hi.source)
        val mid = ClassificationController.classify(ctx(rs, "NEWCO", "hi", ClassificationMode.AI, false, ai = Suggestion("finance", 0.8f, "bank")))
        assertTrue(mid.requiresReview)
        val lo = ClassificationController.classify(ctx(rs, "NEWCO", "hi", ClassificationMode.AI, false, ai = Suggestion("finance", 0.3f, "bank")))
        assertTrue(lo.requiresReview)
    }

    @Test fun aiCannotBlock() {
        val r = ClassificationController.classify(ctx(rules(), "NEWCO", "hi", ClassificationMode.AI, false, ai = Suggestion("promo", 0.99f, "spam")))
        assertNotEquals(RuleAction.BLOCK, r.action)
    }

    // 9: a manual choice always wins over rules and AI.
    @Test fun manualChoiceWins() {
        val (g, es) = blocked(entry(1, "AD-SPAM"))
        val r = ClassificationController.classify(ctx(rules(listOf(g), es), "AD-SPAM", "x", forced = "finance", ai = Suggestion("promo", 1f, "")))
        assertEquals("finance", r.categoryId); assertEquals(ClassificationSource.USER_DECISION, r.source)
    }

    // 10: disabled rules do nothing.
    @Test fun disabledGroupIgnored() {
        val g = NumberGroup(1, "Off", action = RuleAction.JUNK, categoryId = "promo", enabled = false)
        assertFalse(rules(listOf(g), listOf(entry(1, "AAA"))).isListed("AAA"))
    }

    // 11: combined rule.
    @Test fun combinedRule() {
        val g = NumberGroup(1, "Banks", action = RuleAction.NO_ACTION)
        val cg = ContentGroup(1, "Payment words")
        val cr = ContentRule(1, 1, "pay", keywords = listOf("debited"), action = RuleAction.NO_ACTION)
        val comb = CombinedRule(1, "bank txn", senderGroupIds = listOf(1), contentGroupIds = listOf(1), op = CombineOp.AND,
            action = RuleAction.MOVE_TO_CATEGORY, categoryId = "finance", priority = 70)
        val rs = rules(listOf(g), listOf(entry(1, "HDFCBK")), listOf(cg), listOf(cr), listOf(comb))
        assertEquals("finance", ClassificationController.classify(ctx(rs, "HDFCBK", "Rs 5 debited")).categoryId)
        assertNotEquals("finance", ClassificationController.classify(ctx(rs, "HDFCBK", "Happy new year")).categoryId)
    }

    // 12: discovery — one record per sender, dedupe for repeated texts.
    @Test fun unknownSenderAppearsOnce() {
        var o: Observation? = null
        repeat(5) { i -> o = DiscoveryEngine.observe(o, ObservationKind.NEW_SENDER, "+989120001111", "Your parcel $i is on its way", 100L + i, null, 0f) }
        assertEquals(5, o!!.count); assertEquals(DiscoveryEngine.senderKey(Senders.core("+989120001111")), o!!.key)
        assertTrue(o!!.examples.size <= DiscoveryEngine.MAX_EXAMPLES)
    }

    @Test fun discoveryKinds() {
        assertEquals(ObservationKind.NEW_SENDER, DiscoveryEngine.kindFor(false, true, true))
        assertEquals(ObservationKind.NEW_SENDER_AND_CONTENT, DiscoveryEngine.kindFor(false, false, true))
        assertEquals(ObservationKind.NEW_CONTENT, DiscoveryEngine.kindFor(true, false, true))
        assertNull(DiscoveryEngine.kindFor(true, true, true)); assertNull(DiscoveryEngine.kindFor(true, false, false))
    }

    // 13: learning only suggests after consistent repetition, never for mixed senders; rejected stays hidden.
    @Test fun suggestionsNeedRepetitionAndConsistency() {
        fun fb(core: String, to: String, n: Int) = (1..n).map { Feedback(ts = it.toLong(), kind = FeedbackKind.CORRECTED, senderCore = core, patternKey = "", fromCategoryId = "personal", toCategoryId = to) }
        val few = RuleSuggestionEngine.suggest(fb("111", "bills", 2), emptyList(), "promo", emptySet(), emptySet())
        assertTrue(few.isEmpty())
        val ok = RuleSuggestionEngine.suggest(fb("111", "bills", 4), emptyList(), "promo", emptySet(), emptySet())
        assertEquals(1, ok.size); assertEquals(SuggestionKind.SENDER_TO_CATEGORY, ok[0].kind)
        val mixed = fb("222", "bills", 3) + fb("222", "finance", 3)
        assertTrue(RuleSuggestionEngine.suggest(mixed, emptyList(), "promo", emptySet(), emptySet()).isEmpty())
        assertTrue(RuleSuggestionEngine.suggest(fb("111", "bills", 4), emptyList(), "promo", emptySet(), setOf(ok[0].ref)).isEmpty())
    }

    @Test fun calibration() {
        val s = (1..40).map { 0.95f to (it % 20 != 0) } + (1..10).map { 0.75f to (it % 2 == 0) }
        val r = ConfidenceCalibrator.calibrate(s)
        assertEquals(50, r.samples); assertTrue(r.buckets.first { it.from == 0.9f }.accuracy > 0.9f)
    }

    // 14: migration keeps behaviour.
    @Test fun legacyMigrationParity() {
        val old = listOf(
            Rule(1, "Bank A", MatchField.SENDER, MatchType.STARTS_WITH, "HDFC", categoryId = "finance", priority = 60),
            Rule(2, "Bank B", MatchField.SENDER, MatchType.EQUALS, "SBIINB", categoryId = "finance", priority = 60),
            Rule(3, "Ads", MatchField.BODY, MatchType.KEYWORDS, "sale,discount", categoryId = "promo", priority = 40),
        )
        val plan = LegacyMigration.plan(old, { it }, 1L)
        assertEquals(1, plan.groups.size); assertEquals(2, plan.groups[0].entries.size); assertEquals(1, plan.contentRules.size)
        assertEquals(setOf(1L, 2L, 3L), plan.migratedIds)
        val gs = plan.groups.map { it.group }; val es = plan.groups.flatMap { it.entries.map { e -> e.copy(groupId = it.group.id) } }
        val rs = rules(gs, es, cr = plan.contentRules.mapIndexed { i, c -> c.copy(id = i + 1L) })
        assertEquals("finance", ClassificationController.classify(ctx(rs, "HDFCBK", "hello")).categoryId)
        assertEquals("finance", ClassificationController.classify(ctx(rs, "SBIINB", "hello")).categoryId)
        assertEquals("promo", ClassificationController.classify(ctx(rs, "SHOP", "Big SALE today")).categoryId)
    }

    // simulation
    @Test fun simulation() {
        val msgs = (1..10).map { SimMessage(it.toLong(), "S$it", if (it % 2 == 0) "big sale" else "hello") }
        val r = RuleSimulator.contentRule(ContentRule(1, null, "ad", keywords = listOf("sale"), action = RuleAction.JUNK), msgs)
        assertEquals(5, r.matched); assertEquals(10, r.total)
    }

    @Test fun regexIsBudgeted() {
        val re = SafeRegex.compile("(a+)+$", true)!!
        assertFalse(SafeRegex.find(re, "a".repeat(5000) + "!"))
    }

    // Pipeline integration: legacy built-ins keep working, groups win by priority, unknown sender waits in review.
    @Test fun pipelineIntegration() {
        val defaults = DefaultRules.all().mapIndexed { i, r -> r.copy(id = i + 1L) }
        val cats = DefaultCategories.all()
        val g = NumberGroup(1, "Mine", action = RuleAction.MOVE_TO_CATEGORY, categoryId = Cats.BILLS, priority = 200)
        val rs = RuleSet(listOf(g), listOf(NumberEntry(groupId = 1, value = "MYUTIL", match = EntryMatch.EXACT)), emptyList(), emptyList(), emptyList())
        fun p(mode: ClassificationMode) = Pipeline(RuleEngine(defaults), cats, PeopleIndex(emptyList()), BundledClassifier(), PipelineConfig(),
            { false }, { false }, redesign = Pipeline.RedesignConfig(rs, mode, ConfidencePolicy()))
        assertEquals(Cats.BILLS, p(ClassificationMode.BALANCED).decide("MYUTIL", "hello").categoryId)
        val otp = p(ClassificationMode.BALANCED).decide("AX-SBIOTP", "Your OTP is 482913. Valid for 5 minutes.")
        assertEquals(Cats.OTP, otp.categoryId); assertEquals("482913", otp.extracted.otp)
        val unknown = p(ClassificationMode.MANUAL).decide("NEWCO", "hello there")
        assertTrue(unknown.requiresReview); assertEquals(Source.DEFAULT, unknown.source)
    }

    @Test fun dialableNumbers() {
        assertEquals("+989121234567", Senders.dialable("+98 912-123 4567"))
        assertEquals("09121234567", Senders.dialable("\u06F0\u06F9\u06F1\u06F2\u06F1\u06F2\u06F3\u06F4\u06F5\u06F6\u06F7"))
        assertEquals("09121234567", Senders.dialable("\u200E(0912) 123\u201045\u200F67"))
        assertNull(Senders.dialable("AX-HDFCBK")); assertNull(Senders.dialable("12"))
        assertEquals("*100#", Senders.dialable("*100#"))
    }
}
