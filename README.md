# OpenMessages

<div dir="rtl">

یک اپ پیامک (SMS/MMS) متن‌باز و رایگان برای اندروید با ظاهر و قابلیت‌های بسیار نزدیک به اپ Messages آیفون (iOS).

کاملاً رایگان، بدون تبلیغ، بدون ردیابی و بدون نیاز به اینترنت (به‌جز ارسال عکس). فقط با APIهای خود اندروید نوشته شده و هیچ کتابخانه جانبی ندارد.

## دانلود

آخرین نسخه (APK): [OpenMessages-2.1.apk](apk/OpenMessages-2.1.apk) — یا از بخش [Releases](https://github.com/moh3n74/Open-Messages/releases).

### بررسی صحت فایل (SHA-256)

- هش فایل `OpenMessages-2.1.apk`:
```
7d610ce7452f36315e4977db3d1bf3dc8cfcb96e92564df05928e2e3b794bd7c
```
- اثرانگشت گواهی امضا (Signing certificate SHA-256):
```
43fc07158a808f5e78fa59f9b817bbe4ddb7a447fd758c12009ebc60bb229316
```

بررسی در کامپیوتر: `sha256sum OpenMessages-2.1.apk` (ویندوز: `certutil -hashfile OpenMessages-2.1.apk SHA256`)

## نصب

1. فایل APK را روی گوشی دانلود کنید و باز کنید. اگر اندروید پرسید، اجازه «نصب از منابع ناشناس» را برای مرورگر یا فایل‌منیجر بدهید.
2. اپ را باز کنید و در صفحه خوش‌آمد، دکمه **«تنظیم به‌عنوان اپ پیامک پیش‌فرض»** را بزنید. در اندروید ۱۰ به بالا فقط اپ پیش‌فرض اجازه خواندن و ارسال پیامک دارد.
3. دسترسی‌های **مخاطبین**، **تلفن** (برای دو سیم‌کارت) و **اعلان‌ها** را بدهید.
4. برای ارسال عکس (MMS) دیتای موبایل باید روشن باشد.

برای برگشت به اپ قبلی، کافی است در تنظیمات اندروید ← برنامه‌های پیش‌فرض ← پیامک، اپ دیگری را انتخاب کنید. پیام‌ها روی گوشی می‌مانند و پاک نمی‌شوند.

## قابلیت‌ها

- حباب‌های پیام به سبک iOS (سبز یا آبی) با گروه‌بندی و سرتیتر زمان
- سنجاق کردن گفتگوها، سوایپ برای حذف/بی‌صدا/خوانده‌شده
- فیلترها: همه، مخاطبین، ناشناس، نخوانده، هرزنامه، حذف‌شده‌های اخیر (۳۰ روز)
- جستجو در متن همه پیام‌ها
- واکنش‌ها (Tapback) سازگار با آیفون، پاسخ نقل‌قول‌شده
- ارسال زمان‌دار، ارسال و دریافت عکس (MMS) و پیام گروهی
- دو سیم‌کارت، گزارش تحویل، تلاش مجدد برای پیام ناموفق
- پاسخ سریع از اعلان و کپی خودکار کد تأیید (پشتیبانی از ارقام فارسی)
- تشخیص پیامک‌های تبلیغاتی، مسدود کردن شماره
- حالت تاریک، رابط کاملاً فارسی، تقویم شمسی، راست‌چین
- بازشدن فوری لیست پیام‌ها

## محدودیت‌ها

- RCS (نشانگر در حال تایپ، رسید خواندن) و سرویس‌های اختصاصی اپل/شیائومی/گوگل از طریق پیامک ممکن نیست.
- ارسال ویدیو و صدا از طریق MMS پشتیبانی نمی‌شود (فقط متن و عکس).
- MMS به تنظیمات APN اپراتور بستگی دارد.

## ساخت از سورس

بخش Build در پایین (انگلیسی) را ببینید. برای امضا، کلید خودتان را بسازید و رمز آن را در متغیر محیطی `KS_PASS` قرار دهید.

## حمایت مالی

اگر این اپ به کارتان آمد، می‌توانید از توسعه آن حمایت کنید:

**Gram (شبکه TON):**

```
UQBYE02U0KF3KNbu17oltrV4LnUt6yq4H4k1UJP6W8VH3TDo
```

**Tron (TRX یا USDT روی شبکه TRC20):**

```
TYzxayq1kgNXs3v9tBUd9oHAtX2eAyFCVH
```

قبل از ارسال، شبکه را دوباره بررسی کنید.

## مجوز

MIT — آزاد برای استفاده، تغییر و انتشار.

</div>

---

## English

A free, open-source SMS/MMS app for Android that looks and works like Apple's iOS Messages. Free, no ads, no tracking. Pure Java, Android framework APIs only.

**Download:** [OpenMessages-2.1.apk](apk/OpenMessages-2.1.apk) or see [Releases](https://github.com/moh3n74/Open-Messages/releases). On first launch, set it as the default SMS app (required by Android 10+ to send and read SMS).

**SHA-256 of `OpenMessages-2.1.apk`:** `7d610ce7452f36315e4977db3d1bf3dc8cfcb96e92564df05928e2e3b794bd7c`  
**Signing certificate SHA-256:** `43fc07158a808f5e78fa59f9b817bbe4ddb7a447fd758c12009ebc60bb229316`

**Donate:** Gram (TON) `UQBYE02U0KF3KNbu17oltrV4LnUt6yq4H4k1UJP6W8VH3TDo` · Tron (TRX / USDT-TRC20) `TYzxayq1kgNXs3v9tBUd9oHAtX2eAyFCVH`

Open-source (MIT) SMS/MMS app for Android, modelled closely on Apple's iOS Messages, within what SMS/MMS on Android allows.
Pure Java, Android framework APIs only (no AndroidX, no third-party libraries). minSdk 23, targetSdk 34. UI in English and Persian (فارسی), with RTL layouts and the Persian (Jalali) calendar when the phone is set to Persian.

## First run (important)
Android 10+ only lets the **default SMS app** read, send and receive SMS. On first launch OpenMessages shows a welcome screen:
1. Tap **Set as Default SMS App** and confirm in the system dialog. This grants the SMS permissions.
2. Allow **Contacts** (names, photos, autocomplete), **Phone** (both SIM cards) and **Notifications**.
While it is not the default app, a blue banner appears and sending is blocked with an explanation.

## Features
**Conversation list**
- Large "Messages" title, search across all message text (SMS + MMS), with matching conversations and matching messages (tap a result to jump to that message)
- Pinned conversations as large circular avatars at the top (Pin / Unpin)
- Contact photos, or gray-gradient avatars with initials or a silhouette; group avatars
- Blue unread dot, red "Draft" per conversation, bell-slash icon for Hide Alerts
- Swipe left: Hide Alerts, Delete (asks first). Swipe right: Read / Unread. A full swipe triggers the action
- Long press: Pin, Hide Alerts, Mark Read/Unread, Report Junk / Not Junk, Block, Delete
- Edit → Select Messages (multi-select Read / Delete), Recently Deleted, Settings
- Filters: All Messages, Known Senders, Unknown Senders, Unread Messages, Junk, Recently Deleted

**Conversation**
- iOS bubbles with tails: green for sent (SMS), gray for received. Consecutive messages are grouped, with centered time headers
- Swipe left to show the time of every message
- Loads the latest 200 messages, then more as you scroll up
- Links, phone numbers and emails are tappable. Messages that are only 1–3 emoji show large
- Header with contact photo and full name/number (bidi-isolated so numbers show correctly in RTL). Tap it for Details
- Status under the last sent message: Sending… / Sent / Delivered. Red "Not Delivered" with (!) to tap and try again
- One-time codes (code/OTP/password/کد/رمز/رمز پویا…) get a "Copy 123456" chip
- Group MMS shows the sender's name above their messages

**Message actions (long press)**
- Tapback row ❤️ 👍 👎 😂 ‼️ ❓, sent as iOS-compatible text ("Loved “…”", "Liked “…”", "Removed a heart from “…”"…)
- Incoming iOS and Google Messages reactions ("Loved “…”", "Reacted 😂 to “…”") show as badges on the bubble they refer to, not as separate messages
- Reply (quoted preview above the field; the quote is kept on this phone only, because SMS has no threads), Copy, Copy code, Forward, Delete, More… (multi-select Delete / Forward), Try Again

**Composer**
- "+" for Photo Library or Camera, a rounded "Text Message" field and a green send arrow
- SMS segment counter for long texts, optional Subject field (sent as MMS)
- Long-press send for **Send Later**: pick a date and time. Scheduled messages show in the conversation as dashed bubbles (tap for Send Now / Delete). Uses exact alarms when allowed and is re-armed after a reboot
- New Message: "To:" with contact autocomplete, several recipients as chips, and a contact picker

**MMS**
- Shows existing MMS (text + pictures) mixed into the timeline. Tap a picture to view, share or save it
- Receives MMS: WAP push → system MMS service download → own PDU parser → saved to the system message store → notification. Delivery is confirmed to the carrier (m-notifyresp-ind)
- Sends picture MMS (compressed to about 300 KB) and group MMS through `SmsManager.sendMultimediaMessage`, with its own PDU encoder (m-send-req, SMIL)
- MMS that another app left undownloaded can be downloaded by tapping them

**Notifications**
- Conversation-style notifications with the sender's name and photo, inline Reply, Mark as Read, and "Copy 123456" for one-time codes
- No notification for muted conversations, junk, or the conversation that is already open. Unknown senders are silenced when Filter Unknown Senders is on

**Junk and blocking**
- Report Junk / Not Junk, a Junk folder, and blocking through the system block list (view and unblock in Settings → Blocked Contacts)
- Optional automatic junk for unknown Iranian ad lines (1000…, 2000…, 3000…, 5000…, 9000…)

**Dual SIM**
- A SIM chip above the composer, remembered per conversation. Small "SIM 1/2" labels on messages when two SIMs are active

**Settings** (iOS grouped style)
- Default SMS app status, Blocked Contacts, Recently Deleted, Group Messaging, Delivery Reports, Show Subject Field, Character Count, Filter Unknown Senders, Filter Ad Lines to Junk, Keep Messages (Forever / 1 Year / 30 Days), Delete verification codes after use

**Recently Deleted**: deleted messages and conversations are kept in the app's own database (pictures included) for 30 days, with Recover / Delete Permanently.

**Look and speed**: iOS light and dark colors (follows the system dark mode), RTL-safe layouts. All provider and contact queries run off the main thread, with debounced change observers, recycled rows and a contact/photo cache.

## Not possible over SMS (intentionally not imitated)
iMessage blue bubbles, edit/unsend, typing indicators, read receipts, screen/bubble effects, FaceTime, satellite messaging.

## Known limitations
- MMS depends on mobile data being on, and on the carrier's MMS settings (APN). It was written to the OMA MMS 1.2 spec but could not be tested on a real network from the build machine.
- Replies are only shown as quotes on your phone. The other person receives plain text.
- Video/audio MMS attachments are not shown (only pictures and text).

## Build
`./build.sh` (aapt2 + javac + d8 + apksigner, no Gradle; it signs with `release.jks` so it installs over 1.x). Gradle files are included for Android Studio.
