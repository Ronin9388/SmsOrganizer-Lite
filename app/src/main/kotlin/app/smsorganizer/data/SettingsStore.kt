package app.smsorganizer.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import app.smsorganizer.domain.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

enum class ThemeMode { LIGHT, DARK, AUTO }
enum class Look { ANDROID, IOS }

/** A user-made theme: two swatches picked from the Persian palette (indices into PersianPalette). */
data class UserTheme(val name: String, val primaryIdx: Int, val accentIdx: Int)

/** One configurable remote / local-server model endpoint (OpenAI-compatible chat API). The API key is stored encrypted. */
data class RemoteAi(val preset: String = "custom", val baseUrl: String = "", val model: String = "", val keyEnc: String = "")

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.AUTO,
    val look: Look = Look.ANDROID,
    val persianIdx: Int = 3,
    val activeCustomTheme: Int = -1,
    val customThemes: List<UserTheme> = emptyList(),
    val pipeline: PipelineConfig = PipelineConfig(),
    val aiCaps: Set<String> = setOf("categorize", "learn"),
    val onboarded: Boolean = false,
    val historyImported: Boolean = false,
    val defaultsSeeded: Boolean = false,
    // ---- security ----
    val pinRecord: String? = null,
    val pinFails: Int = 0,
    val pinLockUntil: Long = 0,
    val lockedSections: Set<String> = emptySet(),
    /** 0 = relock as soon as the app leaves the foreground. */
    val relockMinutes: Int = 0,
    val secureWindow: Boolean = false,
    // ---- AI manager ----
    /** "bundled" (offline rules + keyword AI only), "ondevice" (LiteRT-LM model file), or "remote". */
    val aiProvider: String = "bundled",
    val aiModelPath: String = "",
    val aiRemote: RemoteAi = RemoteAi(),
    /** Master switch for any request that leaves the device. Off by default and always off in the Play build. */
    val aiNetworkAllowed: Boolean = false,
    val aiRedact: RedactLevel = RedactLevel.STRICT,
    // ---- performance / AI power ----
    val perfMode: PerfMode = PerfMode.NORMAL,
    /** False until the device check (or you) picked a mode, so the first run can choose a sensible one. */
    val perfChosen: Boolean = false,
    /** Background AI runs only while the phone is idle. */
    val aiIdleOnly: Boolean = true,
    val aiChargingOnly: Boolean = false,
    // ---- messages & swipe ----
    val swipeLeft: SwipeAction = SwipeAction.ARCHIVE,
    val swipeRight: SwipeAction = SwipeAction.TOGGLE_READ,
    val swipeLeftList: String = "",
    val swipeRightList: String = "",
    val tapOpensConversation: Boolean = true,
    val markReadOnOpen: Boolean = true,
    /** Moving a message to a list moves every message from that sender (and files their future ones there too). */
    val moveWholeSender: Boolean = true,
    /** Reject on an AI proposal sends its message to Junk. */
    val rejectToJunk: Boolean = true,
    val senderMemory: Boolean = true,
    val confirmDelete: Boolean = true,
    /** Tabs with unread messages move to the front (Junk, Archive and Pending stay last). */
    val tabAutoMove: Boolean = false,
    /** Ids of tabs whose position is locked (they never move when [tabAutoMove] is on). */
    val tabLocked: Set<String> = emptySet(),
    /** Sender cores whose notifications you switched off from the conversation menu. */
    val mutedSenders: Set<String> = emptySet(),
    /** Per-list pop-up setting, stored as "listId|MODE" with MODE = ON, PRIORITY or OFF. A list without an entry keeps its own Silence setting. */
    val notifyModes: Set<String> = emptySet(),
    // ---- rules redesign ----
    val classificationMode: ClassificationMode = ClassificationMode.BALANCED,
    val confAutoAt: Float = 0.90f,
    val confReviewAt: Float = 0.70f,
    val confMidAuto: Boolean = false,
    /** Also queue unfamiliar texts from known senders in New & Unrecognized. */
    val watchKnownSenders: Boolean = true,
    /** Keep short example texts in New & Unrecognized (off = only counts and times are stored). */
    val keepExamples: Boolean = true,
    val rulesMigrated: Boolean = false,
    /** Days a message stays in Trash before it is erased for good. 0 = keep until you empty it. */
    val trashDays: Int = 30,
    // ---- display ----
    val previewLines: Int = 0,       // 0 = follow the performance mode
    val showContactNames: Boolean = true,
    val compactRows: Boolean = false,
    val listBySender: Boolean = false,
    val fontScale: Float = 1f,
    val use24Hour: Boolean = true,
    val language: String = "system",      // system | en | fa
    val askRepeated: Boolean = true,       // ask where a repeating unsorted sender should go
    val showPhotos: Boolean = true,        // contact photos in lists and chats
    // ---- notifications & codes ----
    val notifyEnabled: Boolean = true,
    val notifyShowText: Boolean = true,
    val otpPopup: Boolean = true,
    val otpAutoCopy: Boolean = false,
    val otpInNotification: Boolean = true,
    val clipboardClearSec: Int = 30,
    // ---- housekeeping flags ----
    val sentImported: Boolean = false,
    // ---- colours (0..360 hue; -1 = use the chosen theme as is) and shadow strength 0..3 ----
    val accentHue: Int = -1,
    val bgHue: Int = -1,
    val shadowLevel: Int = 1,
    val defaultsVersion: Int = 0,
)

/** The pop-up mode you chose for a list ("ON", "PRIORITY" or "OFF"), or null when you never chose one. */
fun AppSettings.notifyMode(listId: String): String? = notifyModes.firstOrNull { it.startsWith("$listId|") }?.substringAfter('|')

private val Context.store by preferencesDataStore("settings")

class SettingsStore(private val ctx: Context) {
    private object K {
        val mode = stringPreferencesKey("mode"); val look = stringPreferencesKey("look")
        val persian = intPreferencesKey("persian"); val custom = intPreferencesKey("custom_active")
        val themes = stringPreferencesKey("themes")
        val strict = booleanPreferencesKey("strict")
        val silencePending = booleanPreferencesKey("strict_silence_pending")
        val ai = booleanPreferencesKey("ai"); val aiMode = stringPreferencesKey("ai_mode")
        val aiThr = floatPreferencesKey("ai_threshold"); val caps = stringSetPreferencesKey("ai_caps")
        val onboarded = booleanPreferencesKey("onboarded"); val imported = booleanPreferencesKey("imported")
        val seeded = booleanPreferencesKey("seeded")
        val pin = stringPreferencesKey("pin"); val pinFails = intPreferencesKey("pin_fails"); val pinLock = longPreferencesKey("pin_lock_until")
        val sections = stringSetPreferencesKey("locked_sections"); val relock = intPreferencesKey("relock_min"); val secure = booleanPreferencesKey("secure_window")
        val aiProv = stringPreferencesKey("ai_provider"); val aiModel = stringPreferencesKey("ai_model_path")
        val aiPreset = stringPreferencesKey("ai_preset"); val aiUrl = stringPreferencesKey("ai_url"); val aiModelName = stringPreferencesKey("ai_model_name")
        val aiKey = stringPreferencesKey("ai_key"); val aiNet = booleanPreferencesKey("ai_net"); val aiRedact = stringPreferencesKey("ai_redact")
        val perf = stringPreferencesKey("perf_mode"); val perfChosen = booleanPreferencesKey("perf_chosen")
        val aiIdle = booleanPreferencesKey("ai_idle_only"); val aiCharging = booleanPreferencesKey("ai_charging_only")
        val swL = stringPreferencesKey("swipe_left"); val swR = stringPreferencesKey("swipe_right")
        val swLL = stringPreferencesKey("swipe_left_list"); val swRL = stringPreferencesKey("swipe_right_list")
        val tapOpen = booleanPreferencesKey("tap_opens"); val readOnOpen = booleanPreferencesKey("read_on_open")
        val wholeSender = booleanPreferencesKey("move_whole_sender"); val rejectJunk = booleanPreferencesKey("reject_to_junk")
        val memory = booleanPreferencesKey("sender_memory"); val confirmDel = booleanPreferencesKey("confirm_delete")
        val trashDays = intPreferencesKey("trash_days")
        val tabAuto = booleanPreferencesKey("tab_auto_move")
        val tabLock = stringSetPreferencesKey("tab_locked"); val notifyModes = stringSetPreferencesKey("notify_modes")
        val muted = stringSetPreferencesKey("muted_senders")
        val clsMode = stringPreferencesKey("cls_mode"); val confAuto = floatPreferencesKey("conf_auto"); val confRev = floatPreferencesKey("conf_review")
        val confMid = booleanPreferencesKey("conf_mid"); val watchKnown = booleanPreferencesKey("watch_known"); val keepEx = booleanPreferencesKey("keep_examples")
        val rulesMig = booleanPreferencesKey("rules_migrated")
        val preview = intPreferencesKey("preview_lines"); val names = booleanPreferencesKey("contact_names")
        val compact = booleanPreferencesKey("compact_rows"); val bySender = booleanPreferencesKey("list_by_sender"); val font = floatPreferencesKey("font_scale"); val h24 = booleanPreferencesKey("use_24h")
        val lang = stringPreferencesKey("language"); val askRep = booleanPreferencesKey("ask_repeated"); val photos = booleanPreferencesKey("show_photos")
        val notify = booleanPreferencesKey("notify_enabled"); val notifyText = booleanPreferencesKey("notify_text")
        val otpPop = booleanPreferencesKey("otp_popup"); val otpCopy = booleanPreferencesKey("otp_autocopy")
        val otpNotif = booleanPreferencesKey("otp_in_notification"); val clipSec = intPreferencesKey("clipboard_clear_sec")
        val sentImported = booleanPreferencesKey("sent_imported"); val defVer = intPreferencesKey("defaults_version")
        val accHue = intPreferencesKey("accent_hue"); val bgHueK = intPreferencesKey("bg_hue"); val shadowK = intPreferencesKey("shadow_level")
        val learnA = booleanPreferencesKey("learn_auto"); val learnT = floatPreferencesKey("learn_thr")
    }

    private inline fun <reified E : Enum<E>> Preferences.enumOf(k: Preferences.Key<String>, def: E): E =
        this[k]?.let { v -> enumValues<E>().firstOrNull { it.name == v } } ?: def

    private fun decode(p: Preferences): AppSettings {
        val d = AppSettings()
        return AppSettings(
            themeMode = p[K.mode]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.themeMode,
            look = p[K.look]?.let { runCatching { Look.valueOf(it) }.getOrNull() } ?: d.look,
            persianIdx = p[K.persian] ?: d.persianIdx,
            activeCustomTheme = p[K.custom] ?: -1,
            customThemes = parseThemes(p[K.themes]),
            pipeline = PipelineConfig(
                strict = p[K.strict] ?: false,
                strictSilencePending = p[K.silencePending] ?: true,
                aiEnabled = p[K.ai] ?: true,
                aiMode = p[K.aiMode]?.let { runCatching { AiMode.valueOf(it) }.getOrNull() } ?: AiMode.SUGGEST,
                aiThreshold = p[K.aiThr] ?: 0.9f,
                learnAuto = p[K.learnA] ?: true,
                learnThreshold = p[K.learnT] ?: 0.85f,
            ),
            aiCaps = p[K.caps] ?: d.aiCaps,
            onboarded = p[K.onboarded] ?: false,
            historyImported = p[K.imported] ?: false,
            defaultsSeeded = p[K.seeded] ?: false,
            pinRecord = p[K.pin], pinFails = p[K.pinFails] ?: 0, pinLockUntil = p[K.pinLock] ?: 0,
            lockedSections = p[K.sections] ?: emptySet(), relockMinutes = p[K.relock] ?: 0, secureWindow = p[K.secure] ?: false,
            aiProvider = p[K.aiProv] ?: "bundled", aiModelPath = p[K.aiModel] ?: "",
            aiRemote = RemoteAi(p[K.aiPreset] ?: "custom", p[K.aiUrl] ?: "", p[K.aiModelName] ?: "", p[K.aiKey] ?: ""),
            aiNetworkAllowed = p[K.aiNet] ?: false,
            aiRedact = p[K.aiRedact]?.let { runCatching { RedactLevel.valueOf(it) }.getOrNull() } ?: RedactLevel.STRICT,
            perfMode = p.enumOf(K.perf, d.perfMode), perfChosen = p[K.perfChosen] ?: false,
            aiIdleOnly = p[K.aiIdle] ?: d.aiIdleOnly, aiChargingOnly = p[K.aiCharging] ?: d.aiChargingOnly,
            swipeLeft = p.enumOf(K.swL, d.swipeLeft), swipeRight = p.enumOf(K.swR, d.swipeRight),
            swipeLeftList = p[K.swLL] ?: "", swipeRightList = p[K.swRL] ?: "",
            tapOpensConversation = p[K.tapOpen] ?: d.tapOpensConversation, markReadOnOpen = p[K.readOnOpen] ?: d.markReadOnOpen,
            moveWholeSender = p[K.wholeSender] ?: d.moveWholeSender, rejectToJunk = p[K.rejectJunk] ?: d.rejectToJunk,
            senderMemory = p[K.memory] ?: d.senderMemory, confirmDelete = p[K.confirmDel] ?: d.confirmDelete, trashDays = p[K.trashDays] ?: d.trashDays,
            tabAutoMove = p[K.tabAuto] ?: d.tabAutoMove, tabLocked = p[K.tabLock] ?: emptySet(), mutedSenders = p[K.muted] ?: emptySet(), notifyModes = p[K.notifyModes] ?: emptySet(),
            classificationMode = p.enumOf(K.clsMode, d.classificationMode), confAutoAt = p[K.confAuto] ?: d.confAutoAt, confReviewAt = p[K.confRev] ?: d.confReviewAt,
            confMidAuto = p[K.confMid] ?: d.confMidAuto, watchKnownSenders = p[K.watchKnown] ?: d.watchKnownSenders, keepExamples = p[K.keepEx] ?: d.keepExamples,
            rulesMigrated = p[K.rulesMig] ?: d.rulesMigrated,
            previewLines = p[K.preview] ?: d.previewLines, showContactNames = p[K.names] ?: d.showContactNames,
            compactRows = p[K.compact] ?: d.compactRows, listBySender = p[K.bySender] ?: d.listBySender, fontScale = p[K.font] ?: d.fontScale, use24Hour = p[K.h24] ?: d.use24Hour,
            language = p[K.lang] ?: d.language, askRepeated = p[K.askRep] ?: d.askRepeated, showPhotos = p[K.photos] ?: d.showPhotos,
            notifyEnabled = p[K.notify] ?: d.notifyEnabled, notifyShowText = p[K.notifyText] ?: d.notifyShowText,
            otpPopup = p[K.otpPop] ?: d.otpPopup, otpAutoCopy = p[K.otpCopy] ?: d.otpAutoCopy,
            otpInNotification = p[K.otpNotif] ?: d.otpInNotification, clipboardClearSec = p[K.clipSec] ?: d.clipboardClearSec,
            sentImported = p[K.sentImported] ?: false, defaultsVersion = p[K.defVer] ?: 0,
            accentHue = p[K.accHue] ?: -1, bgHue = p[K.bgHueK] ?: -1, shadowLevel = p[K.shadowK] ?: 1,
        )
    }

    private fun encode(s: AppSettings, p: MutablePreferences) {
        p[K.mode] = s.themeMode.name; p[K.look] = s.look.name; p[K.persian] = s.persianIdx
        p[K.custom] = s.activeCustomTheme; p[K.themes] = encodeThemes(s.customThemes)
        p[K.strict] = s.pipeline.strict
        p[K.silencePending] = s.pipeline.strictSilencePending
        p[K.ai] = s.pipeline.aiEnabled; p[K.aiMode] = s.pipeline.aiMode.name; p[K.aiThr] = s.pipeline.aiThreshold
        p[K.caps] = s.aiCaps; p[K.onboarded] = s.onboarded; p[K.imported] = s.historyImported; p[K.seeded] = s.defaultsSeeded
        if (s.pinRecord != null) p[K.pin] = s.pinRecord else p.remove(K.pin)
        p[K.pinFails] = s.pinFails; p[K.pinLock] = s.pinLockUntil; p[K.sections] = s.lockedSections
        p[K.relock] = s.relockMinutes; p[K.secure] = s.secureWindow
        p[K.aiProv] = s.aiProvider; p[K.aiModel] = s.aiModelPath
        p[K.aiPreset] = s.aiRemote.preset; p[K.aiUrl] = s.aiRemote.baseUrl; p[K.aiModelName] = s.aiRemote.model; p[K.aiKey] = s.aiRemote.keyEnc
        p[K.aiNet] = s.aiNetworkAllowed; p[K.aiRedact] = s.aiRedact.name
        p[K.perf] = s.perfMode.name; p[K.perfChosen] = s.perfChosen; p[K.aiIdle] = s.aiIdleOnly; p[K.aiCharging] = s.aiChargingOnly
        p[K.swL] = s.swipeLeft.name; p[K.swR] = s.swipeRight.name; p[K.swLL] = s.swipeLeftList; p[K.swRL] = s.swipeRightList
        p[K.tapOpen] = s.tapOpensConversation; p[K.readOnOpen] = s.markReadOnOpen; p[K.wholeSender] = s.moveWholeSender
        p[K.rejectJunk] = s.rejectToJunk; p[K.memory] = s.senderMemory; p[K.confirmDel] = s.confirmDelete; p[K.trashDays] = s.trashDays
        p[K.tabAuto] = s.tabAutoMove; p[K.tabLock] = s.tabLocked; p[K.muted] = s.mutedSenders; p[K.notifyModes] = s.notifyModes
        p[K.clsMode] = s.classificationMode.name; p[K.confAuto] = s.confAutoAt; p[K.confRev] = s.confReviewAt; p[K.confMid] = s.confMidAuto
        p[K.watchKnown] = s.watchKnownSenders; p[K.keepEx] = s.keepExamples; p[K.rulesMig] = s.rulesMigrated
        p[K.preview] = s.previewLines; p[K.names] = s.showContactNames; p[K.compact] = s.compactRows; p[K.bySender] = s.listBySender; p[K.font] = s.fontScale; p[K.h24] = s.use24Hour
        p[K.lang] = s.language; p[K.askRep] = s.askRepeated; p[K.photos] = s.showPhotos
        p[K.notify] = s.notifyEnabled; p[K.notifyText] = s.notifyShowText; p[K.otpPop] = s.otpPopup; p[K.otpCopy] = s.otpAutoCopy
        p[K.otpNotif] = s.otpInNotification; p[K.clipSec] = s.clipboardClearSec
        p[K.sentImported] = s.sentImported; p[K.defVer] = s.defaultsVersion
        p[K.accHue] = s.accentHue; p[K.bgHueK] = s.bgHue; p[K.shadowK] = s.shadowLevel
        p[K.learnA] = s.pipeline.learnAuto; p[K.learnT] = s.pipeline.learnThreshold
    }

    val flow: Flow<AppSettings> = ctx.store.data.map { decode(it) }

    /** Atomic read-modify-write inside one DataStore transaction, so rapid slider changes can't clobber each other. */
    suspend fun update(f: AppSettings.() -> AppSettings) {
        ctx.store.edit { p -> encode(decode(p).f(), p) }
    }

    private fun encodeThemes(t: List<UserTheme>) = JSONArray().also { a ->
        t.forEach { a.put(JSONObject().put("n", it.name).put("p", it.primaryIdx).put("a", it.accentIdx)) }
    }.toString()

    private fun parseThemes(s: String?): List<UserTheme> = runCatching {
        val a = JSONArray(s ?: "[]")
        (0 until a.length()).map { val o = a.getJSONObject(it); UserTheme(o.getString("n"), o.getInt("p"), o.getInt("a")) }
    }.getOrDefault(emptyList())
}
