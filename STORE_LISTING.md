# AETHER — Google Play store listing draft (current app version 1.19.7, versionCode 30)

Draft for Yasin to copy into Play Console. Keep it truthful: do not add claims
that AETHER does not do. Every feature below exists in versions 1.0 to 1.19.7; version numbers in older notes are historical.

## App name

- English: **AETHER — Personal AI Assistant**
- Bangla: **AETHER — ব্যক্তিগত AI সহকারী**

Package: `com.yasin.assistant` · Category: Tools (or Productivity) ·
Version: 1.19.7 (versionCode 30)

## Short description (80 characters or less)

- English (60 chars): `Personal AI assistant that talks and helps with phone tasks.`
- Bangla (53 chars): `বাংলায় কথা বলা আর ফোনের কাজ করা ব্যক্তিগত AI সহকারী।`

Back-up English option (66 chars): `Private AI assistant: chat by voice, automate tasks, build a site.`

## Full description — English

AETHER is a personal AI assistant for your Android phone. You bring your own
AI key (free OpenRouter models, OpenAI, Anthropic Claude or a custom
OpenAI-compatible provider) and talk to it in Bangla, English or eight more
languages. It answers, and it can do things on your phone when you say yes on
the confirmation card.

**Talk and chat**
- Chat in Bangla, English, Hindi, Urdu, Arabic, Spanish, French, Indonesian,
  Chinese and Russian.
- Voice input, spoken replies, hands-free live call and a "Hey AETHER" style
  wake word with your own voice print (approximate pitch match).
- Four personas and custom instructions.

**Help on the phone, with your permission**
- Open apps, read the screen, tap, type, scroll, open settings and the web.
- Set alarms and reminders, send SMS, make calls, compose emails and WhatsApp
  messages, open ride apps.
- Camera questions (`look_camera`), video analysis with frames, and screen
  watch with an explicit consent switch (Android 11+).
- A floating button, a glowing edge while it works, and a confirmation card
  before every action.

**Agents and team**
- Built-in agents: Marketer, Coder, Web Builder and more. Build your own
  agents.
- Agents work in chat, in live calls and together as a team. They learn simple
  lessons you approve, and can suggest instruction changes.
- Scheduled agents and proactive check-ins.

**Business tools**
- Client list with follow-up reminders and ready draft messages.
- Invoices as HTML files, payment details you store yourself.
- Daily report of what AETHER did. Backup and restore as one JSON file in
  Downloads/AETHER.

**Video and social**
- Video analysis: summary and key frames. Download direct video links; honest
  errors when a site blocks it.
- Draft comments and replies, and guided upload to TikTok, YouTube, Facebook
  and Instagram through accessibility. Nothing is posted or liked without your
  confirmation.

**Websites and providers**
- Build and preview a small website in Downloads/AETHER/websites/<name>/ from
  the phone. Hosting (GitHub Pages, Netlify) needs your own account.
- OpenAI (ChatGPT) and Anthropic (Claude) API support, plus a Chrome helper
  that asks ChatGPT or Claude in your logged-in browser when you have no key.

**Calls and Termux (honest limits)**
- Announce the caller by voice, optional automatic SMS after a missed call
  (off by default), and call notes.
- AETHER cannot answer calls or talk inside a call: Android blocks apps from
  speaking into call audio.
- It does not clone voices. Real cloning needs your own ElevenLabs account.
- Optional Termux commands, off by default, always shown on the confirmation
  card first.

**Privacy**
- No ads, no analytics, no tracking, no AETHER account or server.
- Chats, agents, clients and settings stay on the phone. Messages go only to
  the AI provider you choose. Backups go to Downloads/AETHER only when you
  make one.
- No password fields, no banking or payment apps.
- Light on memory: about 1.5 MB download, made for modest phones.

Requires Android 8.0 or newer. Some tools need Android 10 or 11 and extra
permissions you grant yourself. API usage costs are set by your provider (free
models exist on OpenRouter). Full policy: PRIVACY.md.

## Full description — বাংলা

AETHER আপনার Android ফোনের জন্য একটি ব্যক্তিগত AI সহকারী। আপনি নিজের AI কী
দেন (OpenRouter-এর ফ্রি মডেল, OpenAI, Anthropic Claude বা কাস্টম
OpenAI-সামঞ্জস্যপূর্ণ প্রোভাইডার), তারপর বাংলা, ইংরেজি বা আরও আট ভাষায় কথা
বলুন। এটি উত্তর দেয়, আর নিশ্চিতকরণ কার্ডে আপনি "হ্যাঁ" বললে ফোনের কাজও করে।

**কথা বলা আর চ্যাট**
- বাংলা, ইংরেজি, হিন্দি, উর্দু, আরবি, স্প্যানিশ, ফ্রেঞ্চ, ইন্দোনেশিয়ান, চীনা
  আর রুশ ভাষায় চ্যাট।
- গলার লেখা, গলায় উত্তর, হাত ছাড়া লাইভ কল আর নিজের কণ্ঠস্বরের গড় পিচ দিয়ে
  নাম ধরে ডাকার সুবিধা (আনুমানিক মিল)।
- চারটি পার্সোনা আর নিজের নির্দেশনা।

**আপনার অনুমতিতে ফোনের কাজ**
- অ্যাপ খোলা, স্ক্রিন পড়া, ট্যাপ, টাইপ, স্ক্রল, সেটিংস আর ওয়েব খোলা।
- অ্যালার্ম আর রিমাইন্ডার, SMS, কল, ইমেইল আর WhatsApp মেসেজ লেখা, রাইড অ্যাপ
  খোলা।
- ক্যামেরা দিয়ে প্রশ্ন (`look_camera`), ফ্রেম দিয়ে ভিডিও বিশ্লেষণ, আর আলাদা
  সম্মতি সুইচ দিয়ে স্ক্রিন ওয়াচ (Android 11+)।
- ফ্লোটিং বাটন, কাজের সময় এজ প্লো, আর প্রতিটি কাজের আগে নিশ্চিতকরণ কার্ড।

**এজেন্ট আর টিম**
- বিল্ট-ইন এজেন্ট: Marketer, Coder, Web Builder আরও। নিজের এজেন্ট বানান।
- এজেন্টরা চ্যাটে, লাইভ কলে আর দল হয়ে একসঙ্গে কাজ করে। আপনি মেনে নেওয়া সহজ
  শিক্ষা নেয়, বদলের প্রস্তাব দেয়।
- সময় ধরে এজেন্ট চালানো আর নিজে থেকে খোঁজ নেওয়া।

**ব্যবসার টুল**
- ক্লায়েন্ট তালিকা, ফলো-আপ রিমাইন্ডার আর তৈরি করা খসড়া মেসেজ।
- HTML ফাইলে ইনভয়েস, পেমেন্টের তথ্য নিজে সেভ করা।
- AETHER কী করেছে তার দৈনিক রিপোর্ট। `Downloads/AETHER`-এ একটি JSON ফাইলে
  ব্যাকআপ আর রিস্টোর।

**ভিডিও আর সোশ্যাল**
- ভিডিও বিশ্লেষণ: সারমর্ম আর গুরুত্বপূর্ণ ফ্রেম। সরাসরি ফাইল লিংকের ভিডিও
  ডাউনলোড; সাইট আটকালে সৎ ব্যর্থতার বার্তা।
- মন্তব্য আর উত্তরের খসড়া, আর accessibility দিয়ে TikTok, YouTube, Facebook আর
  Instagram-এ সহজ আপলোড। আপনার নিশ্চিতকরণ ছাড়া কিছু পোস্ট বা লাইক হয় না।

**ওয়েবসাইট আর প্রোভাইডার**
- ফোন থেকেই `Downloads/AETHER/websites/<name>/`-এ ছোট ওয়েবসাইট বানিয়ে প্রিভিউ
  দেখা। হোস্টিংয়ের (GitHub Pages, Netlify) জন্য নিজের অ্যাকাউন্ট লাগে।
- OpenAI (ChatGPT) আর Anthropic (Claude) API, আর কী না থাকলে লগইন করা Chrome-এ
  ChatGPT/Claude-কে জিজ্ঞেস করার সহায়তা।

**কল আর Termux (সৎ সীমা)**
- কলারের নাম গলায় বলা, চাইলে মিসড কলে স্বয়ংক্রিয় SMS (ডিফল্টে বন্ধ), আর কল নোট।
- AETHER কল ধরে না বা কলে কথা বলে না: Android অ্যাপকে কলে কথা বলতে দেয় না।
- ভয়েস ক্লোন করে না; আসল ক্লোনিংয়ের জন্য নিজের ElevenLabs অ্যাকাউন্ট লাগে।
- ইচ্ছা হলে Termux কমান্ড, ডিফল্টে বন্ধ, আগে নিশ্চিতকরণ কার্ডে পুরো কমান্ড দেখায়।

**গোপনীয়তা**
- বিজ্ঞাপন, অ্যানালিটিক্স, ট্র্যাকিং নেই; AETHER-এর অ্যাকাউন্ট বা সার্ভার নেই।
- চ্যাট, এজেন্ট, ক্লায়েন্ট আর সেটিংস ফোনেই থাকে। মেসেজ শুধু আপনার বেছে নেওয়া
  AI প্রোভাইডারে যায়। ব্যাকআপ আপনি বানালে তবেই `Downloads/AETHER`-এ যায়।
- পাসওয়ার্ডের ঘর নেই, ব্যাংকিং বা পেমেন্ট অ্যাপ নেই।
- মেমরিতে হালকা: ডাউনলোড প্রায় ১.৫ MB, সাধারণ ফোনের জন্য।

Android 8.0 বা নতুন লাগে। কিছু টুলে Android 10 বা 11 আর আপনার দেওয়া বাড়তি
অনুমতি লাগে। API খরচ প্রোভাইডার ঠিক করে (OpenRouter-এ ফ্রি মডেল আছে)। পুরো
নীতি: PRIVACY.md।

## Feature list (for graphics / screenshots captions)

1. Chat and talk in 10 languages.
2. Voice wake by name and live call.
3. Phone actions with a confirmation card: open apps, tap, type, read screen.
4. Agents, agent team and scheduled agents.
5. Clients, invoices and daily report.
6. Camera and video analysis; screen watch with consent.
7. Social drafts and guided upload.
8. Website builder on the phone; OpenAI and Claude support.
9. Caller announce, missed-call SMS (optional) and call notes.
10. Backup and restore; light APK (about 1.5 MB).

## Permissions that need a Play Store justification

Google Play asks for a written reason for sensitive permissions. If Yasin
publishes the app, he must fill these in Play Console (App content > Permissions
declarations) or the review will reject them. Some (SMS, Call log) are
restricted and Google may refuse them for a personal assistant app. An honest
store build may remove those features; the sideload APK keeps them.

| Permission / API | Why AETHER needs it | Play declaration |
|---|---|---|
| `SEND_SMS` | Optional missed-call auto-SMS that you turn on in Settings | Sensitive / restricted. Needs the SMS permissions declaration; core-functionality claim is weak for an assistant. |
| `READ_CALL_LOG` | Read the caller's number to announce it and save a call note | Sensitive / restricted. Same declaration; may be refused. |
| `READ_PHONE_STATE` | Notice a ringing call to announce the caller and detect missed calls | Phone permission declaration. |
| `READ_CONTACTS` | Call or message a contact by name | Contacts declaration (only used when asked). |
| `CAMERA` | `look_camera` photo questions and taking photos | Camera declaration; camera is optional for the app. |
| `RECORD_AUDIO` | Voice chat, wake-by-name, live call | Microphone declaration; foreground service explains ongoing use. |
| `QUERY_ALL_PACKAGES` | Open apps by name and build the device profile | Needs the installed-apps declaration; may be refused for a general assistant. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Keep reminders, wake-by-name and reports on time | Needs a reason; user opens the system dialog from Settings. |
| `SYSTEM_ALERT_WINDOW` | Floating button, edge glow and confirmation card over other apps | Special access, not runtime; show the purpose in the listing. |
| Accessibility service | Read screen, tap, type, browser helper, video controls, screen watch | Accessibility API declaration and the public privacy policy URL: https://aether-privacy-foxlbg.freebuff.site/ |
| Foreground services `specialUse` | Floating button, wake-by-name, edge glow | Declare "special use" and each subtype in Play Console. |
| `INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | Normal app operation and its own notices | No special justification. |

Other Play requirements before publishing: a real upload key / AAB (see the
install guide section 5g), a hosted privacy policy URL (already public:
https://aether-privacy-foxlbg.freebuff.site/), a data safety form matching PRIVACY.md (no data collected by the
developer; data shared with the AI provider you choose), content rating, and a
target API level that is current for the year.

## What not to write in the listing

- Do not say AETHER answers calls, talks inside calls, records calls, clones
  voices, signs in to websites, or hosts sites for the user. It does none of
  these.
- Do not say the free models are unlimited or guaranteed. Costs and limits are
  set by the provider.
- Do not promise results on all phones. Vivo battery saving can block
  background features.
