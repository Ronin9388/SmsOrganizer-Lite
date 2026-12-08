package app.smsorganizer.ui

/** Extra Persian strings and patterns (kept apart from I18n.kt so both stay readable). */
internal val faMore: Map<String, String> = mapOf(
    // notification buttons
    "From deleted messages" to "از پیام‌های پاک‌شده",
    "Junk this sender and stop notifications" to "فرستنده به هرزنامه برود و اعلان‌هایش قطع شود",
    "Moved everything from this sender to Junk. No more notifications from it." to "همه پیام‌های این فرستنده به هرزنامه رفت. دیگر اعلانی از آن نمی‌آید.",
    "Every message from this sender moves to Junk, new ones go there too, and no more notifications from it. You can undo it by moving them back or deleting the \"Always\" rule." to "همه پیام‌های این فرستنده به هرزنامه می‌رود، پیام‌های تازه هم همان‌جا می‌روند و دیگر اعلانی نمی‌آید. با برگرداندن پیام‌ها یا حذف قانون «همیشه» می‌توانید آن را لغو کنید.",
    "Mark as read" to "خوانده شده", "Mark as unread" to "خوانده نشده", "Move to Junk" to "ارسال به هرزنامه", "Move conversation to…" to "انتقال گفتگو به…", "Move conversation to" to "انتقال گفتگو به",
    "Move tabs with unread messages to the front" to "جابه‌جایی تب‌های دارای پیام خوانده‌نشده به جلو",
    "Lists with unread messages jump forward; Junk, Archive and Pending always stay last. Long-press a tab to lock its position." to "فهرست‌های دارای پیام خوانده‌نشده به جلو می‌آیند؛ هرزنامه، بایگانی و در انتظار همیشه آخر می‌مانند. برای قفل کردن جایگاه، روی تب نگه دارید.",
    "Lock tab position" to "قفل کردن جایگاه تب", "Unlock tab position" to "باز کردن قفل جایگاه تب", "Search settings" to "جستجو در تنظیمات",
    "Mute notifications" to "قطع اعلان", "Unmute notifications" to "وصل اعلان", "Delete conversation" to "حذف گفتگو", "Copy all text" to "کپی کل متن",
    "Long-press the text to select part of it." to "برای انتخاب بخشی از متن، آن را نگه دارید.", "Every conversation with the same sender number moves too." to "همه گفتگوهای این سرشماره هم منتقل می‌شوند.", "Move to OTP" to "ارسال به کدهای یک‌بارمصرف", "Move to People" to "ارسال به مخاطبان",
    "There is no Junk list. Create one under Sorting." to "فهرست هرزنامه وجود ندارد. آن را در «مرتب‌سازی» بسازید.",
    "Can't set it as default?" to "نمی‌توانید آن را پیش‌فرض کنید؟",
    "On some phones (Samsung, Xiaomi, Android 13 and later) an app installed from an APK is restricted. Open the app settings, tap the three dots at the top right, choose \"Allow restricted settings\", then come back and tap \"Set as default SMS app\". If the phone has Auto Blocker, turn it off while installing." to "در برخی گوشی‌ها (سامسونگ، شیائومی، اندروید ۱۳ به بعد) برنامه‌ای که با فایل APK نصب شده محدود است. تنظیمات برنامه را باز کنید، سه نقطهٔ بالا سمت راست را بزنید، «Allow restricted settings» (اجازه به تنظیمات محدودشده) را انتخاب کنید، برگردید و «تنظیم به‌عنوان برنامهٔ پیش‌فرض پیامک» را بزنید. اگر گوشی «Auto Blocker» دارد، هنگام نصب آن را خاموش کنید.",
    "Open app settings" to "باز کردن تنظیمات برنامه", "Help" to "راهنما",
    // AI screen
    "Gemini (free tier)" to "Gemini (طرح رایگان)", "Groq (free tier)" to "Groq (طرح رایگان)", "OpenRouter (:free models)" to "OpenRouter (مدل‌های رایگان)",
    "Strict: no digits" to "سخت‌گیرانه: بدون رقم", "Light: 4+ digit runs" to "سبک: رشته‌های ۴ رقمی و بیشتر",
    "built-in offline keywords (this mode never loads a model)" to "کلیدواژه‌های آفلاین داخلی (این حالت هرگز مدلی بارگذاری نمی‌کند)",
    "on-device model" to "مدل روی دستگاه", "API" to "API", "built-in offline keywords" to "کلیدواژه‌های آفلاین داخلی",
    " · left device" to " · از دستگاه خارج شد", " · stayed on device" to " · روی دستگاه ماند",
    "They are reviewed while the phone is idle." to "وقتی گوشی بیکار باشد بررسی می‌شوند.", "They are reviewed in the background." to "در پس‌زمینه بررسی می‌شوند.",
    "Learn from my moves" to "یادگیری از کارهای من", "Learning" to "یادگیری",
    "The app watches where you move messages and starts sorting the same way. It needs a few examples per list." to "برنامه می‌بیند پیام‌ها را کجا می‌برید و همان‌طور مرتب می‌کند. برای هر فهرست چند نمونه لازم است.",
    "Sort automatically from what I taught it" to "مرتب‌سازی خودکار بر اساس آموخته‌ها",
    "Confidence needed" to "اطمینان لازم", "Forget what it learned" to "فراموش کردن آموخته‌ها", "Learned from" to "یادگرفته از",
    // sorting screen
    "mark read" to "خوانده‌شده", "silent" to "بی‌صدا", "not in New" to "بدون «جدید»", "passes Strict" to "عبور از کنترل", "normal tab" to "زبانه عادی",
    "never junk" to "هرگز هرزنامه", "allow sender" to "اجازه فرستنده", "no action" to "بدون اقدام",
    "keywords" to "کلیدواژه", "starts with" to "شروع با", "contains" to "شامل", "ends with" to "پایان با", "equals" to "برابر با", "regex" to "عبارت منظم",
    "sender" to "فرستنده", "body" to "متن پیام", "Sender number" to "شماره فرستنده", "Message text" to "متن پیام", "Match on" to "تطبیق روی",
    "Keywords" to "کلیدواژه‌ها", "Starts with" to "شروع با", "Contains" to "شامل", "Ends with" to "پایان با", "Equals" to "برابر با", "Regex" to "عبارت منظم",
    "Separate words with commas. Any one is enough." to "کلمات را با ویرگول جدا کنید. یکی‌شان کافی است.",
    "Number starts with, for example 0098 or 3000" to "شماره با این شروع شود، مثلاً 0098 یا 3000",
    "Number contains, for example 0000" to "شماره این را داشته باشد، مثلاً 0000",
    "Persian and English digits both work." to "ارقام فارسی و انگلیسی هر دو کار می‌کنند.",
    "Persian and English wording both work." to "عبارت فارسی و انگلیسی هر دو کار می‌کنند.",
    // misc
    "Personal" to "شخصی", "People" to "مخاطبان", "Learned" to "آموخته", "Taught" to "آموخته‌شده",
    "Accent color" to "رنگ تأکیدی", "Background color" to "رنگ پس‌زمینه", "Shadow" to "سایه", "None" to "هیچ", "Soft" to "ملایم", "Medium" to "متوسط", "Deep" to "عمیق", "Default" to "پیش‌فرض",
    "Pattern" to "الگو", "Send to" to "ارسال به",
    "Changing the AI mode" to "تغییر حالت هوشمند", "Changing the AI schedule" to "تغییر زمان‌بندی هوشمند", "AI review" to "بررسی هوشمند", "Engine test" to "آزمایش موتور",
    "Too many attempts." to "تلاش‌های زیاد.",
)

internal val morePatterns: List<Pair<Regex, (MatchResult) -> String>> = listOf(
    Regex("""Wrong PIN\. (\d+) more tries before a delay\.""") to { m -> "رمز اشتباه است. ${m.groupValues[1]} تلاش دیگر تا شروع تأخیر." },
    Regex("""Too many attempts\. Try again in (\d+)s\.""") to { m -> "تلاش‌های زیاد. ${m.groupValues[1]} ثانیه دیگر دوباره امتحان کنید." },
    Regex("""(.+) is locked""") to { m -> "${tr(m.groupValues[1])} قفل است" },
    Regex("""(.+) \(built-in\)""") to { m -> "${m.groupValues[1]} (داخلی)" },
    Regex("""Move (.+) → (.+)""") to { m -> "انتقال ${tr(m.groupValues[1])} ← ${tr(m.groupValues[2])}" },
    Regex("""New list "(.+)" for (.+)""") to { m -> "فهرست تازه «${m.groupValues[1]}» برای ${m.groupValues[2]}" },
    Regex("""Sent: (.*)""") to { m -> "فرستاده‌شده: ${m.groupValues[1]}" },
    Regex("""Got: (.*)""") to { m -> "دریافت‌شده: ${m.groupValues[1]}" },
    Regex("""(.+) mode never loads a model or calls an API\. Switch to Normal or Full above to use these\.""") to { m -> "حالت ${tr(m.groupValues[1])} هرگز مدلی بارگذاری نمی‌کند و API صدا نمی‌زند. برای استفاده، بالا روی «عادی» یا «کامل» بزنید." },
    Regex("""This phone: (.+)""") to { m -> "این گوشی: ${m.groupValues[1]}" },
    Regex("""Recommended for it: (.+)""") to { m -> "پیشنهاد برای آن: ${tr(m.groupValues[1])}" },
    Regex("""Use the recommended mode \((.+)\)""") to { m -> "استفاده از حالت پیشنهادی (${tr(m.groupValues[1])})" },
    Regex("""Code copied\. It clears from the clipboard in (\d+) seconds\.""") to { m -> "کد کپی شد. ${m.groupValues[1]} ثانیه دیگر از کلیپ‌بورد پاک می‌شود." },
    Regex("""(\d+) messages? will be erased from this app and, when this is your default SMS app, from the phone\. This can't be undone\.""") to { m -> "${m.groupValues[1]} پیام از این برنامه و، اگر پیامک پیش‌فرض شماست، از گوشی پاک می‌شود. این کار برگشت‌پذیر نیست." },
    Regex("""(\d+) message\(s\) will move to Personal\. Rules that file into this list are removed\. Messages themselves are never deleted\.""") to { m -> "${m.groupValues[1]} پیام به «شخصی» می‌رود. قانون‌هایی که در این فهرست می‌گذارند حذف می‌شوند. خود پیام‌ها هرگز پاک نمی‌شوند." },
    Regex("""Its messages will move to Personal\. Rules that file into this list are removed\. Messages themselves are never deleted\.""") to { _ -> "پیام‌های آن به «شخصی» می‌روند. قانون‌هایی که در این فهرست می‌گذارند حذف می‌شوند. خود پیام‌ها هرگز پاک نمی‌شوند." },
    Regex("""Added (\d+) to People\.""") to { m -> "${m.groupValues[1]} پیام به مخاطبان اضافه شد." },
    Regex("""(.+) failed: (.*)""") to { m -> "${tr(m.groupValues[1])} ناموفق بود: ${m.groupValues[2]}" },
    Regex("""Model imported \((\d+) MB\)\. Tap Test to check it\.""") to { m -> "مدل وارد شد (${m.groupValues[1]} مگابایت). برای بررسی «آزمایش» را بزنید." },
    Regex("""AI: (.+)\? (\d+)%""") to { m -> "هوشمند: ${m.groupValues[1]}؟ ${m.groupValues[2]}٪" },
    Regex("""Copy (\S+)""") to { m -> "کپی ${m.groupValues[1]}" },
    Regex("""(sender|body) (keywords|starts with|contains|ends with|equals|regex) "(.*)" · (.*) · p(\d+)""") to { m ->
        val act = m.groupValues[4].split(" · ").joinToString(" · ") { tr(it) }
        "${tr(m.groupValues[1])} ${tr(m.groupValues[2])} «${m.groupValues[3]}» · $act · اولویت ${m.groupValues[5]}"
    },
    Regex("""→ (.+)""") to { m -> "← ${tr(m.groupValues[1])}" },
    Regex("""Confidence needed: (\d+)%""") to { m -> "اطمینان لازم: ${m.groupValues[1]}٪" },
    Regex("""Learned from (\d+) of your moves""") to { m -> "یادگرفته از ${m.groupValues[1]} جابه‌جایی شما" },
)
