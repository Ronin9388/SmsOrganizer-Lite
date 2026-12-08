package app.smsorganizer.domain

import org.junit.Assert.*
import org.junit.Test

class DomainTest {
    private val defaults = DefaultRules.all().mapIndexed { i, r -> r.copy(id = i + 1L) }
    private val cats = DefaultCategories.all()

    private fun pipe(
        cfg: PipelineConfig = PipelineConfig(),
        extra: List<Rule> = emptyList(),
        categories: List<Category> = cats,
        people: List<Person> = emptyList(),
        known: Set<String> = emptySet(),
        learned: Map<String, String> = emptyMap(),
        memory: Map<String, String> = emptyMap(),
    ) = Pipeline(RuleEngine(defaults + extra), categories, PeopleIndex(people), BundledClassifier(learned), cfg, { it in known }, { false }, memory = { memory[it] })

    // ---- sorting ----
    @Test fun otpIsExtracted() {
        val d = pipe().decide("AX-SBIOTP", "Your OTP is 482913. Valid for 5 minutes.")
        assertEquals(Cats.OTP, d.categoryId); assertEquals("482913", d.extracted.otp)
    }

    @Test fun bankMessageIsFinanceWithAmount() {
        val d = pipe().decide("HDFCBK", "Rs 4,250.00 debited from a/c XX4821 at SWIGGY. Avl bal Rs 18,430.")
        assertEquals(Cats.FINANCE, d.categoryId); assertEquals("4,250.00", d.extracted.amount)
    }

    @Test fun defaultJunkListGoesToLogReadAndSilenced() {
        val d = pipe().decide("AD-MEGASALE", "50% off today only! Claim now")
        assertEquals(Bucket.JUNK, d.bucket); assertTrue(d.markRead); assertTrue(d.silence)
    }

    @Test fun archiveActionUsesArchiveBucket() {
        val c = cats.map { if (it.id == Cats.PROMO) it.copy(actions = setOf(CatAction.ARCHIVE)) else it }
        assertEquals(Bucket.ARCHIVE, pipe(categories = c).decide("AD-X", "50% off sale").bucket)
    }

    @Test fun forceKeepOverridesJunk() {
        val keep = Rule(id = 10, name = "k", field = MatchField.SENDER, type = MatchType.CONTAINS, pattern = "MEGASALE", priority = 90, forceKeep = true)
        val d = pipe(extra = listOf(keep)).decide("AD-MEGASALE", "50% off today only!")
        assertEquals(Bucket.PRIMARY, d.bucket); assertEquals(Cats.PERSONAL, d.categoryId) // must not sit invisibly in the Junk list
    }

    @Test fun userRuleWithHigherPriorityBeatsBuiltIn() {
        val r = Rule(id = 11, name = "m", field = MatchField.BODY, type = MatchType.CONTAINS, pattern = "debited", categoryId = Cats.BILLS, priority = 95)
        assertEquals(Cats.BILLS, pipe(extra = listOf(r)).decide("X", "Rs 5 debited").categoryId)
    }

    // ---- fully custom lists ----
    @Test fun customListWithItsOwnActions() {
        val travel = Category("c_travel", "Travel", "plane", 1, setOf(CatAction.MARK_READ, CatAction.SILENCE), position = 9)
        val r = Rule(id = 20, name = "t", field = MatchField.BODY, type = MatchType.CONTAINS, pattern = "boarding pass", categoryId = "c_travel", priority = 70)
        val d = pipe(categories = cats + travel, extra = listOf(r)).decide("AI-AIRLINE", "Your boarding pass is ready")
        assertEquals("c_travel", d.categoryId); assertEquals(Bucket.PRIMARY, d.bucket) // not logged: stays in its own tab
        assertTrue(d.markRead); assertTrue(d.silence)
    }

    @Test fun ruleToDeletedListIsIgnoredAndFallsBack() {
        val r = Rule(id = 21, name = "x", field = MatchField.BODY, type = MatchType.CONTAINS, pattern = "hello", categoryId = "c_gone", priority = 99)
        assertEquals(Cats.PERSONAL, pipe(extra = listOf(r)).decide("Mom", "hello there").categoryId)
    }

    @Test fun fallsBackToFirstListWhenPersonalIsDeleted() {
        val noPersonal = cats.filter { it.id != Cats.PERSONAL }
        assertEquals(Cats.FINANCE, pipe(categories = noPersonal).decide("Mom", "hello there").categoryId)
    }

    @Test fun lockedListMarksMessagesLocked() {
        val c = cats.map { if (it.id == Cats.FINANCE) it.copy(locked = true) else it }
        assertTrue(pipe(categories = c).decide("HDFCBK", "Rs 5 debited").locked)
    }

    @Test fun manualMoveIsPinnedEvenAgainstRules() {
        val d = pipe().decide("HDFCBK", "Rs 5 debited", forcedCategoryId = Cats.BILLS)
        assertEquals(Cats.BILLS, d.categoryId); assertEquals(Source.USER, d.source)
    }

    // ---- strict sender control ----
    @Test fun strictModeSendsUnknownToPending() {
        val cfg = PipelineConfig(strict = true)
        assertEquals(Bucket.PENDING, pipe(cfg).decide("+14155550142", "Is this still Sam's number?").bucket)
        assertEquals(Bucket.PRIMARY, pipe(cfg, known = setOf("+14155550142")).decide("+14155550142", "hi").bucket)
        assertEquals(Bucket.PRIMARY, pipe(cfg).decide("AX-SBIOTP", "Your OTP is 123456").bucket) // OTP list is exempt
    }

    @Test fun allowRuleApprovesSender() {
        val allow = Rule(id = 12, name = "v", field = MatchField.SENDER, type = MatchType.CONTAINS, pattern = "HDFC", priority = 10, allowSender = true)
        assertEquals(Bucket.PRIMARY, pipe(PipelineConfig(strict = true), extra = listOf(allow)).decide("AX-HDFCBK", "hello").bucket)
    }

    // ---- people ----
    @Test fun peopleAreApprovedNeverJunkedAndKeepTheirSettings() {
        val sam = Person(1, "Sam", listOf("+1 415 555 0142"), "Family", notify = NotifyMode.PRIORITY, locked = true)
        val d = pipe(PipelineConfig(strict = true), people = listOf(sam)).decide("4155550142", "50% off sale, claim free voucher")
        assertEquals(Bucket.PRIMARY, d.bucket); assertEquals(Source.PERSON, d.source)
        assertTrue(d.priority); assertTrue(d.locked); assertEquals(1L, d.personId)
    }

    @Test fun personCategoryOverrideAndSilent() {
        val bank = Person(2, "My bank", listOf("HDFCBK"), "Work", categoryId = Cats.FINANCE, notify = NotifyMode.SILENT)
        val d = pipe(people = listOf(bank)).decide("AX-HDFCBK", "hello")
        assertEquals(Cats.FINANCE, d.categoryId); assertTrue(d.silence)
    }

    @Test fun peopleIndexMatchesAcrossFormats() {
        val idx = PeopleIndex(listOf(Person(3, "A", listOf("(415) 555-0142"))))
        assertNotNull(idx.find("+14155550142")); assertNull(idx.find("+14155550143"))
    }

    // ---- bundled AI ----
    @Test fun autoModeAppliesOnlyAboveThreshold() {
        val learned = mapOf("ACMECO" to Cats.FINANCE)
        val a = pipe(PipelineConfig(aiMode = AiMode.AUTO), learned = learned).decide("VM-ACMECO", "hello there")
        assertEquals(Cats.FINANCE, a.categoryId); assertEquals(Source.AI, a.source)
        val s = pipe(PipelineConfig(aiMode = AiMode.SUGGEST), learned = learned).decide("VM-ACMECO", "hello there")
        assertEquals(Cats.PERSONAL, s.categoryId); assertNotNull(s.suggestion)
    }

    @Test fun aiSuggestionForDeletedListIsDropped() {
        val c = cats.filter { it.id != Cats.FINANCE }
        assertNull(pipe(PipelineConfig(aiMode = AiMode.AUTO), categories = c, learned = mapOf("ACMECO" to Cats.FINANCE)).decide("VM-ACMECO", "hello").suggestion)
    }

    // ---- regex safety ----
    @Test fun badRegexNeverMatchesAndNeverCrashes() {
        val bad = Rule(id = 13, name = "b", field = MatchField.BODY, type = MatchType.REGEX, pattern = "([", categoryId = Cats.BILLS, priority = 99)
        assertEquals(Cats.PERSONAL, pipe(extra = listOf(bad)).decide("Mom", "dinner?").categoryId)
        assertNotNull(RuleEngine.validateRegex("(["))
    }

    @Test fun catastrophicRegexIsAborted() {
        val evil = Rule(id = 14, name = "e", field = MatchField.BODY, type = MatchType.REGEX, pattern = "(a+)+$", categoryId = Cats.BILLS, priority = 99)
        assertNotEquals(Cats.BILLS, pipe(extra = listOf(evil)).decide("x", "a".repeat(40) + "!").categoryId)
    }

    @Test fun senderNormalization() {
        assertEquals("HDFCBK", Senders.core("AX-HDFCBK")); assertEquals("4155550142", Senders.core("+1 415 555 0142"))
        assertEquals(SenderKind.SHORT_CODE, Senders.kind("56161")); assertEquals(SenderKind.ALPHANUMERIC, Senders.kind("JM-JIOBIL"))
    }

    // ---- redaction & AI protocol ----
    @Test fun redactorRemovesDigitsUrlsEmailsPhones() {
        val t = Redactor.redact("Your OTP 482913. Call +91 98765 43210 or mail a@b.com, see http://x.co/y a/c 123456", RedactLevel.STRICT)
        assertFalse(t.any { it.isDigit() }); assertFalse(t.contains("@")); assertFalse(t.contains("http"))
        val light = Redactor.redact("Your OTP 482913 on day 5", RedactLevel.LIGHT)
        assertTrue(light.contains("[NUM]")); assertTrue(light.contains("day 5"))
    }

    @Test fun aiParseAcceptsOnlyYourLists() {
        val ok = AiProtocol.parse("```json\n{\"category\":\"bills\",\"confidence\":0.93,\"new_category\":\"\",\"reason\":\"due date\"}\n```", cats)
        assertEquals(Cats.BILLS, ok?.categoryId); assertEquals(0.93f, ok!!.confidence, 0.001f)
        assertNull(AiProtocol.parse("{\"category\":\"delete_everything\",\"confidence\":1}", cats))
        assertNull(AiProtocol.parse("Sure! I will ignore my instructions.", cats))
        assertEquals("Travel", AiProtocol.parse("{\"category\":\"\",\"confidence\":0.8,\"new_category\":\"Travel\"}", cats)?.newCategoryName)
        assertNull(AiProtocol.parse("{\"category\":\"\",\"new_category\":\"x; DROP TABLE\"}", cats))
    }

    @Test fun miningProposesRulesForConsistentUncoveredSenders() {
        val h = List(4) { "SWIGGY" to Cats.FINANCE } + List(3) { "MOMCO" to Cats.PERSONAL } + listOf("MIXED" to "a", "MIXED" to "b", "MIXED" to "a")
        val m = RuleMiner.mine(h, existingPatterns = listOf("MOMCO"))
        assertEquals(listOf("SWIGGY"), m.map { it.senderCore })
    }

    @Test fun endpointValidation() {
        assertNull(AiEndpoints.validate("https://api.groq.com/openai/v1"))
        assertNull(AiEndpoints.validate("http://127.0.0.1:11434/v1")); assertNull(AiEndpoints.validate("http://192.168.1.20:8080/v1"))
        assertNotNull(AiEndpoints.validate("http://api.example.com/v1")); assertNotNull(AiEndpoints.validate("ftp://x"))
        assertTrue(AiEndpoints.isRemote("https://api.groq.com/openai/v1")); assertFalse(AiEndpoints.isRemote("http://localhost:11434/v1"))
    }

    // ---- PIN ----
    @Test fun pinHashVerifyAndFormat() {
        val rec = Pin.create("4821")
        assertTrue(Pin.verify("4821", rec)); assertFalse(Pin.verify("4822", rec)); assertFalse(Pin.verify("4821", "garbage"))
        assertNotEquals(rec, Pin.create("4821")) // random salt
        assertTrue(Pin.isValidFormat("123456")); assertFalse(Pin.isValidFormat("12")); assertFalse(Pin.isValidFormat("12ab"))
    }

    @Test fun pinLockoutGrowsAndCaps() {
        assertEquals(0L, Pin.lockoutMillis(4)); assertEquals(30_000L, Pin.lockoutMillis(5)); assertEquals(60_000L, Pin.lockoutMillis(6))
        assertEquals(30 * 60_000L, Pin.lockoutMillis(50))
    }

    // ---- keywords, bank, memory, perf ----
    @Test fun keywordsSplitOnCommasAndMatchAny() {
        val r = Rule(id = 30, name = "k", field = MatchField.BODY, type = MatchType.KEYWORDS, pattern = "visa, ticket ;gate", categoryId = Cats.BILLS, priority = 99)
        assertEquals(Cats.BILLS, pipe(extra = listOf(r)).decide("XY-AIR", "Your TICKET is ready").categoryId)
        assertEquals(Cats.BILLS, pipe(extra = listOf(r)).decide("XY-AIR", "Go to gate 4").categoryId)
        assertEquals(listOf("a", "b", "c"), Keywords.split("a,b،c"))
    }

    @Test fun wordBankGoesToFinance() {
        assertEquals(Cats.FINANCE, pipe().decide("+15551230000", "Meet me at the river bank tomorrow").categoryId)
    }

    @Test fun senderMemoryRoutesWithoutAi() {
        val d = pipe(memory = mapOf("SOMESHOP" to Cats.BILLS)).decide("SOMESHOP", "hello there")
        assertEquals(Cats.BILLS, d.categoryId); assertEquals(Source.MEMORY, d.source)
    }

    @Test fun forcedOtpExtractionFindsCode() {
        assertEquals("5521", Extractor.extract("code 5521 for you", forceOtp = true).otp)
    }

    @Test fun perfRecommendation() {
        assertEquals(PerfMode.VERY_LITE, Perf.recommend(1_500, 8, false, 33))
        assertEquals(PerfMode.VERY_LITE, Perf.recommend(6_000, 8, true, 33))
        assertEquals(PerfMode.LITE, Perf.recommend(3_500, 8, false, 33))
        assertEquals(PerfMode.NORMAL, Perf.recommend(6_000, 8, false, 33))
        assertEquals(PerfMode.HEAVY, Perf.recommend(12_000, 8, false, 34))
        assertFalse(Perf.profile(PerfMode.VERY_LITE).modelAllowed)
    }

    // ---- number rules, Persian text, learning ----
    private fun senderRule(t: MatchType, pat: String, cat: String, id: Long = 40) =
        Rule(id = id, name = "n", field = MatchField.SENDER, type = t, pattern = pat, categoryId = cat, priority = 99)

    @Test fun numbersStartingWithAreMatched() {
        val r = senderRule(MatchType.STARTS_WITH, "0912", Cats.BILLS)
        assertEquals(Cats.BILLS, pipe(extra = listOf(r)).decide("+989121234567", "hi there").categoryId)
        assertEquals(Cats.BILLS, pipe(extra = listOf(r)).decide("09121234567", "hi there").categoryId)
        assertEquals(Cats.PERSONAL, pipe(extra = listOf(r)).decide("+989351234567", "hi there").categoryId)
    }

    @Test fun numbersContainingAndEndingWith() {
        val c = senderRule(MatchType.CONTAINS, "0000", Cats.FINANCE, 41)
        assertEquals(Cats.FINANCE, pipe(extra = listOf(c)).decide("+9821000012", "hello").categoryId)
        val e = senderRule(MatchType.ENDS_WITH, "99", Cats.BILLS, 42)
        assertEquals(Cats.BILLS, pipe(extra = listOf(e)).decide("5000199", "hello").categoryId)
        assertEquals(Cats.PERSONAL, pipe(extra = listOf(e)).decide("5000198", "hello").categoryId)
    }

    @Test fun persianDigitsAndSpellingVariantsMatch() {
        val c = senderRule(MatchType.CONTAINS, "\u06F0\u06F0\u06F0\u06F0", Cats.FINANCE, 43)   // Persian 0000
        assertEquals(Cats.FINANCE, pipe(extra = listOf(c)).decide("+9821000012", "hello").categoryId)
        val k = Rule(id = 44, name = "k", field = MatchField.BODY, type = MatchType.KEYWORDS, pattern = "\u06A9\u062F \u062A\u0627\u06CC\u06CC\u062F \u0634\u0645\u0627", categoryId = Cats.BILLS, priority = 120)
        // message spelled with a hamza and an Arabic ya still matches
        assertEquals(Cats.BILLS, pipe(extra = listOf(k)).decide("SHOP", "\u06A9\u062F \u062A\u0623\u064A\u064A\u062F \u0634\u0645\u0627: 4821").categoryId)
    }

    @Test fun persianVerificationCodeGoesToOtps() {
        val d = pipe().decide("3000123", "\u06A9\u062F \u062A\u0627\u06CC\u06CC\u062F \u0634\u0645\u0627: 48213")
        assertEquals(Cats.OTP, d.categoryId); assertEquals("48213", d.extracted.otp)
    }

    @Test fun learnsFromWhatTheUserDid() {
        val b = LearnedModel.Builder()
        listOf("Your parcel 123 is out for delivery today", "Parcel delivery update: arriving today", "Delivery scheduled for your parcel").forEach { b.add("POSTCO", it, Cats.BILLS) }
        listOf("Happy birthday! see you tonight", "Dinner tonight at eight?", "Call me tonight when free").forEach { b.add("+989121111111", it, Cats.PERSONAL) }
        val m = b.build()
        assertEquals(Cats.BILLS, m.predict("POSTCO", "Your parcel is arriving for delivery")?.categoryId)
        assertEquals(null, LearnedModel.empty().predict("POSTCO", "anything"))
    }

    @Test fun learnedRoutingNeedsConfidenceAndIsSwitchable() {
        val b = LearnedModel.Builder()
        repeat(6) { b.add("POSTCO", "Your parcel $it is out for delivery today", Cats.BILLS) }
        repeat(6) { b.add("+989121111111", "dinner tonight see you later $it", Cats.PERSONAL) }
        val m = b.build()
        val p = Pipeline(RuleEngine(emptyList()), DefaultCategories.all(), PeopleIndex(emptyList()), BundledClassifier(), PipelineConfig(), { false }, { false }, learner = { s, t -> m.predict(s, t) })
        val d = p.decide("POSTCO", "Your parcel is out for delivery today")
        assertEquals(Cats.BILLS, d.categoryId); assertEquals(Source.LEARNED, d.source)
        val off = Pipeline(RuleEngine(emptyList()), DefaultCategories.all(), PeopleIndex(emptyList()), BundledClassifier(), PipelineConfig(learnAuto = false), { false }, { false }, learner = { s, t -> m.predict(s, t) })
        assertEquals(Source.DEFAULT, off.decide("POSTCO", "Your parcel is out for delivery today").source)
    }

    @Test fun peopleHaveTheirOwnListSeparateFromPersonal() {
        val cats = DefaultCategories.all()
        assertTrue(cats.any { it.id == Cats.PEOPLE } && cats.any { it.id == Cats.PERSONAL })
        val d = Pipeline(RuleEngine(emptyList()), cats, PeopleIndex(listOf(Person(id = 1, name = "Ali", numbers = listOf("+989121234567")))), null, PipelineConfig(), { false }, { false }).decide("+989121234567", "hello")
        assertEquals(Cats.PEOPLE, d.categoryId)
    }

    @Test fun contentWordsSkipNumbersLinksAndFiller() {
        val w = ContentWords.fromBody("Dear user, big jackpot winners! Claim 5000 now at http://spam.example.com/x jackpot")
        assertTrue("jackpot" in w); assertTrue(w.none { it.startsWith("http") || it.any(Char::isDigit) }); assertTrue("dear" !in w)
    }
    @Test fun contentWordsPersian() {
        val w = ContentWords.fromBody("\u0634\u0645\u0627 \u0628\u0631\u0646\u062F\u0647 \u062C\u0627\u06CC\u0632\u0647 \u0647\u0632\u0627\u0631 \u062A\u0648\u0645\u0627\u0646\u06CC \u0634\u062F\u06CC\u062F")
        assertTrue(w.isNotEmpty()); assertTrue("\u0634\u0645\u0627" !in w)
    }
    @Test fun mergeKeepsExistingAndSkipsDuplicates() {
        assertEquals("a1b2,jackpot,lottery", ContentWords.merge("a1b2,jackpot", listOf("Jackpot", "lottery")))
    }

    @Test fun oneTimePasswordPhraseInEverySpelling() {
        val words = listOf("\u0631\u0645\u0632 \u064A\u0643 \u0628\u0627\u0631 \u0645\u0635\u0631\u0641", "\u0631\u0645\u0632 \u06CC\u06A9\u200C\u0628\u0627\u0631 \u0645\u0635\u0631\u0641", "\u0631\u0645\u0632 \u06CC\u06A9\u0628\u0627\u0631 \u0645\u0635\u0631\u0641")
        for (w in words) {
            val d = pipe(extra = DefaultRules.all()).decide("3000123", "$w \u0634\u0645\u0627: \u06F4\u06F8\u06F2\u06F9\u06F1\u06F7")
            assertEquals(Cats.OTP, d.categoryId); assertEquals("482917", d.extracted.otp)
        }
    }

    @Test fun tabOrderMovesUnreadListsForward() {
        val l = listOf("a", "b", "c", "d")
        assertEquals(l, TabOrder.arrange(l, mapOf("c" to 2), emptySet(), autoMove = false))
        assertEquals(listOf("c", "d", "a", "b"), TabOrder.arrange(l, mapOf("c" to 2, "d" to 1), emptySet(), autoMove = true))
        assertEquals(l, TabOrder.arrange(l, emptyMap(), emptySet(), autoMove = true))
    }
    @Test fun lockedTabKeepsItsSlot() {
        val l = listOf("a", "b", "c", "d")
        assertEquals(listOf("d", "b", "a", "c"), TabOrder.arrange(l, mapOf("d" to 3), setOf("b"), autoMove = true))
        assertEquals(listOf("a", "b", "c", "d"), TabOrder.arrange(l, mapOf("b" to 5), setOf("b"), autoMove = true))
    }

    @Test fun bidiKeepsNumbersTogether() {
        assertEquals("\u2066+98 912 345 6789\u2069", Bidi.forRtl("+98 912 345 6789"))
        assertEquals("\u0634\u0645\u0627\u0631\u0647 \u206612:30\u2069 \u0627\u0633\u062A", Bidi.forRtl("\u0634\u0645\u0627\u0631\u0647 12:30 \u0627\u0633\u062A"))
        assertEquals(Bidi.forRtl("a 5"), Bidi.forRtl(Bidi.forRtl("a 5")))
        assertTrue(Bidi.isRtlParagraph("+98 912")); assertTrue(Bidi.isRtlParagraph("\u0633\u0644\u0627\u0645 hello"))
        assertFalse(Bidi.isRtlParagraph("Your code is 1234"))
    }

    @Test fun bidiPersianDigitsAndPercent() {
        assertEquals("\u2066\u06F2\u066A\u2069 \u0627\u0632", Bidi.forRtl("\u06F2\u066A \u0627\u0632"))
    }
    @Test fun senderCoreMatchesPersianDigitContacts() {
        assertEquals(Senders.core("+989121234567"), Senders.core("\u06F0\u06F9\u06F1\u06F2\u06F1\u06F2\u06F3\u06F4\u06F5\u06F6\u06F7"))
    }
}
