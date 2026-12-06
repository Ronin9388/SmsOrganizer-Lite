package app.smsorganizer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import java.util.Locale

/** True while the UI is shown in Persian. */
val LocalPersian = compositionLocalOf { false }

/** "system" follows the phone, "en" = English, "fa" = Persian. */
fun isPersian(setting: String): Boolean = when (setting) {
    "fa" -> true
    "en" -> false
    else -> Locale.getDefault().language == "fa"
}

@Composable
fun WithLanguage(setting: String, content: @Composable () -> Unit) {
    val fa = isPersian(setting)
    CompositionLocalProvider(
        LocalPersian provides fa,
        LocalLayoutDirection provides if (fa) LayoutDirection.Rtl else LayoutDirection.Ltr,
        // Rebuild everything below when the language flips, so no screen keeps old text or the old layout direction until a tab change.
        content = { androidx.compose.runtime.key(fa) { content() } },
    )
}

/**
 * Every Text("...") in this package goes through here (a same-package function wins over the Material one),
 * so screens need no changes. Unknown or dynamic strings stay English instead of breaking.
 */
@Composable
fun Text(
    text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null, fontWeight: FontWeight? = null, fontFamily: FontFamily? = null, letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null, textAlign: TextAlign? = null, lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip, softWrap: Boolean = true, maxLines: Int = Int.MAX_VALUE, minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null, style: TextStyle = LocalTextStyle.current,
) {
    val shown = if (LocalPersian.current) tr(text) else text
    androidx.compose.material3.Text(
        text = shown, modifier = modifier, color = color, fontSize = fontSize, fontStyle = fontStyle, fontWeight = fontWeight, fontFamily = fontFamily,
        letterSpacing = letterSpacing, textDecoration = textDecoration, textAlign = textAlign, lineHeight = lineHeight, overflow = overflow,
        softWrap = softWrap, maxLines = maxLines, minLines = minLines, onTextLayout = onTextLayout, style = style,
    )
}

private val patterns: List<Pair<Regex, (MatchResult) -> String>> = listOf(
    Regex("""(\d+) selected""") to { m -> "${m.groupValues[1]} انتخاب شد" },
    Regex("""New (\d+)""") to { m -> "جدید ${m.groupValues[1]}" },
    Regex("""Pending (\d+)""") to { m -> "در انتظار ${m.groupValues[1]}" },
    Regex("""Proposals \((\d+)\)""") to { m -> "پیشنهادها (${m.groupValues[1]})" },
    Regex("""Add (\d+)""") to { m -> "افزودن ${m.groupValues[1]}" },
    Regex("""Text size: (\d+)%""") to { m -> "اندازه متن: ${m.groupValues[1]}٪" },
    Regex("""Select all shown \((\d+)\)""") to { m -> "انتخاب همه موارد نمایش‌داده‌شده (${m.groupValues[1]})" },
    Regex("""(\d+) messages? moved\.""") to { m -> "${m.groupValues[1]} پیام منتقل شد." },
    Regex("""Added (\d+) people from your contacts\.""") to { m -> "${m.groupValues[1]} نفر از مخاطبین اضافه شد." },
    Regex("""Added (\d+) people\.""") to { m -> "${m.groupValues[1]} نفر اضافه شد." },
    Regex("""Imported (\d+) messages\. Everything stays on this device\.""") to { m -> "${m.groupValues[1]} پیام وارد شد. همه‌چیز روی همین دستگاه می‌ماند." },
    Regex("""Trash emptied \((\d+)\)\.""") to { m -> "سطل زباله خالی شد (${m.groupValues[1]})." },
    Regex("""(.+) sent (\d+) messages""") to { m -> "${m.groupValues[1]} ${m.groupValues[2]} پیام فرستاده است" },
    Regex("""Moved everything from (.+)\.""") to { m -> "همه پیام‌های ${m.groupValues[1]} منتقل شد." },
    Regex("""(\d+) pinned\.""") to { m -> "${m.groupValues[1]} پیام سنجاق شد." },
    Regex("""(\d+) unpinned\.""") to { m -> "سنجاق ${m.groupValues[1]} پیام برداشته شد." },
    Regex("""(\d+) marked read\.""") to { m -> "${m.groupValues[1]} پیام خوانده شد." },
    Regex("""(\d+) (marked read|marked unread|pinned|unpinned|archived|moved|restored|moved to Trash|sent to Junk|added to OTPs|deleted for good)\.""") to { m ->
        val w = mapOf("marked read" to "خوانده شد", "marked unread" to "نخوانده شد", "pinned" to "سنجاق شد", "unpinned" to "از سنجاق درآمد", "archived" to "بایگانی شد", "moved" to "منتقل شد",
            "restored" to "بازیابی شد", "moved to Trash" to "به سطل زباله رفت", "sent to Junk" to "به هرزنامه رفت", "added to OTPs" to "به کدها اضافه شد", "deleted for good" to "برای همیشه حذف شد")
        "${m.groupValues[1]} پیام ${w[m.groupValues[2]]}."
    },
    Regex("""Filed (\d+) people and their messages in (.*)\.""") to { m -> "${m.groupValues[1]} نفر و پیام‌هایشان در ${m.groupValues[2]} گذاشته شد." },
    Regex("""(\d+) people\. Their past messages move now and new ones follow automatically\.""") to { m -> "${m.groupValues[1]} نفر. پیام‌های قبلی‌شان همین حالا منتقل می‌شود و پیام‌های تازه خودکار می‌روند." },
    Regex("""(\d+) message\(s\) waiting\. They are reviewed (while the phone is idle|in the background)\.""") to { m ->
        "${m.groupValues[1]} پیام منتظر است. " + if (m.groupValues[2].startsWith("while")) "وقتی گوشی بیکار باشد بررسی می‌شوند." else "در پس‌زمینه بررسی می‌شوند."
    },
    Regex("""Auto-apply above (\d+)%""") to { m -> "اعمال خودکار بالای ${m.groupValues[1]}٪" },
    Regex("""Engine: (.+)""") to { m -> "موتور: " + tr(m.groupValues[1]) },
    Regex("""Import failed: (.*)""") to { m -> "وارد کردن ناموفق بود: ${m.groupValues[1]}" },
    Regex("""Stopped: (.*)""") to { m -> "متوقف شد: ${m.groupValues[1]}" },
    Regex("""Reviewed (\d+), (\d+) new proposal\(s\), (\d+) auto-applied, (\d+) kept on device\.(.*)""") to { m ->
        "${m.groupValues[1]} پیام بررسی شد، ${m.groupValues[2]} پیشنهاد تازه، ${m.groupValues[3]} اعمال خودکار، ${m.groupValues[4]} روی دستگاه ماند.${m.groupValues[5]}"
    },
    Regex("""Persian color: (.+)""") to { m -> "رنگ ایرانی: ${m.groupValues[1]}" },
    Regex("""Copy code (.+)""") to { m -> "کپی کد ${m.groupValues[1]}" },
    Regex("""Always file (.+) in (.+)""") to { m -> "همیشه ${m.groupValues[1]} را در ${m.groupValues[2]} بگذار" },
    Regex("""Approve sender (.+)""") to { m -> "تأیید فرستنده ${m.groupValues[1]}" },
    Regex("""Trash is emptied after (\d+) days\. Swipe right to restore\.""") to { m -> "سطل زباله پس از ${m.groupValues[1]} روز خالی می‌شود. برای بازیابی به راست بکشید." },
    Regex("""Delete "(.+)"\?""") to { m -> "«${m.groupValues[1]}» حذف شود؟" },
    Regex("""AI has (\d+) suggestions?\. Tap a chip to accept\.""") to { m -> "هوش مصنوعی ${m.groupValues[1]} پیشنهاد دارد. برای پذیرفتن روی برچسب بزنید." },
)

/** Translates [s] only while the UI is Persian. For text built in code (not passed straight to Text). */
@Composable
fun t(s: String): String = if (LocalPersian.current) tr(s) else s

private fun faDigits(s: String) = s.map { if (it in '0'..'9') '\u06F0' + (it - '0') else it }.joinToString("")

fun tr(s: String): String = fa[s] ?: faMore[s] ?: morePatterns.firstNotNullOfOrNull { (r, f) -> r.matchEntire(s)?.let(f) } ?: patterns.firstNotNullOfOrNull { (r, f) -> r.matchEntire(s)?.let(f) } ?: s


private val morePatterns: List<Pair<Regex, (MatchResult) -> String>> = listOf(
    Regex("""Code copied\. It clears from the clipboard in (\d+) seconds\.""") to { m -> "کد کپی شد. ${m.groupValues[1]} ثانیه دیگر از کلیپ‌بورد پاک می‌شود." },
    Regex("""Learned from (\d+) of your moves""") to { m -> "از ${m.groupValues[1]} جابه‌جایی شما یاد گرفته" },
    Regex("""Always: (.+)""") to { m -> "همیشه: ${m.groupValues[1]}" },
    Regex("""Sender (.+)""") to { m -> "فرستنده ${m.groupValues[1]}" },
    Regex("""(.+): keywords""") to { m -> "${tr(m.groupValues[1])}: کلمات کلیدی" },
    Regex("""Code: (.+)""") to { m -> "کد: ${m.groupValues[1]}" },
    Regex("""Copy (\d+)""") to { m -> "کپی ${m.groupValues[1]}" },
    Regex("""AI: (.+)\? (\d+)%""") to { m -> "هوشمند: ${tr(m.groupValues[1])}؟ ${m.groupValues[2]}٪" },
    Regex("""Added (\d+) to People\.""") to { m -> "${m.groupValues[1]} مورد به افراد اضافه شد." },
    Regex("""(.+) failed: (.*)""") to { m -> "${tr(m.groupValues[1])} ناموفق بود: ${m.groupValues[2]}" },
    Regex("""Wrong PIN\. (\d+) more tries before a delay\.""") to { m -> "رمز اشتباه است. ${m.groupValues[1]} تلاش دیگر تا شروع تأخیر." },
    Regex("""Too many attempts\. Try again in (\d+)s\.""") to { m -> "تلاش‌های زیاد. ${m.groupValues[1]} ثانیه دیگر دوباره امتحان کنید." },
    Regex("""Model imported \((\d+) MB\)\. Tap Test to check it\.""") to { m -> "مدل وارد شد (${m.groupValues[1]} مگابایت). برای بررسی «آزمایش» را بزنید." },
    Regex("""(.+) is locked""") to { m -> "${tr(m.groupValues[1])} قفل است" },
    Regex("""Filed (\d+) people and their messages in (.+)\.""") to { m -> "${m.groupValues[1]} نفر و پیام‌هایشان در ${tr(m.groupValues[2])} گذاشته شد." },
    Regex("""AI has (\d+) suggestions?\. Tap a chip to accept\.""") to { m -> "هوشمند ${m.groupValues[1]} پیشنهاد دارد. برای پذیرفتن روی برچسب بزنید." },
    Regex("""(\d+) messages? will be erased from this app and, when this is your default SMS app, from the phone\. This can't be undone\.""") to { m -> "${m.groupValues[1]} پیام از این برنامه و، اگر پیش‌فرض پیامک باشد، از گوشی پاک می‌شود. این کار برگشت‌پذیر نیست." },
    Regex("""(\d+) message\(s\) will move to (.+)\. Rules that file into this list are removed\. Messages themselves are never deleted\.""") to { m -> "${m.groupValues[1]} پیام به ${tr(m.groupValues[2])} می‌رود. قانون‌هایی که در این فهرست می‌گذارند حذف می‌شوند. خود پیام‌ها هرگز پاک نمی‌شوند." },
    Regex("""Its messages will move to (.+)\. Rules that file into this list are removed\. Messages themselves are never deleted\.""") to { m -> "پیام‌های آن به ${tr(m.groupValues[1])} می‌روند. قانون‌هایی که در این فهرست می‌گذارند حذف می‌شوند. خود پیام‌ها هرگز پاک نمی‌شوند." },
    Regex("""Move (.+) → (.+)""") to { m -> "انتقال ${m.groupValues[1]} ← ${tr(m.groupValues[2])}" },
    Regex("""New list "(.+)" for (.+)""") to { m -> "فهرست تازه «${m.groupValues[1]}» برای ${m.groupValues[2]}" },
    Regex("""Always file (.+) in (.+)""") to { m -> "همیشه ${m.groupValues[1]} را در ${tr(m.groupValues[2])} بگذار" },
    Regex("""→ (.+)""") to { m -> "← ${tr(m.groupValues[1])}" },
    Regex("""Recommended for it: (.+)""") to { m -> "پیشنهاد برای این گوشی: ${tr(m.groupValues[1])}" },
    Regex("""Use the recommended mode \((.+)\)""") to { m -> "استفاده از حالت پیشنهادی (${tr(m.groupValues[1])})" },
    Regex("""This phone: (.+)""") to { m -> "این گوشی: " + m.groupValues[1].replace(" RAM", " رم").replace(" CPU cores", " هسته پردازنده").replace("Android ", "اندروید ").replace("low-memory device", "حافظه کم") },
    Regex("""(.+) mode never loads a model or calls an API\. Switch to Normal or Full above to use these\.""") to { m -> "حالت ${tr(m.groupValues[1])} هرگز مدلی بارگذاری نمی‌کند و API صدا نمی‌زند. برای استفاده، بالا حالت معمولی یا کامل را انتخاب کنید." },
    Regex("""Sent: (.*)""") to { m -> "ارسال‌شده: ${m.groupValues[1]}" },
    Regex("""Got: (.*)""") to { m -> "دریافت‌شده: ${m.groupValues[1]}" },
    Regex("""Reviewed (\d+), (\d+) new proposal\(s\), (\d+) auto-applied, (\d+) kept on device\.(?: (\d+) still waiting\.)?(?: Stopped: (.*))?""") to { m ->
        "${m.groupValues[1]} پیام بررسی شد، ${m.groupValues[2]} پیشنهاد تازه، ${m.groupValues[3]} اعمال خودکار، ${m.groupValues[4]} روی دستگاه ماند." +
            (if (m.groupValues[5].isNotEmpty()) " ${m.groupValues[5]} پیام هنوز منتظر است." else "") + (if (m.groupValues[6].isNotEmpty()) " متوقف شد: ${m.groupValues[6]}" else "")
    },
)

private val faMore: Map<String, String> = mapOf(
    "Nothing" to "خالی", "Smart" to "هوشمند", "AI manager" to "مدیر هوش مصنوعی",
    "Accent color" to "رنگ تأکید", "Background color" to "رنگ پس‌زمینه", "Background strength" to "شدت پس‌زمینه", "Shadow" to "سایه", "Reset colors and shadow" to "بازنشانی رنگ‌ها و سایه",
    "Strict: no digits" to "سخت‌گیرانه: بدون رقم", "Light: 4+ digit runs" to "سبک: رشته‌های ۴ رقمی و بیشتر", "DEFAULT" to "پیش‌فرض",
    " · left device" to " · از دستگاه خارج شد", " · stayed on device" to " · روی دستگاه ماند",
    "Gemini (free tier)" to "جمینای (رایگان)", "Groq (free tier)" to "گروک (رایگان)", "OpenRouter (:free models)" to "اوپن‌روتر (مدل‌های رایگان)", "Local server" to "سرور محلی",
    "mark read" to "خوانده‌شده", "not in New" to "نه در «جدید»", "passes Strict" to "عبور از سخت‌گیرانه", "normal tab" to "زبانه معمولی", "archive" to "بایگانی", "silent" to "بی‌صدا",
    " (built-in)" to " (پیش‌فرض)", "never junk" to "هرگز هرزنامه نیست", "allow sender" to "اجازه فرستنده", "no action" to "بدون اقدام", "(deleted list)" to "(فهرست حذف‌شده)",
    "sender" to "فرستنده", "body" to "متن پیام", "message" to "پیام",
    "keywords" to "کلمات کلیدی", "contains" to "شامل", "starts with" to "شروع با", "equals" to "برابر با", "regex" to "الگوی پیشرفته",
    "num starts" to "شماره شروع شود با", "num contains" to "شماره شامل", "num ends" to "شماره تمام شود با",
    "Number starts with" to "شماره شروع شود با", "Number contains" to "شماره شامل باشد", "Number ends with" to "شماره تمام شود با",
    "Text has any of these words" to "متن شامل هر یک از این کلمات", "Text contains" to "متن شامل", "Text starts with" to "متن شروع شود با",
    "Digits, e.g. 0912 or 0000" to "رقم‌ها، مثلاً ۰۹۱۲ یا ۰۰۰۰", "Phrase, e.g. کد تایید شما" to "عبارت، مثلاً کد تایید شما",
    "Quick ideas" to "پیشنهادهای سریع", "Number begins with…" to "شماره با … شروع شود", "Number has … inside" to "شماره … را در خود داشته باشد", "Message has phrase…" to "پیام این عبارت را داشته باشد…",
    "Your words" to "کلمات شما", "Send to list" to "ارسال به فهرست", "Send to" to "ارسال به", "Send to a list…" to "ارسال به فهرست…", "Send to list…" to "ارسال به فهرست…", "Nothing to move: this chat has only messages you sent." to "چیزی برای انتقال نیست: این گفتگو فقط پیام‌های ارسالی شماست.",
    "OTP codes" to "کدهای یک‌بارمصرف", "Bank & payments" to "بانک و پرداخت", "Bills & reminders" to "قبض و یادآوری", "Promotions" to "تبلیغات", "Word \"bank\"" to "کلمه «بانک»",
    "Restore default lists" to "بازگرداندن فهرست‌های پیش‌فرض", "Restore default rules" to "بازگرداندن قانون‌های پیش‌فرض",
    "Learned from your moves" to "یادگرفته از کارهای شما", "Nothing learned yet" to "هنوز چیزی یاد نگرفته", "Every time you send a message to a list, the AI learns the sender and the words, in English and Farsi, and files similar messages the same way by itself." to "هر بار پیامی را به فهرستی می‌فرستید، هوشمند فرستنده و کلمات را (فارسی و انگلیسی) یاد می‌گیرد و پیام‌های مشابه را خودش همان‌طور دسته‌بندی می‌کند.",
    "Forget what the AI learned" to "فراموش کردن آموخته‌های هوشمند",
    "Pass Strict" to "عبور از سخت‌گیرانه",
)

private val fa: Map<String, String> = mapOf(
    // navigation + main screens
    "Inbox" to "صندوق پیام", "People" to "افراد", "Sorting" to "مرتب‌سازی", "AI" to "هوشمند", "Settings" to "تنظیمات",
    "Messages" to "پیام‌ها", "New" to "جدید", "Pending" to "در انتظار", "Junk" to "هرزنامه", "Junk log" to "گزارش هرزنامه", "Archive" to "بایگانی", "Trash" to "سطل زباله",
    "Personal" to "شخصی", "Finance" to "مالی", "OTPs" to "کدهای یک‌بارمصرف", "Bills" to "قبض‌ها", "Lists" to "فهرست‌ها", "Rules" to "قانون‌ها",
    "Search on this device" to "جستجو در این دستگاه", "Search people or numbers" to "جستجوی افراد یا شماره‌ها",
    "Nothing here." to "اینجا چیزی نیست.", "No matches." to "موردی پیدا نشد.", "Add list" to "افزودن فهرست", "New list" to "فهرست جدید", "New message" to "پیام جدید",
    "All unread messages. Long-press a tab to select everything in it." to "همه پیام‌های نخوانده. برای کارهای گروهی، روی یک زبانه نگه دارید.",
    "Junk: handled automatically. Swipe or select to rescue or delete." to "هرزنامه: خودکار مدیریت می‌شود. برای نجات یا حذف، بکشید یا انتخاب کنید.",
    "Archived messages. Swipe right to restore." to "پیام‌های بایگانی‌شده. برای بازیابی به راست بکشید.",
    "Trash is kept until you empty it. Swipe right to restore." to "سطل زباله تا وقتی خالی نکنید می‌ماند. برای بازیابی به راست بکشید.",
    "Strict Sender Control is on. Unknown senders wait here until you approve them." to "کنترل سخت‌گیرانه فرستنده روشن است. فرستنده‌های ناشناس اینجا منتظر تأیید شما می‌مانند.",
    "This app isn't your default SMS app, so it can't receive or send messages." to "این برنامه، پیام‌رسان پیش‌فرض شما نیست و نمی‌تواند پیام دریافت یا ارسال کند.",
    "Fix" to "رفع", "Empty Trash" to "خالی کردن سطل زباله",
    // actions
    "Cancel" to "انصراف", "Close" to "بستن", "Save" to "ذخیره", "Add" to "افزودن", "Delete" to "حذف", "Remove" to "برداشتن", "Change" to "تغییر", "Continue" to "ادامه", "Back" to "بازگشت",
    "Send" to "ارسال", "Copy" to "کپی", "Copy code" to "کپی کد", "Copy text" to "کپی متن", "Open chat" to "باز کردن گفتگو", "More" to "بیشتر", "Edit list" to "ویرایش فهرست",
    "Select" to "انتخاب", "Select all" to "انتخاب همه", "Selected" to "انتخاب‌شده", "Clear all shown" to "لغو انتخاب همه", "Restore" to "بازیابی", "Run" to "اجرا",
    "Mark read" to "علامت خوانده", "Mark unread" to "علامت نخوانده", "Mark as read" to "علامت‌گذاری به‌عنوان خوانده", "Mark read / unread" to "خوانده / نخوانده",
    "Pin / unpin" to "سنجاق / برداشتن سنجاق", "Pinned" to "سنجاق‌شده", "Move to…" to "ارسال به فهرست…", "Move to a list…" to "ارسال به فهرست…", "Move to a list" to "ارسال به فهرست", "Move to" to "ارسال به فهرست",
    "Add to OTPs" to "افزودن به کدهای یک‌بارمصرف", "Add to People" to "افزودن به افراد", "Add senders to People" to "افزودن فرستنده‌ها به افراد", "Approve senders" to "تأیید فرستنده‌ها", "Approve sender" to "تأیید فرستنده",
    "Send to Junk" to "فرستادن به هرزنامه", "Send to Junk log" to "فرستادن به گزارش هرزنامه", "Delete (to Trash)" to "حذف (به سطل زباله)", "Delete for good" to "حذف همیشگی", "Delete for good?" to "برای همیشه حذف شود؟",
    "Archive instead" to "به‌جای آن بایگانی کن", "Move conversation to Trash" to "انتقال گفتگو به سطل زباله", "Move whole conversation to a list" to "ارسال کل گفتگو به فهرست", "Move conversation to" to "ارسال گفتگو به فهرست",
    "Allow sender" to "اجازه به فرستنده", "Approve" to "تأیید", "Approve all" to "تأیید همه", "Reject" to "رد", "Always for these senders" to "همیشه برای این فرستنده‌ها", "Only these messages" to "فقط همین پیام‌ها",
    "Which list?" to "کدام فهرست؟", "Add all" to "افزودن همه", "Add all contacts" to "افزودن همه مخاطبین", "Add all contacts?" to "همه مخاطبین اضافه شوند؟", "Pick contacts" to "انتخاب مخاطبین", "Allow contacts" to "اجازه دسترسی به مخاطبین",
    "Import contacts" to "وارد کردن مخاطبین", "Add person" to "افزودن فرد", "Edit person" to "ویرایش فرد", "Delete person" to "حذف فرد", "Delete list" to "حذف فهرست", "Delete rule" to "حذف قانون", "Edit rule" to "ویرایش قانون", "New rule" to "قانون جدید",
    "Delete theme" to "حذف پوسته", "Create theme" to "ساخت پوسته", "My themes" to "پوسته‌های من",
    // conversation / compose
    "To (number or contact name)" to "به (شماره یا نام مخاطب)", "Allow contacts to search by name" to "اجازه دسترسی به مخاطبین برای جستجو با نام", "No contacts found." to "مخاطبی پیدا نشد.",
    "Text message" to "پیامک", "No messages yet. Write the first one below." to "هنوز پیامی نیست. اولین پیام را پایین بنویسید.", "This sender can't receive replies." to "این فرستنده امکان دریافت پاسخ ندارد.",
    "Couldn't send. Is this the default SMS app?" to "ارسال نشد. آیا این برنامه، پیام‌رسان پیش‌فرض است؟",
    // codes
    "Recent codes" to "کدهای اخیر", "No codes yet." to "هنوز کدی نیست.", "Verification code" to "کد تأیید", "No code found in this message." to "کدی در این پیام پیدا نشد.", "Code copied." to "کد کپی شد.",
    "Added to OTPs." to "به کدهای یک‌بارمصرف اضافه شد.", "Locked message" to "پیام قفل‌شده", "Locked message. Unlock in the Inbox." to "پیام قفل‌شده. از صندوق پیام قفل را باز کنید.",
    // notes
    "Moved." to "منتقل شد.", "Moved to Trash." to "به سطل زباله منتقل شد.", "Restored." to "بازیابی شد.", "Archived." to "بایگانی شد.", "Deleted for good." to "برای همیشه حذف شد.", "Sent to Junk." to "به هرزنامه فرستاده شد.",
    "Sender approved." to "فرستنده تأیید شد.", "Senders approved." to "فرستنده‌ها تأیید شدند.", "Added to People." to "به افراد اضافه شد.", "Moved the whole conversation." to "کل گفتگو منتقل شد.", "Approved." to "تأیید شد.",
    "Everything re-sorted." to "همه‌چیز دوباره مرتب شد.", "Re-sorting…" to "در حال مرتب‌سازی دوباره…", "AI memory cleared." to "حافظه هوش مصنوعی پاک شد.", "All approved." to "همه تأیید شدند.",
    // settings
    "Appearance" to "ظاهر", "Light" to "روشن", "Dark" to "تیره", "Auto" to "خودکار", "Android" to "اندروید", "Text size" to "اندازه متن", "Compact rows" to "ردیف‌های فشرده",
    "Smaller rows, more messages on screen" to "ردیف‌های کوچک‌تر، پیام‌های بیشتر در صفحه", "Show contact names" to "نمایش نام مخاطبین", "Needs the Contacts permission" to "نیاز به مجوز مخاطبین دارد",
    "24-hour clock" to "ساعت ۲۴ ساعته", "Preview lines per message" to "تعداد خط پیش‌نمایش هر پیام", "Color (Persian range)" to "رنگ (طیف ایرانی)", "Persian blue" to "آبی ایرانی", "Persian green" to "سبز ایرانی",
    "Persian indigo" to "نیلی ایرانی", "Persian orange" to "نارنجی ایرانی", "Persian pink" to "صورتی ایرانی", "Persian plum" to "آلویی ایرانی", "Persian red" to "قرمز ایرانی", "Persian rose" to "گل‌سرخی ایرانی",
    "Primary" to "اصلی", "Accent" to "تأکیدی", "Name" to "نام", "Icon" to "نماد", "Language" to "زبان", "System" to "سیستم", "English" to "English", "Persian" to "فارسی",
    "Messages & swipe" to "پیام‌ها و کشیدن", "Swipe a message to the left" to "کشیدن پیام به چپ", "Swipe a message to the right" to "کشیدن پیام به راست", "Pick the list for this swipe in Settings." to "فهرست این کشیدن را در تنظیمات انتخاب کنید.",
    "Tap opens the conversation" to "لمس، گفتگو را باز می‌کند", "Opening marks as read" to "باز کردن = خوانده شد", "Moving a message moves its whole sender" to "انتقال یک پیام، کل فرستنده را منتقل می‌کند",
    "Sending one contact to a list files every message from that sender there" to "فرستادن یک مخاطب به فهرست، همه پیام‌های آن فرستنده را همان‌جا می‌گذارد",
    "Remember where I put each sender" to "به خاطر بسپار هر فرستنده را کجا گذاشتم", "Next messages from a sender you sorted go straight to that list, no AI needed" to "پیام‌های بعدی فرستنده‌ای که مرتب کرده‌اید مستقیم به همان فهرست می‌روند، بدون نیاز به هوش مصنوعی",
    "Confirm before deleting for good" to "تأیید پیش از حذف همیشگی", "Empty Trash automatically after" to "خالی شدن خودکار سطل زباله پس از", "Never" to "هرگز", "7 days" to "۷ روز", "30 days" to "۳۰ روز", "90 days" to "۹۰ روز",
    "Off: a tap on a code opens the code popup, otherwise nothing opens" to "خاموش: لمس کد، پنجره کد را باز می‌کند و در غیر این صورت چیزی باز نمی‌شود", "Off: everything from the same sender moves too" to "خاموش: همه پیام‌های همان فرستنده هم منتقل می‌شوند",
    "Notifications & codes" to "اعلان‌ها و کدها", "Show notifications" to "نمایش اعلان‌ها", "Show message text in notifications" to "نمایش متن پیام در اعلان‌ها", "Locked messages never show their text" to "متن پیام‌های قفل‌شده هرگز نشان داده نمی‌شود",
    "Code popup" to "پنجره کد", "A big popup with a Copy button when a one-time code arrives" to "با رسیدن کد یک‌بارمصرف، یک پنجره بزرگ با دکمه کپی نشان داده می‌شود", "Show the code in the notification" to "نمایش کد در اعلان",
    "Hidden on the lock screen until you unlock" to "در صفحه قفل تا باز کردن قفل پنهان است", "Copy new codes automatically" to "کپی خودکار کدهای جدید", "Clear copied codes from the clipboard after" to "پاک کردن کدهای کپی‌شده از کلیپ‌بورد پس از",
    "15 s" to "۱۵ ثانیه", "30 s" to "۳۰ ثانیه", "60 s" to "۶۰ ثانیه",
    "Strict Sender Control" to "کنترل سخت‌گیرانه فرستنده", "Only approved senders in the main inbox" to "فقط فرستنده‌های تأییدشده در صندوق اصلی",
    "Silence Pending notifications" to "بی‌صدا کردن اعلان‌های در انتظار", "Security (PIN)" to "امنیت (رمز)", "Set PIN" to "تنظیم رمز", "Change PIN" to "تغییر رمز", "Lock now" to "قفل کن", "Lock these parts" to "این بخش‌ها را قفل کن",
    "Relock" to "قفل دوباره", "On leave" to "هنگام خروج", "1 min" to "۱ دقیقه", "5 min" to "۵ دقیقه", "15 min" to "۱۵ دقیقه", "Hide in recent apps and block screenshots" to "پنهان در برنامه‌های اخیر و مسدود کردن عکس صفحه",
    "Add a PIN to lock the app, individual screens, lists and people. The PIN is stored only as a salted hash on this phone." to "برای قفل کردن برنامه، صفحه‌ها، فهرست‌ها و افراد یک رمز بگذارید. رمز فقط به‌صورت هش نمک‌دار روی همین گوشی ذخیره می‌شود.",
    "Individual lists and people have their own lock switch in their editors." to "فهرست‌ها و افراد، کلید قفل مخصوص خودشان را در ویرایشگرشان دارند.", "You'll need the PIN to get back to this screen" to "برای برگشتن به این صفحه به رمز نیاز دارید",
    "Data" to "داده‌ها", "Re-sort everything" to "مرتب‌سازی دوباره همه", "Re-sort everything?" to "همه دوباره مرتب شوند؟", "Re-sort" to "مرتب‌سازی دوباره", "Import messages again" to "وارد کردن دوباره پیام‌ها", "Reset AI memory" to "بازنشانی حافظه هوش مصنوعی",
    "Re-sorts every message with the current lists, rules and people. In the lighter modes only the newest messages are re-sorted automatically, so use this after big changes." to "همه پیام‌ها را با فهرست‌ها، قانون‌ها و افراد فعلی دوباره مرتب می‌کند. در حالت‌های سبک‌تر فقط جدیدترین پیام‌ها خودکار مرتب می‌شوند؛ پس از تغییرات بزرگ از این گزینه استفاده کنید.",
    "Messages you moved by hand, pinned, archived or deleted keep their place. It runs in the background and can take a while on a big inbox." to "پیام‌هایی که دستی منتقل، سنجاق، بایگانی یا حذف کرده‌اید سر جایشان می‌مانند. در پس‌زمینه اجرا می‌شود و در صندوق بزرگ ممکن است کمی طول بکشد.",
    "Permissions & privacy" to "مجوزها و حریم خصوصی", "Default SMS app" to "پیام‌رسان پیش‌فرض", "Required to read and receive messages" to "برای خواندن و دریافت پیام لازم است", "Active" to "فعال", "Notifications" to "اعلان‌ها",
    "Android 13+ asks at runtime" to "اندروید ۱۳ به بالا هنگام اجرا می‌پرسد", "Contacts (optional)" to "مخاطبین (اختیاری)", "Saved contacts count as approved senders; also lets you import people" to "مخاطبین ذخیره‌شده فرستنده تأییدشده حساب می‌شوند و امکان وارد کردن افراد را می‌دهند",
    "This build has no internet permission. Messages, rules and AI memory never leave your device." to "این نسخه مجوز اینترنت ندارد. پیام‌ها، قانون‌ها و حافظه هوش مصنوعی هرگز از دستگاه خارج نمی‌شوند.",
    "This build has internet access only for AI providers you configure and switch on. Messages are never sent anywhere else." to "این نسخه فقط برای سرویس‌دهنده‌های هوش مصنوعی که خودتان تنظیم و روشن کنید به اینترنت دسترسی دارد. پیام‌ها هرگز جای دیگری فرستاده نمی‌شوند.",
    // performance + AI
    "Performance mode" to "حالت عملکرد", "Very lite" to "بسیار سبک", "Lite" to "سبک", "Normal" to "معمولی", "Full" to "کامل", "Full mode may slow your phone" to "حالت کامل ممکن است گوشی را کند کند", "Use Full mode" to "استفاده از حالت کامل",
    "Full mode reviews many messages at once and may run while you use the phone. It can make the phone slower or warmer until it finishes. When nothing is left to sort, it goes back to sleep by itself. Use it only on a fast phone." to "حالت کامل پیام‌های زیادی را یکجا بررسی می‌کند و ممکن است هنگام استفاده از گوشی اجرا شود. تا پایان کار ممکن است گوشی کندتر یا گرم‌تر شود. وقتی چیزی برای مرتب‌سازی نماند خودش به خواب می‌رود. فقط روی گوشی سریع استفاده کنید.",
    "No AI at all and no background work. Rules, people and what you taught it still sort. Short lists, fewest animations. For very slow phones." to "بدون هوش مصنوعی و بدون کار پس‌زمینه. قانون‌ها، افراد و آموخته‌های شما همچنان مرتب می‌کنند. فهرست‌های کوتاه و کمترین انیمیشن. برای گوشی‌های بسیار کند.",
    "Built-in keyword AI only, small batches, only while the phone is idle. For slower phones." to "فقط هوش مصنوعی کلیدواژه‌ای داخلی، دسته‌های کوچک و فقط وقتی گوشی بیکار است. برای گوشی‌های کندتر.",
    "Keyword AI plus your on-device model or API when set up. Medium batches, mostly while idle." to "هوش مصنوعی کلیدواژه‌ای به‌علاوه مدل روی دستگاه یا API در صورت تنظیم. دسته‌های متوسط، بیشتر هنگام بیکاری.",
    "Biggest batches, may run any time. Can slow the phone while it works." to "بزرگ‌ترین دسته‌ها، ممکن است هر زمان اجرا شود. هنگام کار ممکن است گوشی را کند کند.",
    "Keeps the phone fast while you use it" to "گوشی را هنگام استفاده سریع نگه می‌دارد",
    "AI manager" to "مدیر هوش مصنوعی", "Run review now" to "اجرای بررسی همین حالا", "Scan with keywords now" to "اسکن با کلیدواژه‌ها", "Test engine" to "آزمایش موتور", "Engine" to "موتور", "How much it may do" to "چه کاری مجاز است",
    "Suggest" to "پیشنهاد", "Ask first" to "اول بپرس", "Automatic" to "خودکار", "Only while charging" to "فقط هنگام شارژ", "Only while the phone is idle" to "فقط وقتی گوشی بیکار است", "Learn from my corrections" to "از اصلاح‌های من یاد بگیر",
    "Reject sends the message to Junk" to "رد کردن، پیام را به هرزنامه می‌فرستد", "Nothing waiting for approval." to "چیزی در انتظار تأیید نیست.", "Built-in" to "داخلی", "Built-in keyword AI" to "هوش مصنوعی کلیدواژه‌ای داخلی",
    "On-device model" to "مدل روی دستگاه", "Import model file" to "وارد کردن فایل مدل", "Replace model" to "جایگزینی مدل", "Local server" to "سرور محلی", "Base URL" to "نشانی پایه", "Model name" to "نام مدل", "API" to "API",
    "Clear log" to "پاک کردن گزارش", "No requests yet." to "هنوز درخواستی نیست.", "AI log (what each model was sent)" to "گزارش هوش مصنوعی (آنچه برای هر مدل فرستاده شد)",
    "Redaction before anything is sent" to "حذف اطلاعات حساس پیش از ارسال", "Allow network AI" to "اجازه هوش مصنوعی شبکه‌ای",
    "Sleeping: nothing left to sort. It wakes only when a new, unsorted number writes to you." to "در خواب: چیزی برای مرتب‌سازی نمانده. فقط وقتی شماره جدید و مرتب‌نشده‌ای پیام بدهد بیدار می‌شود.",
    "AI is off in Very lite mode. Nothing runs in the background." to "هوش مصنوعی در حالت بسیار سبک خاموش است. هیچ کاری در پس‌زمینه اجرا نمی‌شود.",
    "A review is already running." to "یک بررسی در حال اجراست.",
    "The AI only looks at messages that are still unsorted and come from a number it has never seen. Anything you already sorted, or a rule or person matches, goes to its place without the AI." to "هوش مصنوعی فقط پیام‌های مرتب‌نشده از شماره‌های ناشناخته را بررسی می‌کند. هر چه خودتان مرتب کرده باشید یا قانون یا فردی با آن جور باشد، بدون هوش مصنوعی به جایش می‌رود.",
    // sorting + people
    "Sorting messages into Finance, OTPs, Bills, Personal and Junk" to "مرتب‌سازی پیام‌ها در مالی، کدها، قبض‌ها، شخصی و هرزنامه",
    "Your lists. Add, rename, reorder or delete any of them, including the defaults." to "فهرست‌های شما. هر کدام را اضافه، تغییر نام، جابه‌جا یا حذف کنید، حتی پیش‌فرض‌ها را.",
    "Restore default lists" to "بازگرداندن فهرست‌های پیش‌فرض", "Restore default rules" to "بازگرداندن قانون‌های پیش‌فرض", "List name" to "نام فهرست", "Quick keywords, comma separated (optional)" to "کلیدواژه‌های سریع، جداشده با ویرگول (اختیاری)",
    "Keywords, separated by commas" to "کلیدواژه‌ها، جداشده با ویرگول", "Keyword, sender ID or regex" to "کلیدواژه، شناسه فرستنده یا عبارت منظم", "Match on" to "تطبیق بر اساس", "Sender" to "فرستنده", "Message" to "پیام",
    "Put matches in" to "موارد منطبق را بگذار در", "Priority (higher wins)" to "اولویت (بالاتر برنده است)", "Never treat as junk" to "هرگز هرزنامه حساب نکن", "Matches" to "منطبق", "Doesn't match" to "منطبق نیست", "Test text (optional)" to "متن آزمایشی (اختیاری)",
    "Silence notifications" to "بی‌صدا کردن اعلان‌ها", "Silenced" to "بی‌صدا", "Lock with PIN" to "قفل با رمز", "Locked" to "قفل‌شده", "Pass Strict Sender Control" to "عبور از کنترل سخت‌گیرانه", "Show unseen in the New tab" to "نمایش نخوانده‌ها در زبانه جدید",
    "Hidden from main tabs, always inspectable" to "از زبانه‌های اصلی پنهان، همیشه قابل بررسی",
    "No one yet. Add people manually or import from your contacts." to "هنوز کسی نیست. افراد را دستی اضافه کنید یا از مخاطبین وارد کنید.",
    "People you know are approved senders, never junked, and can have their own list, notification style and PIN lock." to "افراد آشنا فرستنده تأییدشده‌اند، هرگز هرزنامه نمی‌شوند و می‌توانند فهرست، سبک اعلان و قفل رمز خودشان را داشته باشند.",
    "Numbers or sender IDs (one per line)" to "شماره‌ها یا شناسه فرستنده‌ها (هر خط یکی)", "Group" to "گروه", "Family" to "خانواده", "Friends" to "دوستان", "Work" to "کار", "VIP" to "ویژه", "Or type your own group" to "یا گروه خودتان را بنویسید",
    "File their messages in" to "پیام‌هایشان را بگذار در", "No change" to "بدون تغییر", "Note (optional)" to "یادداشت (اختیاری)", "Locked person" to "فرد قفل‌شده", "Their name and messages are masked until you unlock" to "نام و پیام‌هایشان تا باز کردن قفل پنهان است",
    "Every contact with a phone number becomes a person: an approved sender that is never junked. Numbers you already have are skipped. You can edit or delete any of them afterwards." to "هر مخاطب دارای شماره، یک فرد می‌شود: فرستنده تأییدشده‌ای که هرگز هرزنامه نمی‌شود. شماره‌هایی که از قبل دارید رد می‌شوند. بعداً می‌توانید هر کدام را ویرایش یا حذف کنید.",
    // onboarding + pin
    "Your messages, sorted on your phone" to "پیام‌های شما، مرتب‌شده روی گوشی خودتان", "Set as default SMS app" to "تنظیم به‌عنوان پیام‌رسان پیش‌فرض", "Default SMS app: done" to "پیام‌رسان پیش‌فرض: انجام شد",
    "What we use SMS access for" to "دسترسی پیامک را برای چه به کار می‌بریم", "Allow notifications (optional)" to "اجازه اعلان‌ها (اختیاری)", "Notifications: allowed" to "اعلان‌ها: مجاز", "Contacts: allowed" to "مخاطبین: مجاز",
    "Treat saved contacts as approved (optional)" to "مخاطبین ذخیره‌شده را تأییدشده حساب کن (اختیاری)",
    "To read and receive texts, this app needs to be your default SMS app. Everything is processed on this device. There is no internet permission, no account, and no analytics." to "برای خواندن و دریافت پیامک، این برنامه باید پیام‌رسان پیش‌فرض شما باشد. همه‌چیز روی همین دستگاه پردازش می‌شود. مجوز اینترنت، حساب کاربری و آمارگیری وجود ندارد.",
    "Without SMS access the app can't show or sort your messages. You can change this any time in Android settings." to "بدون دسترسی به پیامک، برنامه نمی‌تواند پیام‌هایتان را نشان دهد یا مرتب کند. هر زمان می‌توانید از تنظیمات اندروید تغییرش دهید.",
    "Enter PIN" to "رمز را وارد کنید", "Unlock" to "باز کردن قفل", "Unlock with your PIN to view" to "برای دیدن، با رمز قفل را باز کنید", "Tap to enter your PIN" to "برای وارد کردن رمز بزنید", "Current PIN" to "رمز فعلی",
    "Current PIN is wrong." to "رمز فعلی اشتباه است.", "New PIN (4 to 8 digits)" to "رمز جدید (۴ تا ۸ رقم)", "Repeat new PIN" to "تکرار رمز جدید", "Use 4 to 8 digits." to "۴ تا ۸ رقم استفاده کنید.", "The two PINs don't match." to "دو رمز یکسان نیستند.",
    "Set a PIN" to "تنظیم رمز", "Set a PIN in Settings first" to "ابتدا در تنظیمات یک رمز بگذارید", "Messages are masked until you unlock" to "پیام‌ها تا باز کردن قفل پنهان‌اند",
    "There is no recovery. If you forget the PIN, the only way back in is clearing the app's data, which erases the local message database." to "بازیابی وجود ندارد. اگر رمز را فراموش کنید، تنها راه، پاک کردن داده‌های برنامه است که پایگاه داده پیام‌های محلی را پاک می‌کند.",
    // misc labels
    "All unread messages. Long-press a tab to select all, pin all and more." to "همه پیام‌های نخوانده. برای انتخاب همه، سنجاق همه و موارد دیگر روی یک زبانه نگه دارید.",
    "Theme, language, text size, rows" to "پوسته، زبان، اندازه متن، ردیف‌ها", "Swipes, tapping, moving, trash" to "کشیدن، لمس، انتقال، سطل زباله", "Alerts, code popup, clipboard" to "اعلان‌ها، پنجره کد، کلیپ‌بورد",
    "Hold unknown senders back" to "نگه داشتن فرستنده‌های ناشناس", "Lock the app, screens and lists" to "قفل برنامه، صفحه‌ها و فهرست‌ها", "Re-sort, import, clean up" to "مرتب‌سازی دوباره، وارد کردن، پاک‌سازی", "What this app can access" to "برنامه به چه چیزهایی دسترسی دارد",
    "Show a contact's photo instead of the list icon" to "نمایش عکس مخاطب به‌جای نماد فهرست", "When an unsorted number writes twice or more, ask which list it belongs in" to "وقتی شماره مرتب‌نشده‌ای دو بار یا بیشتر پیام می‌دهد، بپرس به کدام فهرست تعلق دارد",
    "built-in offline keywords" to "کلیدواژه‌های آفلاین داخلی", "built-in offline keywords (this mode never loads a model)" to "کلیدواژه‌های آفلاین داخلی (این حالت هرگز مدلی بارگذاری نمی‌کند)", "on-device model" to "مدل روی دستگاه",
    "Diagnostics" to "عیب‌یابی", "If the app closed by itself, the reason is here" to "اگر برنامه خودش بسته شد، دلیلش اینجاست", "No crash recorded." to "خطایی ثبت نشده.", "Copy report" to "کپی گزارش", "Clear" to "پاک کردن", "Copied." to "کپی شد.",
    "Whole app" to "کل برنامه", "Lists & rules" to "فهرست‌ها و قانون‌ها", "File messages in a list…" to "گذاشتن پیام‌ها در یک فهرست…", "File in…" to "گذاشتن در…", "File people's messages" to "گذاشتن پیام‌های افراد",
    "Whose messages?" to "پیام‌های چه کسانی؟", "Everyone" to "همه", "Put them in" to "بگذار در", "File them" to "بگذار",
    "API key (optional for local)" to "کلید API (برای محلی اختیاری)", "API key (saved, type to replace)" to "کلید API (ذخیره شده، برای تغییر بنویسید)", "Custom" to "سفارشی", "Filter" to "فیلتر", 
    "Counts as approved in Strict Sender Control" to "در کنترل سخت‌گیرانه فرستنده، تأییدشده حساب می‌شود", "Creates a rule you can edit under Sorting" to "قانونی می‌سازد که در بخش مرتب‌سازی قابل ویرایش است", "Creates one editable rule" to "یک قانون قابل ویرایش می‌سازد",
    "Everything waits in Proposals." to "همه‌چیز در پیشنهادها منتظر می‌ماند.", "Fine-tune its behavior and keywords under Sorting." to "رفتار و کلیدواژه‌های آن را در بخش مرتب‌سازی تنظیم کنید.",
    "Highest priority wins. Yours start at 50; built-ins use 60 to 100, so raise yours to override them." to "اولویت بالاتر برنده است. قانون‌های شما از ۵۰ شروع می‌شوند و قانون‌های داخلی ۶۰ تا ۱۰۰ دارند؛ برای غلبه بر آن‌ها عدد خود را بالاتر ببرید.",
    "Keyword matching and your own corrections. Always offline, no setup." to "تطبیق کلیدواژه و اصلاح‌های خودتان. همیشه آفلاین، بدون نیاز به تنظیم.", "Master switch. Off means no request ever leaves this phone." to "کلید اصلی. خاموش یعنی هیچ درخواستی از این گوشی خارج نمی‌شود.",
    "Model imported." to "مدل وارد شد.", "Move down" to "پایین بردن", "Move up" to "بالا بردن", "Off: reject only clears the proposal" to "خاموش: رد کردن فقط پیشنهاد را پاک می‌کند", "Offline suggestions on arrival" to "پیشنهاد آفلاین هنگام دریافت پیام",
    "PIN" to "رمز", "Priority override" to "اولویت‌دهی", "Same as Suggest, with an Approve all button." to "مثل «پیشنهاد» با دکمه تأیید همه.", "Same log, lower prominence" to "همان گزارش، با اهمیت کمتر", "Stored only in the local database" to "فقط در پایگاه داده محلی ذخیره می‌شود",
    "Unknown senders still reach the main inbox" to "فرستنده‌های ناشناس همچنان به صندوق اصلی می‌رسند", "You need at least one list." to "دست‌کم یک فهرست لازم است.", "(deleted list)" to "(فهرست حذف‌شده)",
    "Read-only mode (no default role)" to "حالت فقط‌خواندنی (بدون نقش پیش‌فرض)", "This build can also run read-only (no default role); sideload/F-Droid only." to "این نسخه می‌تواند فقط‌خواندنی (بدون نقش پیش‌فرض) هم اجرا شود؛ فقط برای نصب مستقیم/F-Droid.",
    "This build has no internet permission, so API providers are unavailable by design. Everything above runs on your phone." to "این نسخه مجوز اینترنت ندارد، پس سرویس‌دهنده‌های API عمداً در دسترس نیستند. همه موارد بالا روی گوشی شما اجرا می‌شوند.",
    "No model imported yet. Small ones (about 0.5 to 1 GB) are plenty for sorting SMS." to "هنوز مدلی وارد نشده. مدل‌های کوچک (حدود ۰٫۵ تا ۱ گیگابایت) برای مرتب‌سازی پیامک کافی‌اند.",
    "Always removed: links, emails, phone numbers. Never sent at all: texts from phone numbers, people you know, locked lists or people, and anything with a code." to "همیشه حذف می‌شود: پیوندها، ایمیل‌ها، شماره‌های تلفن. هرگز فرستاده نمی‌شود: پیامک شماره‌های تلفن، افراد آشنا، فهرست‌ها یا افراد قفل‌شده و هر چیزی که کد دارد.",
    "Any OpenAI-compatible chat endpoint: a free-tier cloud API, or a server on this phone or your network (Ollama, llama.cpp, the LiteRT-LM CLI server)." to "هر نقطه اتصال گفتگوی سازگار با OpenAI: یک API ابری رایگان، یا سروری روی همین گوشی یا شبکه شما (Ollama، llama.cpp، سرور LiteRT-LM).",
    "Free tiers often let the provider keep or train on what you send. Only redacted text goes out, but read their terms first." to "طرح‌های رایگان اغلب به سرویس‌دهنده اجازه می‌دهند آنچه می‌فرستید را نگه دارد یا برای آموزش به کار ببرد. فقط متن پاک‌سازی‌شده فرستاده می‌شود، اما ابتدا شرایطشان را بخوانید.",
    "Moving a message into one of your lists is applied automatically above the confidence below. New lists, rules and approvals always wait for you." to "انتقال پیام به یکی از فهرست‌های شما بالاتر از اطمینان زیر خودکار اعمال می‌شود. فهرست‌ها، قانون‌ها و تأییدهای جدید همیشه منتظر شما می‌مانند.",
    "It can only suggest one of four things: move a message to one of your lists, propose a new list, propose a rule, or approve a sender. It can't send, reply, forward or delete." to "فقط می‌تواند یکی از چهار کار را پیشنهاد کند: انتقال پیام به یکی از فهرست‌ها، فهرست جدید، قانون جدید یا تأیید فرستنده. نمی‌تواند ارسال، پاسخ، هدایت یا حذف کند.",
    "Runs a model file on this phone with Google's LiteRT-LM, the engine behind the Google AI Edge Gallery app. Edge Gallery itself doesn't expose an API to other apps, so you import the same kind of .litertlm file (for example a small Gemma model from the LiteRT Community on Hugging Face). Nothing is sent anywhere." to "یک فایل مدل را روی همین گوشی با LiteRT-LM گوگل اجرا می‌کند. خود Edge Gallery به برنامه‌های دیگر API نمی‌دهد، پس همان نوع فایل .litertlm را وارد می‌کنید (مثلاً یک مدل کوچک Gemma). هیچ چیزی به جایی فرستاده نمی‌شود.",
    "Pick a free model from the provider's own list" to "یک مدل رایگان از فهرست خود سرویس‌دهنده انتخاب کنید",
    "People, contacts, allow-rules and approved senders surface normally; others wait in Pending. Lists marked \"Pass Strict\" (OTPs by default) always get through." to "افراد، مخاطبین، قانون‌های اجازه و فرستنده‌های تأییدشده عادی نمایش داده می‌شوند؛ بقیه در «در انتظار» می‌مانند. فهرست‌های دارای «عبور از کنترل» (به‌طور پیش‌فرض کدها) همیشه رد می‌شوند.",
    "• Sorting messages into Finance, OTPs, Bills, Personal and Junk\n• Copying one-time codes with a tap\n• Filtering unknown senders if you turn on Strict Sender Control\n• Nothing else. Messages are never uploaded or shared." to "• مرتب‌سازی پیام‌ها در مالی، کدها، قبض‌ها، شخصی و هرزنامه\n• کپی کد یک‌بارمصرف با یک لمس\n• فیلتر فرستنده‌های ناشناس در صورت روشن کردن کنترل سخت‌گیرانه\n• هیچ کار دیگری. پیام‌ها هرگز بارگذاری یا به اشتراک گذاشته نمی‌شوند.",
    "Pinned messages" to "پیام‌های سنجاق‌شده", "Verification" to "تأیید", "Pin all in this tab" to "سنجاق همه در این زبانه", "Unpin all in this tab" to "برداشتن سنجاق همه", "Mark all read" to "علامت خوانده برای همه",
    "Select everything" to "انتخاب همه", "Where should these go?" to "اینها کجا بروند؟", "Not now" to "الان نه", "Show" to "نمایش", "Ask where repeated messages go" to "بپرس پیام‌های تکراری کجا بروند",
    "Contact photos" to "عکس مخاطبین", "Search" to "جستجو", "All" to "همه", "Bubbles" to "حباب‌ها",
)
