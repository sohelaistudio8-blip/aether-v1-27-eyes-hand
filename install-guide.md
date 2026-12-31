# AETHER — install guide

AETHER is a personal AI assistant for Android. You give it an API key.
Then you can talk or type in Bangla. It can also act on your phone: open apps,
read the screen, tap, type, set alarms, send messages in many apps, write email,
post on social apps, make office files, book rides and look through the camera.
Before it sends, posts, publishes, calls or books anything, it shows you a
confirmation card and waits for your yes.

This app is **not on the Play Store**. You install it by hand (sideload).

### Public links (1.11)

- Privacy policy: https://aether-privacy-foxlbg.freebuff.site/
- Release APK download: https://aether-privacy-foxlbg.freebuff.site/8b2f4c6d1a90/5e7c3b9f21d4/aether-1.12-release.apk
  (plain file download, 1,766,688 bytes, same APK as the top-level
  `aether-1.12-release.apk`; sha256 e0071ce0383c53ec10799d6fedc2fdd6b82d1e52d2805e69161c9a20900dc3e1).
  Share this link only with people you trust.

---

## 1. Build the APK

You need Java 17 and the Android SDK (Android Studio installs both).

```bash
# In the project folder
./gradlew assembleDebug
```

The APK is here (about 10 MB):

```
app/build/outputs/apk/debug/app-debug.apk
```

To make a much smaller APK (about 1.5 MB), run:

```bash
./gradlew assembleRelease
```

That file is `app/build/outputs/apk/release/app-release.apk`. It is signed with
a test key (or your upload key, see section 5g), so it installs by sideload
too. Use the release APK on the phone; it is the best one for a 4 GB phone.

The folder `dist/` already has both APKs built for version 1.11:
`aether-1.12-release.apk` and `aether-1.12-debug.apk`.

If you do not have Gradle wrapper files, use `gradle assembleDebug` instead,
or open the folder in Android Studio and click **Build > Build APK(s)**.

---

## 2. Install the APK on the Vivo Y03t (Android 14, Funtouch OS)

1. Copy `aether-1.12-release.apk` to the phone (USB cable, or send it to yourself).
2. Open the file manager and tap the APK file.
3. Android asks to allow installs from this app. Turn **Allow from this source**
   on, then go back and tap **Install**.
4. If Play Protect shows a warning (normal for sideloaded apps), tap
   **More details > Install anyway**.
5. Open **AETHER** from the home screen.

---

## 3. Add your API key

1. In the app, tap the **gear** (Settings) icon.
2. Tap **Set your API key**.
3. Pick a provider. These have free options:
   - **OpenRouter** — free models end with `:free` (daily limits apply).
   - **Groq** — free tier, key from console.groq.com.
   - **Google Gemini** — free key from aistudio.google.com.
   - **Together AI** — models whose name ends with `-Free`.
   - **Custom endpoint** — any OpenAI-compatible address and model.
4. Paste your key in the **API key** box.
5. Tap **Test connection**. You should see a short reply like "OK".
6. Tap **Save**.

Your key is stored only on the phone, in a file that is encrypted with a key
inside Android Keystore. The app sends the key only to the provider you picked.
It has no analytics and no other network calls.

The app has 10 UI languages. Pick one in Settings: **Phone language**, বাংলা,
English, हिन्दी, اردو, العربية, Español, Français, Bahasa Indonesia, 中文, Русский.
**Phone language** uses Bangla on a Bangla phone, and English on other phones.
The assistant replies in the app language by default. If you write in another
language, it answers in that language. Voice input and voice replies use the
same language.

---

### First-run welcome

On the first launch after install, AETHER speaks a welcome and guides you step
by step: API key, overlay, accessibility, microphone and battery. Tap **Next**
after each step, or **Skip** to do it later.

At the same time AETHER scans the phone and saves a **device profile**: Android
version, RAM, storage, screen size, speech and TTS languages, overlay and
accessibility state, default browser, and which apps are installed (WhatsApp,
Gmail, YouTube, Facebook, TikTok, Instagram, Messenger, Telegram, Excel, Sheets,
Word, Docs, Chrome and others). Settings shows the profile. AETHER sends a short
summary to the AI, so it adapts to the phone and to the Vivo, MIUI, One UI or
stock Android paths. If something is missing, the profile card says in simple
words what to install or turn on.

---

## 4. Give the phone permissions

In **Settings > Phone setup**, do these steps. Vivo phones need extra care:
Funtouch OS stops background apps to save battery.

### 4.1 Accessibility (needed for read screen, tap, type)

1. Tap **Open** next to **Accessibility**.
2. Go to **Downloaded apps** (or **Installed apps**) and tap **AETHER**.
3. Turn the switch on. Android shows a warning: tap **Allow**.
4. Go back to the app. The row should now show **On**.

Why Android warns: an accessibility service can see screen content. This app
uses it only when you ask it to do something on the screen. It never reads
password fields. It blocks banking and payment apps.

### 4.2 Button over other apps (the floating button)

1. Tap **Allow** next to **Button over other apps**.
2. Turn **Allow display over other apps** on.
3. Go back to the app and turn on the **Floating button** switch.

A glowing round button now stays on the screen. Tap it once and it grows into
an AETHER pill. Tap it again and the app opens and starts listening. The pill
goes back to a round button by itself after 3 seconds. Drag it to move it.

### 4.2b Edge glow (optional switch)

While AETHER does a phone action (opens an app, reads the screen, taps, types,
sends WhatsApp), a glowing border moves around the edges of the screen. It
never blocks touches. Turn it off in Settings with the **Edge glow while
acting** switch. It uses the same overlay permission as the floating button.

### 4.3 Microphone and notifications

- **Microphone**: tap **Allow** and accept. Voice input needs it.
- **Notifications**: tap **Allow** and accept. Reminders and the floating
  button notice need it.

### 4.4 Direct calls (optional)

Tap **Allow** next to **Direct calls** if you want the assistant to place a
call after you confirm. If you skip it, the assistant opens the dialer with
the number ready, and you tap the call button.

### 4.4b Camera and Contacts (optional)

- **Camera**: needed only for photo tasks ("look at this" / look_camera). If
  you skip it, the assistant says plainly that camera permission is off.
- **Contacts**: lets "call Ma" or "SMS to Rahim" find the number by name. If
  you skip it, the assistant asks for the phone number.

### 4.5 Battery optimization off (important on Vivo)

1. Tap **Open** next to **Battery optimization off**.
2. Choose **Allow** (or **Don't optimize**).

### 4.6 Vivo / Funtouch OS autostart and background steps

Do these on the phone. The exact names can vary a little by Funtouch version.

1. Open **Settings > Battery > Background power consumption management**.
   Find **AETHER** and allow high background power use (turn off
   "Smart power saving" for this app).
2. Open **i Manager** (the Vivo manager app) **> App manager > Autostart**.
   Turn **AETHER** on.
3. In **i Manager > App manager > Permission manager**, make sure
   **AETHER** can use **Display over other apps**.
4. In **Settings > Apps > AETHER > Battery**, choose **Unrestricted**
   (or turn off background restrictions).
5. Open **Recent apps** (swipe up and hold), find AETHER, tap the
   small lock or arrow and choose **Lock** so Funtouch keeps it in memory.
6. If the floating button disappears after some hours, open the app once and
   turn the floating button switch off and on again. The steps above make this
   rare.

---

## 5. Use the app

- **Text**: type in the chat box and tap send.
- **Voice**: tap the microphone. A glowing ring pulses around the mic and the
  input bar while AETHER listens. Tap the mic again to stop. Recognition uses
  the phone's speech service, so the **Google** app must be installed. The
  language follows the app language.
- **Voice replies**: Android needs a text-to-speech voice for the app language.
  For Bangla install it from **Settings > Accessibility > Text-to-speech output
  > Google Speech Services > Install voice data > বাংলা**. Settings shows
  "Voice ready" when the voice is working.
- **Floating button**: tap the round button on any screen. It expands into a
  pill. Tap again to open AETHER and start listening.
- **Stop**: tap the X button while the assistant is working.

### Look and live animation

AETHER has a dark futuristic theme with glowing cyan, violet and pink accents.
Chat bubbles slide in. Three dots bounce while the model thinks. A small
status line pulses while a phone action runs. Buttons shrink when pressed and
glow. Settings sections fade in one by one. Screens slide over each other. All
of this uses Compose animation only, so there is no extra library.

### Examples of what to ask

- "হোয়াটসঅ্যাপ খুলে দাও" (open WhatsApp)
- "স্ক্রিনে কী লেখা আছে পড়ে শোনাও" (read the screen)
- "সকাল ৭টায় অ্যালার্ম দাও" (set an alarm for 7 AM)
- "১০ মিনিট পরে আমাকে পানি খাওয়ার কথা মনে করিয়ে দিও" (reminder in 10 minutes)
- "মাকে হোয়াটসঅ্যাপে বলো আমি বাসায় আসছি" (send a WhatsApp message — it asks you to confirm first)
- "Mama ke SMS pathao je ami bari aschi" (SMS to a contact by name — confirm card, then send)
- "Rahim ke Messenger-e message dao" / "Telegram-e likho" / "Instagram-e DM koro"
- "Gmail-e mail pathao office address e, subject leave, body ..."
- "Facebook-e ekta post dao" / "Instagram-e reel dao" / "TikTok-e post koro"
- "Excel-e ei data boshao" / "Word-e ei lekha ta banao"
- "Camera diye dekh to ei sign-e ki lekha" / "ami ki porechi dekho"
- "Pathao te bike bok koro bari theke office" / "Uber-e car dao"
- "Chheler golay bolo" / "Meyer golay bolo" (switch voice gender)

### Phone actions in version 1.2 (all confirm first)

Every action below shows a **confirmation card** with what will be sent, posted
or booked, right before the final tap. If you say no, nothing goes out.

- **Messaging to any contact** (`send_message`): SMS, WhatsApp, Messenger,
  Telegram, Instagram DM. Give a name or a number. AETHER opens the app, looks
  up the contact, opens the chat, types the message, and stops at the send step.
  The confirm card shows the app, the person and the text. After your yes it
  taps send. If the app is not installed, it says so plainly.
- **Gmail** (`compose_email`): opens Gmail with To, Subject and Body filled.
  After your yes it taps Send; draft stays if you say no.
- **YouTube** (`youtube_upload`): opens Create > Upload, picks the first video,
  fills title, description and tags, moves to the last step, and asks before
  Publish. The upload steps change often in YouTube; if a button is not found,
  AETHER says where it stopped and you finish by hand.
- **Facebook, TikTok, Instagram** (`make_post`): makes a post or reel, or posts
  a comment on the post or video that is open on screen. Confirm card before
  Post/Share.
- **Calls** (`make_call`): call a contact by name (needs Contacts permission)
  or a number. Android does not let any app speak into the call audio, so
  AETHER dials and you talk.
- **Office** (`office_write`): saves a CSV (Excel / Google Sheets) or TXT
  (Word / Google Docs) file to `Downloads/AETHER` and opens it in that app.
  Settings shows which office apps exist on the phone.
- **Rides** (`book_ride`): Pathao, Uber or Rapido. Opens the app, sets pickup
  and drop, picks bike/auto/car, reads the fare shown on screen, then shows the
  fare in the confirm card. After your yes it taps Book. Fare and availability
  depend on the app and your location; the apps must be installed and logged in.
- **Look with the camera** (`look_camera`): opens the phone camera, takes one
  photo (back or front), sends it to your AI model and answers from it — signs,
  documents, surroundings. Needs Camera permission and a vision-capable model
  (for example `gpt-4o-mini`, `gemini-2.5-flash`, or a vision model on
  OpenRouter). The photo is deleted right after.
- **Self-retry**: if an action fails, AETHER tries another way (another button
  text, another tool) up to 3 times and then reports plainly what worked.

### Voice gender by command

Say or type **"ছেলের গলায় বলো"** or **"মেয়ের গলায় বলো"** (or "male voice" /
"female voice"). AETHER switches the phone TTS voice to a male or female voice
from the voices the phone has, and saves the choice. If the phone has no voice
for that gender, AETHER says so and tells you to download voice data in
Settings > Accessibility > Text-to-speech > Install voice data. With
ElevenLabs or Gemini TTS, a matching male/female voice is used when no custom
voice id is set. You can also pick Default / Female / Male in Settings.

### Voice wake by name

**Settings > Voice wake by name**. Turn it on and AETHER listens for its name
"AETHER" plus your passphrase (default "ইয়াসিন", you can change it). Say both
in one sentence while the phone is unlocked and the screen is on, for example
"AETHER ইয়াসিন" or "AETHER, Yasin". AETHER then opens, listens and answers by
voice.

- **Only your voice:** enroll your voice first — say a full sentence 3 times.
  AETHER saves a rough pitch number on the phone (not a recording). When it
  hears the wake phrase, it compares the pitch of the moment with your profile
  and ignores voices that are too different.
- **Honest limit:** phone voice matching is **approximate, not security-grade**.
  A similar voice or a recording can pass. The passphrase is the stronger guard.
- It runs as a **foreground service** with a visible notification ("Voice wake
  is listening"). It **costs battery**, because the microphone and speech
  recognition stay ready. Turn the switch off to stop it.
- It **does not work on the lock screen** and stops while AETHER is open.
- It needs Microphone and Notifications permission. The Google app must be
  installed for speech recognition. On Vivo, allow background power use (see
  4.5 and 4.6).

### AETHER starts conversations

**Settings > AETHER starts conversations**. When on, AETHER greets you at
different times of day (morning, afternoon, evening, night), checks in every N
minutes (minimum 15, default 90), and comments when the charger is plugged in.
While the app is closed it shows a notification; tap it and AETHER opens and
speaks the line (voice replies must be on). This uses inexact alarms, so times
can be a few minutes late. Off by default.

### Human talk and moods

AETHER now talks like a real person: short warm sentences, small reactions,
no robotic lists unless you ask. Its tone follows the moment — happy, playful,
caring, calm or serious — and your mood from your words and voice. This works
in every language and with every persona.

### Agent memory

Each agent keeps short notes across runs in `agent_memory.json` on the phone
(last 12 notes). During a run the agent can save a lesson with `remember_note`,
and the next run reads those notes first. In **Agents**, tap **Memory** on an
agent to read its notes or **Reset memory** to clear them.

Agents also suggest changes to their own instructions. After a task an agent
can call `suggest_instruction` with better instructions and a short reason.
The suggestion waits in **Agents** (a card at the top and an "Update ready"
mark on the agent). Tap **View**, then **Accept** or **Reject**. Nothing
changes until you accept. **Edit** shows and changes an agent's current
instructions; built-in agents also have **Reset to default** (original name,
role and instructions; clears lessons and waiting suggestions).

### Telegram updates (optional)

**Settings > Telegram updates**. Off by default. Make a bot with @BotFather,
copy the bot token, and get your chat id (for example from @userinfobot).
Paste both and tap Save. The token is stored encrypted like the API key. When
a **scheduled agent** finishes (tapped from its notification), AETHER sends the
result to your Telegram chat. Chat-tab runs do not send to Telegram.

---

## 5b. Business tools (version 1.3)

Everything in this section still uses the **confirmation card**: no message,
email, invoice share, backup or restore happens without your yes. The card now
floats above every tab, so it also appears in Settings and Agents.

### Payment details in Settings

**Settings > Payment details**: write your bKash / Nagad / bank / PayPal /
Stripe link as plain text and tap Save. It is stored encrypted on the phone
(same encrypted store as the API key). AETHER can copy these details into a
message or an invoice, only after your yes. It never invents payment details.
**Safety rule:** AETHER never asks for card numbers, PINs, OTPs, CVV or
passwords, and refuses if a client or anyone asks for them. Do not write card
numbers, PINs or OTPs in the payment details box.

### Clients section (Agents tab)

Open **Agents** and tap **Clients** at the top. Each client has: name, platform
(WhatsApp, Fiverr, Facebook...), status (`new`, `quoted`, `working`,
`delivered`, `paid`), notes, and next follow-up date (`YYYY-MM-DD`). Tap **New
client** to add one, **Edit** to change it (tap the status button to cycle it),
**Draft message** to put a follow-up draft into the chat box (nothing is sent).

When a client's follow-up date is due, AETHER posts a notification. Tap it:
AETHER opens the chat with the follow-up draft ready. You can edit it, then
press send; the usual confirmation applies for real phone actions. Overdue
follow-ups remind again at 9:00 the next day until the client is marked `paid`
or the date is changed. Follow-up reminders use inexact alarms (no boot
reschedule, so after a phone restart open AETHER once).

### Client Manager agent (pipeline from first message to payment)

The Agents tab has a new built-in agent **Client Manager**. Its pipeline:
1. First message → save the client (`save_client`, status `new`).
2. Ask requirements → 2–3 short questions (scope, deadline, budget).
3. Price and timeline → clear quote, status `quoted`, follow-up date.
4. Follow-up → short polite reminder if no answer.
5. Deliver files → status `delivered` with notes.
6. Invoice → `make_invoice` creates the file.
7. Payment follow-up → reminder with your saved payment details if late.
8. Mark paid → when you say the money arrived, status `paid`.

Ask in chat, for example: "Client Manager, new client Rahim from WhatsApp
needs a logo, price 3000 taka". The agent saves the client, drafts the reply
and asks your yes before sending anything.

### Invoice

`make_invoice` writes a simple printable HTML invoice to `Downloads/AETHER`
with invoice number (INV-date-time), date, client, items, total, a note, and
the payment details from Settings. No PDF library is added (keeps the app
light); open the HTML file in Chrome to view it, or share it from the Files
app. The invoice reminds the client: do not send card numbers, PINs or OTPs.

### Daily report

**Settings > Daily report**: on by default at **21:00 (9 PM)**; change the hour
and minute and tap Save. At that time AETHER builds a report from local data:
what agents did today, what is pending (open clients, follow-ups due), and
what needs your yes (a confirmation card that was waiting). It shows a
notification. Tap it: AETHER opens the chat and reads the report aloud if
voice replies are on. No network call is made for the report.

### Backup and restore

**Settings > Backup and restore**:
- **Export backup** asks on the confirmation card, then writes one JSON file
  (`AETHER_backup_YYYYMMDD_HHMM.json`) to `Downloads/AETHER` with your
  settings, agents, agent memory, clients, daily log and chat.
- **Include keys** is **off by default**. When off, the API key, voice key and
  Telegram token are NOT in the file. When on, they are included as plain text
  in that file, so keep the file safe.
- **Restore from file** opens the Android file picker. Pick the backup JSON,
  confirm on the card, and AETHER restores settings and data on this phone.
  Restore replaces current app data.
- Nothing is uploaded to any cloud. On Android 10+ the file goes to
  `Downloads/AETHER`; on older Android it goes to the app's Downloads folder.

---

## 5c. Video tools (version 1.4)

### Video understanding

1. In the Chat tab, tap the **play (video)** icon at the top.
2. Pick a video from the phone. Or, in Gallery / Files, share a video to
   **AETHER** from the share menu.
3. AETHER takes 8 frames at even times, makes them small (max 640 px, JPEG) and
   sends them to your AI model. It then writes the result in the chat:
   a short summary, key moments with times, suggested cut points, 3 titles,
   a description, and captions with hashtags.

Sound: if your provider is **Google Gemini** (Settings > API key), AETHER also
copies the first 90 seconds of audio (AAC only, no re-encode) and sends it to
Gemini, and adds what it heard. With any other model it says plainly that it
could not hear: other models do not take audio here, and the phone speech
recognizer cannot read a video file. If the model cannot see images, the
analysis fails with a clear message; use a vision model such as
`gemini-2.5-flash`, `gpt-4o-mini` or a vision model on OpenRouter.

Memory: frames are downscaled and freed right after use, so a 4 GB phone stays
light. Audio is deleted after the request. The result stays in the chat, and by
default a text copy goes to `Downloads/AETHER` as `video_notes_....txt`.
**Settings > Video tools** has the **Save video notes to Downloads** switch.

### Free video download

Ask in chat, for example: "download this video link to Downloads". AETHER uses
the new `download_video` tool with plain Android HTTP (no extra libraries):

- Works for **direct links** to a video or audio file (mp4, webm, mkv, mov,
  mp3...) and sites that serve the file openly.
- **YouTube and similar sites** do not give the file; the page comes back as a
  web page. AETHER then says plainly that the link is not a direct file and
  that the site blocks downloads. It does not pretend.
- Files over 4 MB, or with unknown size, show the **confirmation card** with the
  size before the download starts. Limit: 250 MB.
- Saved to `Downloads/AETHER`. Errors (HTTP 403, 404, timeouts, empty file) are
  reported in plain words. AETHER downloads only files, never runs anything.

### CapCut editing (experimental, off by default)

**Settings > Video tools > CapCut editing (experimental)**. It is **off by
default**. Turn it on only if you want AETHER to try CapCut steps by reading
the screen. It needs: CapCut installed, the accessibility service on, and the
switch on.

The `capcut_edit` tool tries these actions: `import_video` (open CapCut, New
project, pick the first video), `trim`, `add_text` (type the text), `add_music`,
and `export`. It shows the **confirmation card before trim** (a destructive
edit) and **before export**. It reads the screen and taps buttons like "Trim",
"Text", "Audio", "Export".

Be honest about this: it is **slow** (CapCut takes seconds to load each
screen) and it **depends on CapCut's current screen layout**. CapCut changes
its screens often, so a step can fail; AETHER then says where it stopped and
you finish by hand. It never changes or deletes your original files: edits
happen inside the CapCut project.

### Language coverage

Main screens: 10 languages (changed in 1.0). Screens added in 1.1 to 1.8
(onboarding, Agents, Clients, Live call, persona, voice, voice wake,
conversations, Telegram, payment details, daily report, backup, video tools,
agent team 1.5 labels):
**Bangla and English are complete**. The other 8 languages (हिन्दी, اردو,
العربية, Español, Français, Bahasa Indonesia, 中文, Русский) cover the key
labels (buttons, titles, status words); longer help texts in those languages
stay in English.

---

### Persona

**Settings > AETHER persona**: Friendly, Cute, Girlfriend-style, or Custom (you
write your own instructions). It changes AETHER's tone. The safety rules still
apply.

### Live call

Tap the **phone** icon at the top of the chat. Choose **Call AETHER** for
hands-free talk, or **Team call** and pick agents. AETHER listens, thinks,
speaks, then listens again. Tap **End call** to stop. Replies are kept short.

### Agents tab

The bottom bar has three tabs: **Chat**, **Agents**, **Settings**. The Agents
tab has nine built-in agents: Planner, Freelancer, Social, Mailer, Researcher,
Controller, Client Manager, Marketer, Coder. Tap **Run** to run an agent now in chat. Tap **Edit** to change the
name, role, instructions or schedule. Tap **Voice** to pick a phone voice (or
external voice id) for that agent. Tap **☆ Star** to make it a favorite: starred
agents (★) show first in the Agents tab and in the team call list.
Tap **New agent** to make one by hand; the dialog has **Marketing template**
and **Coding template** buttons that fill in a starter marketing or coding
agent that you can edit before saving.
You can also ask AETHER in chat: "Create an agent that ...". AETHER designs it
and shows a confirmation card before saving.

A scheduled agent (every N minutes, minimum 15) shows a notification when it is
due. Tap the notification to run the agent.

### Team call

In a team call, AETHER and the selected agents share one voice room. Say an
agent's name to ask that agent. Say "team", "everyone" or "সবাই" and all of
them answer one by one. If you name nobody, AETHER answers. Every agent in
the call can use every AETHER tool (open apps, send messages, write code,
download, and so on) and answers by voice. The confirmation card still appears
for every outgoing or destructive action, no matter which agent asks, and the
phone shows a floating card you can tap during the call. Each agent and each
persona speaks with its own chosen voice.

### Voice engine (optional)

**Settings > Voice engine**: Phone TTS is the default and works offline. Pick
**ElevenLabs** or **Gemini TTS** and paste your own voice key for a nicer
voice. If the online voice fails, AETHER falls back to phone TTS. Voice keys
are stored encrypted on the phone like the API key.

### Language note

See "Language coverage" in section 5c: main screens are in 10 languages; the
newer screens are complete in Bangla and English, and the other 8 languages
cover key labels with English as fallback.

---

## 5d. Smarter agent team (version 1.5)

### Every agent, every tool, by voice

- All built-in agents and any custom agent can now use **all** AETHER tools,
  in chat, in a live call and in a team call. There is no fixed tool list per
  agent any more.
- In a team call, say an agent's name. That agent does the work with any tool
  and answers by voice, with the same speech recognition and phone TTS as
  AETHER. Live calls allow up to 5 model steps per answer; for long jobs use
  chat.
- Nothing is sent, posted, called, downloaded or deleted without the
  confirmation card, no matter which agent asks. If you say No, the agent
  stops that action and does not retry it.

### Agents learn, you decide

- Each agent has **Lessons** (what worked, what failed) saved with
  `remember_note`. Tap **Lessons** on an agent card to read them.
- After a task an agent can suggest new instructions for itself with
  `suggest_instruction`. The suggestion is **never applied by itself**. It
  appears as a card at the top of the Agents tab (and an "Update ready" mark
  on the agent). Tap **View** to read the reason, the new text and the current
  text, then **Accept** (applies it) or **Reject** (keeps the old text).
- **Edit** shows and lets you change each agent's current instructions. For
  built-in agents, **Reset to default** restores the original name, role and
  instructions and clears that agent's lessons and waiting suggestion.
- Backup and restore now include agent instructions, lessons and waiting
  suggestions, plus voice choices and starred personas.

### Starter agents for marketing and coding

- Built-in **Marketer**: plans posts and writes captions, hashtags and a 7-day
  content calendar. It can publish only through `make_post` (with your yes).
- Built-in **Coder**: writes small HTML/CSS/JS files with the new `write_code`
  tool. Files are saved to `Downloads/AETHER`; `.html` files also open in the
  browser. It uses no external libraries unless you ask.
- **New agent** has **Marketing template** and **Coding template** buttons.
  You can still create any custom agent by hand or by asking AETHER.

### Voice per agent and per persona

- **Settings > Voice** now lists **Voice for AETHER and each persona**
  (AETHER default, Friendly, Cute, Girlfriend-style, Custom). Tap **Voice**
  to choose App default, Female, Male, or one of the installed phone voices
  for the current language. You can also type an external voice id.
- Each agent card has its own **Voice** button with the same choices.
- The chosen phone voice is used in chat replies, a one-on-one live call and a
  team call (each speaker switches voice). An external voice id works only
  when an ElevenLabs or Gemini TTS key is saved in Settings > Voice engine;
  otherwise phone TTS is used.
- The phone TTS from the Android system may miss a male or female voice for
  your language. Install voice data in the phone's text-to-speech settings
  first if a gender sounds the same as default.

### Favorites

- Star agents (☆ Star on the agent card) and personas (☆ next to each persona
  in Settings) to make them favorites. Starred agents (★) show first in the
  Agents tab and in the team call list. Starred personas show first in
  Settings and are marked ★.

### Limits

- Live call answers are short by design. Heavy multi-step work is better in
  chat.
- Agent instruction suggestions are advice; an agent cannot change its own
  instructions or the app settings by itself.
- Custom voices depend on the voices installed on the phone. External voice
  ids depend on the TTS provider's key and quota.
- `write_code` writes plain text code files only (html, htm, css, js, txt, md,
  json, xml, up to about 300 KB); it does not run a local web server.

---

## 5e. Social tools (version 1.6)

AETHER can now help with comments, replies, uploads, likes and follows on
TikTok, YouTube, Facebook and Instagram. It uses the accessibility service and
the app screens (same approach as `make_post`). The apps must be installed and
logged in, and the accessibility service must be on.

**Nothing is typed, posted, liked, followed, subscribed or saved without your
yes on the confirmation card first.** If a button or screen is not found,
AETHER says plainly where it stopped and you finish by hand. It never pretends
an action worked.

### Reading comments and drafting replies

- Say for example: "Read my recent comments and draft replies in my style".
  AETHER calls `social_inbox`. It opens the Notifications / Inbox tab of the
  app (or each app when you say all), reads the visible text, and drafts one
  short reply per real comment or mention in your persona and tone.
- The drafts are shown in chat. For each reply you approve, AETHER calls
  `social_action` with action `reply`: the app opens the post or profile, finds
  the comment box, shows you the exact reply on the confirmation card, and
  only after your yes types it and taps Post/Reply.
- The tool reads only what is visible on the screen at that moment. It does
  not use any private API or hidden data.

### Comment or reply on a post or video

- `social_action` with action `comment` or `reply`, the app, and `query`
  (search words or a link you share). AETHER opens the app, searches, opens the
  first matching post or video, finds the comment box, shows your text on the
  confirmation card, then types it and taps Post/Reply after your yes.
- You can also open the post by hand and ask for a comment on what is on
  screen (leave `query` empty).
- The old quick way (`make_post` with kind `comment`) still works.

### Uploads: one clear path

`social_upload` (and the old `youtube_upload`, `make_post` for posts/reels)
uses one path for all four apps:

- **TikTok**: `video`.
- **YouTube**: `video` (regular upload) or `short` (Shorts).
- **Facebook**: `post` (text), `reel`, `video` or `story` (Facebook Stories,
  best-effort).
- **Instagram**: `post` or `reel`.

Steps: AETHER opens the app, taps Create, chooses the upload type, picks the
first recent photo/video in the picker (or a file name you give in `file`),
fills title, description, tags or caption (ask AETHER to write them with you
if you want AI help), and shows **everything** on the confirmation card
(platform, kind, title, caption, description, tags, media). Only after your
yes does it go to the last step and tap Publish / Share / Post. If any screen
step fails, the result says plainly which button was not found and where it
stopped. Check the app afterwards to confirm the upload finished.

### Likes, follows, subscriptions and saves

- `social_action` with action `like`, `follow`, `subscribe` (YouTube only) or
  `save` (bookmark). AETHER only does these when you ask for them; it never
  does them on its own.
- Each one shows the confirmation card first ("Like this post on TikTok?",
  "Follow this account on Facebook?", and so on). For `follow` or `subscribe`
  you can give an account/page name in `target`; AETHER searches it and opens
  the profile first.
- AETHER skips risky partial labels such as "Following", "Followers", "Likes"
  or "Subscribed" when it looks for the button, so it does not tap the wrong
  thing. It then tells you plainly if the button was not found.
- If the button is hidden (for example inside a menu) or the layout changed,
  AETHER says so and you tap it by hand.

### Downloads from social links

`download_video` still works only for direct video file links. Links from
YouTube (including Shorts), TikTok, Facebook and Instagram are refused at
once with a plain message that the site blocks app downloads and that nothing
was saved. If a link returns a web page instead of a video file, the result
says that too. There is no fake success.

### Limits of the social tools

- Screen automation depends on the current app versions. Apps update often,
  so a button can be missing or moved; AETHER reports the exact step that
  failed.
- Comments, notifications and pickers show only what the app displays on the
  screen at that moment. Private messages and hidden menus are not read.
- Uploads pick the first recent media in the picker unless the picker shows
  the file name you gave. Check the chosen file before approving if the picker
  shows it on the confirmation step.
- Facebook Stories, YouTube Shorts and reels flows are best-effort; some
  screens (for example cover image or audience choice) may need one manual
  tap.
- Likes, follows and saves cannot always be verified from the screen. AETHER
  reports only that the button was tapped; check the app to confirm.
- Unlike/unfollow/delete comment are not offered.
- Posting and commenting need the phone unlocked and the app logged in.

---

## 5f. More tools (version 1.7)

### Build a website on the phone

- Say what you want, for example: "Build me a small landing page for my
  graphic design service". AETHER uses the new `website` tool. It writes files
  into `Downloads/AETHER/websites/<name>/` (name is short and lowercase, for
  example `my-shop`).
- `website` actions: `template` writes a small landing page (index.html with
  CSS inside `<style>` and JavaScript inside `<script>`, plus README.txt) and
  opens it in the browser. `write` saves the full file you or AETHER wrote
  (index.html, style.css, script.js, .txt, .md, .json, .svg) and opens
  index.html in the browser when it is written. `preview` opens the page
  again. `list` shows the files. `hosting` explains free hosting.
- To change the site, just ask ("make the heading blue", "add a contact
  section"). AETHER writes the whole corrected index.html again. Keep CSS and
  JS inside index.html so the browser preview loads them; separate .css and
  .js files are saved in the folder but a content link in some browsers may
  not load them in the preview.
- New built-in agent **Web Builder** does this work, and **New agent** has a
  **Website template** button. The Coder agent and `write_code` still exist.
- **Hosting honesty:** free hosting (GitHub Pages, Netlify) needs Yasin's own
  account. AETHER can open the sign-up page (`open_url`) and guide him step by
  step, but it cannot create an account, sign in, or upload for him, and it
  never says a site is online unless it really is. The README.txt in the site
  folder lists the steps.

### Ask ChatGPT and Claude too

- **Settings > API key**: the provider list now clearly shows **OpenAI
  (ChatGPT)** and **Anthropic (Claude)**, next to the free providers. Claude
  uses Anthropic's own Messages API (key from console.anthropic.com, default
  model `claude-3-5-haiku-latest`); OpenAI uses the key from
  platform.openai.com. Both are paid. A ChatGPT or Claude app subscription is
  separate from these API keys.
- **Browser helper (no API key):** ask AETHER "ask ChatGPT ..." or "ask Claude
  ...". The `browser_ai` tool shows your question on the confirmation card,
  opens chatgpt.com or claude.ai in Chrome (where you are logged in), types the
  question and reads the visible answer from the screen back to you.
- This depends on the site's current page layout and on your login in Chrome.
  If the message box is not found, it says so plainly. The API key in Settings
  is the reliable way; the browser helper is a free fallback that can break
  when the sites change. It never invents an answer when nothing was read.

### Video playback and screen watch

- `video_control` opens a video by link, by a video file name in Downloads, or
  opens YouTube search results (`youtube_search` with words). Then:
  `play_pause`, `play`, `pause`, `next`, `previous` (media keys sent to the
  active player), `seek_forward` / `seek_back` (double-tap on the right or left
  side of the video, about 10 seconds per step, like YouTube; the media
  fast-forward/rewind key is used when the accessibility service is off), and
  `volume_up`, `volume_down`, `mute`.
- **Screen watch (screenshot consent):** **Settings > Screen watch** switch,
  off by default. Only when you turn it on, the `screen_watch` tool takes one
  screenshot of the current screen when you ask ("what is on my screen?",
  "what is this video about?") and sends it to your AI provider's vision model
  to read. A screenshot may contain private information (messages, passwords,
  OTPs). Turn it on only if you agree. It needs the accessibility service and
  Android 11 or newer. The image is not saved by AETHER; it is sent once.
  If the switch is off, the tool refuses and tells you why.

### Incoming calls (honest)

- **Android blocks every app from speaking into call audio.** AETHER cannot
  answer a call and talk for you inside a call, and it does not pretend to.
- **Read out who is calling:** with the Phone state permission (and Call log
  + Contacts for the number and name), AETHER says "Incoming call from ...
  (from X)" in your language when a call rings. Turn it off in Settings >
  Incoming call help. Vivo battery saving, Do Not Disturb or the phone being
  busy can delay or block this; it does not run during a call.
- **Missed call auto-SMS:** off by default. When you turn it on in Settings >
  Incoming call help, AETHER sends one SMS to the caller after a missed call,
  with the text you set there (default "I'll call you back."). It needs the
  SMS permission and may cost SMS charges. Only calls with a known number get
  the SMS.
- **Call notes:** every missed or ended call with a number is saved in a short
  call-note list on the phone (shown in the backup file). You can also ask
  AETHER to "save a call note ..." (`save_call_note`).
- **Voice cloning:** real voice cloning needs an external service with your
  own key and the voice owner's consent. AETHER does not clone voices itself.
  With an ElevenLabs key saved in Settings > Voice engine, paste a cloned
  voice ID from your own ElevenLabs account in Voice ID to use it. The
  built-in pitch voice match stays approximate only and is not security.

### Termux (optional, off by default)

- **Settings > Termux (optional)**: off by default. When on and Termux is
  installed, AETHER can ask to run one simple shell command on your phone
  (`termux_run`). The exact command always appears on the confirmation card
  first, with a warning that it runs on your phone.
- AETHER sends the command to Termux with Termux's RUN_COMMAND intent. Termux
  blocks external apps by default: if `allow-external-apps` is not enabled in
  Termux's settings, the command is NOT run; the result says so plainly,
  opens Termux, and gives you the command to type by hand. AETHER cannot read
  Termux's output by itself. Check Termux for the result.
- When the switch is off, the tool refuses. Nothing runs by itself.

### Limits of 1.7

- Website preview works on Android 10 and newer; older phones save the files
  in the app folder and you open index.html from a file manager.
- `browser_ai` depends on the ChatGPT / Claude website layout at that moment.
- Screen watch needs Android 11+, the accessibility service and your consent
  switch; a text-only model returns an error that says so.
- Caller announce and missed-call SMS depend on the phone delivering phone
  state to the app; some Vivo battery modes block it.
- Termux commands need Termux installed and its external-app setting; AETHER
  cannot see the output.

---

## 5g. Play Store readiness and final polish (version 1.8)

### 1.8 changes

- Full review of every file and screen: crash guards, permission checks,
  Android version guards, exported settings, receiver registration on Android
  14, and text on Bangla screens. Fixes are listed at the end of this section.
- New **Privacy** card at the bottom of Settings (in all 10 languages). It
  summarizes PRIVACY.md: what stays on the phone, what goes to your AI
  provider, and how to delete data.
- `PRIVACY.md`, `STORE_LISTING.md` and `TEST_CHECKLIST.md` are now in the
  project folder with the app.
- Plain HTTP is now allowed only for local model servers (localhost, 127.0.0.1,
  10.0.2.2). All internet providers and services must use HTTPS. A custom
  provider on another `http://` address needs `https://` or a local address.
- The floating-button, wake and edge-glow services now register their screen
  receiver with the Android 14 "not exported" flag.
- Optional upload key: if a `keystore.properties` file exists, `assembleRelease`
  signs with your real key; without it, the release APK uses the test key as
  before. Keystore files and `keystore.properties` are in `.gitignore` and are
  never committed.

### Play Store signing (important)

The APK in `dist/` is signed with the Android test key. That is fine for
sideloading on your phone. **The Play Store does not accept it.** Play needs
an app bundle (`.aab`) signed with your own upload key.

1. Make an upload key once (keep the file and passwords safe; do not commit):

```bash
keytool -genkeypair -v -keystore ~/aether-upload.jks -alias aether \
  -keyalg RSA -keysize 2048 -validity 10000
```

2. Create `keystore.properties` in the project root (next to `settings.gradle`):

```properties
storeFile=/home/yasin/aether-upload.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=aether
keyPassword=YOUR_KEY_PASSWORD
```

3. Build the bundle:

```bash
./gradlew bundleRelease
```

If there is no Gradle wrapper, use `gradle bundleRelease`. The file is:

```
app/build/outputs/bundle/release/app-release.aab
```

Upload that `.aab` in Play Console (Internal testing first).

**Keep the keystore safe.** Copy `aether-upload.jks` and the passwords into a
safe place you control (for example a password manager and a private backup).
If you lose the upload key, you cannot update the app with the same key; Play
Console must then reset the upload key after a review. If someone steals the
key, they can sign updates as you. Never put the keystore or passwords in the
project, in a backup JSON, or in a chat. With Play App Signing, Google keeps
the app signing key and you only need the upload key.

### Permissions — one line each

Every permission in the manifest and why it is there:

| Permission | Why AETHER needs it |
|---|---|
| `INTERNET` | Talk to the AI provider, voice service, Telegram and the web. |
| `ACCESS_NETWORK_STATE` | Check if the phone is online before a request. |
| `RECORD_AUDIO` | Voice chat, wake-by-name and live call (only while on). |
| `POST_NOTIFICATIONS` | Reminders, daily report, agent updates, floating button notice. |
| `SYSTEM_ALERT_WINDOW` | Floating button, edge glow and the confirmation card over other apps. |
| `FOREGROUND_SERVICE` | Keep the floating button and wake listener running. |
| `FOREGROUND_SERVICE_SPECIAL_USE` | Android 14 label for those foreground services. |
| `CALL_PHONE` | Call a number after you confirm. |
| `CAMERA` | `look_camera` photo questions. |
| `READ_CONTACTS` | Call or message a contact by name. |
| `SEND_SMS` | Send an SMS you asked for, and the optional missed-call auto-SMS. |
| `READ_PHONE_STATE` | Notice a ringing call to announce the caller. |
| `READ_CALL_LOG` | Read the caller's number for the announcement and call notes. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Keep reminders, wake and reports on time. |
| `QUERY_ALL_PACKAGES` | Open apps by name and build the phone profile. |
| Accessibility service | Read screen, tap, type, browser helper, video controls, screen watch. |
| Termux `RUN_COMMAND` | Optional, off by default; send one command you approved. |

`STORE_LISTING.md` says which of these need a written justification in Play
Console, and which ones Google may refuse for an assistant app (SMS and call
log are restricted).

### Fixes from the 1.8 review

- Receiver registration on Android 14 (wake service) now uses the explicit
  "not exported" flag.
- Cleartext HTTP is limited to local servers through a network security
  config; other providers must use HTTPS.
- Release build can use a real upload key from `keystore.properties`; the file
  and keystores are ignored by git.
- Added the Privacy card in Settings with 8-language labels.
- Checked all 38 tools in `Tools.kt` have a working handler, all exported
  components are intentional (main activity for share/launch, accessibility
  service with its bind permission, phone-state receiver for calls), all
  `PendingIntent`s use `FLAG_IMMUTABLE`, every `registerReceiver` and every
  `startActivity`/service call is guarded, no `Log.`/print debug code is left,
  and no raw permission or preference key is shown on screen.

### Docs added in 1.8

- `PRIVACY.md` — plain privacy policy in English and Bangla. It is published
  at https://aether-privacy-foxlbg.freebuff.site/ (plain Markdown copy:
  https://aether-privacy-foxlbg.freebuff.site/PRIVACY.md). Use this link in
  Play Console for the privacy policy and the accessibility declaration. The
  page source is in `site/`; after you edit `PRIVACY.md`, run
  `python3 site/build_page.py` and deploy the `site/manifest.json` manifest
  again.
- `STORE_LISTING.md` — name, 80-character short description, full description
  (English and Bangla), feature list and Play permission justifications.
- `TEST_CHECKLIST.md` — one combined phone test checklist, Bangla then English.

---

## 5h. New logo icon (version 1.9)

- The launcher icon is now Yasin's own AETHER picture (the sleeping white robot
  on the glowing letter A). `icon-tools/gen_icons.py` makes the icons from
  `aether-logo.jpg` (1254x1254).
- Adaptive icon (`mipmap-anydpi-v26/ic_launcher.xml` and `ic_launcher_round.xml`)
  uses `@drawable/ic_launcher_foreground` (WebP: mdpi 108, hdpi 162, xhdpi 216,
  xxhdpi 324, xxxhdpi 432 px) on `@color/ic_launcher_background` (#000005).
  The logo fills 66 of 108 dp, so the robot and the letter A stay inside the
  safe zone for circle and squircle masks.
- Legacy square `mipmap-*/ic_launcher.webp` (48/72/96/144/192 px) and round
  `mipmap-*/ic_launcher_round.webp` come from the same picture.
- In the app the logo shows in the Chat, Agents and Settings top bars, the
  first-run welcome screen and the Privacy card, from one small WebP
  (`drawable-xxhdpi/ic_logo.webp`, 360 px). The notification small icon
  (`drawable/ic_stat.xml`) is a white letter A silhouette.
- Version is 1.9 (versionCode 10). No feature changed.

---

## 5i. Version 1.10 (models, errors, voice, video, settings)

- Version is 1.10 (versionCode 11). Same package `com.yasin.assistant`. Every
  feature from 1.0 to 1.9 stays.
- New default AI models: Gemini `gemini-3.5-flash-lite`, Groq `openai/gpt-oss-120b`.
  Old saved names are replaced automatically at start. Gemini and Groq model
  names can be edited in Settings > AI models and keys.
- Gemini 3 `thought_signature`: the app now keeps the signature from every tool
  call and sends it back unchanged. If a call has none, a safe placeholder is
  sent. If Gemini still returns a 400 about `thought_signature`, the app retries
  once with thinking off, then uses the next provider. The error never shows in
  chat.
- Automatic fallback: Gemini -> Groq -> OpenAI when keys are saved. Each provider
  is tested in turn; a missing model is replaced with a working one and saved.
  If all fail, chat shows one short Bangla or English line and tries again.
  No HTTP codes, stack traces or "server problem" text is shown.
- "Test key" buttons in Settings for Gemini, Groq, OpenAI, ElevenLabs and
  Gemini TTS. Results are short words: key works, key empty, key wrong, model
  name wrong, limit reached, or no internet.
- Voice: the phone's built-in TTS voice is never used. AETHER speaks only with
  ElevenLabs (default Laura voice `FGY2WhTYpPnrIDTdsKH5`, model
  `eleven_multilingual_v2`, `bn` language code for Bangla) or Gemini TTS as
  fallback. New voice speed slider (0.70 to 1.20, default 0.88 slow and
  natural) applies to chat, live call, team call and caller announce.
- ElevenLabs Voice Design: in Settings > Voice engine write a voice
  description and tap "Create voice". The first preview is saved as AETHER's
  voice. Needs an ElevenLabs key that supports Voice Design.
- Accessibility and permissions: the app reads the real service state (fresh
  from the phone), opens the accessibility settings page when the service is
  really off, and never claims "accessibility is off" or "LinkedIn missing"
  unless its own check says so. LinkedIn (`com.linkedin.android`) and other
  installed apps are found by name or package; if the app is truly absent the
  browser opens linkedin.com.
- Settings contrast: every label, value, description, radio text and switch
  now uses light text on the dark background. The red "No voice data for that
  gender" line is gone; a calm note explains the voice options.
- Chat is lighter: messages have stable keys, no per-message animation, and the
  pulsing effects are small parts of the screen. Long chats send only recent
  turns to the AI. Long-press a message to copy it. The bin icon starts a new
  chat.
- Attach button (paperclip) next to the mic: pick an image or a video. You see
  a small thumbnail in chat. Images are described by the vision model. Videos
  are analysed by frames and sound (sound needs a Gemini key); the summary is
  kept for editing help such as CapCut steps. Images can also be shared to
  AETHER from Gallery.
- YouTube control: after a search AETHER taps the first real video result (not
  an ad or Shorts), waits for the player, taps Skip ad, and only reports
  playing when the pause button or progress bar is visible. It tries the next
  result if needed. New actions: play/pause, next/previous, seek, read the
  current title, and summarise the video.
- Live call: all call paths are guarded; missing mic, speech service or voice
  key shows one short line and never crashes. The call works with a Gemini or
  Groq key and no ElevenLabs key (Gemini voice is used for speaking).
- Build note: release lint (`lintVitalRelease`) was skipped in the cloud build
  because the 4 GB build machine ran out of memory during lint; Kotlin compile
  and release R8 minify both passed.

---

## 6. What works and what Android blocks

Works:
- Open apps, open settings pages, open web pages, search the web.
- Read the screen, tap buttons, type text (when a text field is focused),
  press back/home, scroll. Needs the accessibility service.
- Set alarms and reminders (reminder shows a notification).
- Calls by name or number: opens the dialer (or calls directly if you gave
  call permission), only after you confirm. Android does not let the app speak
  into the call audio, so AETHER dials and you talk.
- SMS, WhatsApp, Messenger, Telegram and Instagram DM: opens the app and chat,
  types the message, confirms with you, then taps send. App screens change
  often; if a button is not found, the chat stays open and you tap send.
- Gmail compose, YouTube upload, Facebook/TikTok/Instagram posts and comments,
  office files (CSV/TXT in Downloads/AETHER opened in Excel, Sheets, Word or
  Docs), ride apps (Pathao, Uber, Rapido) with fare shown before booking.
- Camera look: one photo, read by a vision model, then deleted.
- Voice wake by name: only on an unlocked phone with screen on, approximate
  voice check (pitch) plus passphrase, visible notification, battery cost.
- AETHER starts conversations: greetings, check-ins and charger comment. In
  the background they arrive as notifications and speak when tapped.
- Agent memory with review and reset; optional Telegram result updates.
- Self-retry: up to 3 ways before reporting a failure.
- Clients list with status, notes and follow-up reminders; payment details in
  Settings; Client Manager agent pipeline; HTML invoice in Downloads/AETHER.
- Evening daily report from local data (notification, spoken when tapped).
- Backup and restore as one local JSON file, keys off by default.
- Video analysis: frames to the vision model, sound only with Google Gemini,
  result in chat and as a text file in Downloads/AETHER.
- Free video download for direct file links, with plain failure messages for
  sites that block downloads.
- CapCut editing by screen automation (experimental, off by default, confirm
  before trim and export).
- Agent team 1.5: every agent uses every tool in chat, live call and team
  call by voice; lessons and suggested instruction updates reviewed by you;
  Marketer and Coder agents plus templates; `write_code` to Downloads/AETHER;
  voice per agent and per persona; starred agents and personas.
- Social tools 1.6: read recent comments/notifications and draft replies in
  your style; comment or reply on a post/video by search words or link;
  uploads to TikTok, YouTube (video and Shorts), Facebook (post, reel, story)
  and Instagram (post, reel) through one path; like, follow, subscribe and
  save only when you ask. Everything asks on the confirmation card first.
  Social download links keep failing honestly with nothing saved.
- Tools 1.7: website builder (`website`: template, write, preview, list,
  hosting honesty) in Downloads/AETHER/websites/<name>/ with a Web Builder
  agent and Website template; OpenAI (ChatGPT) and Anthropic (Claude) API
  providers; browser helper for chatgpt.com / claude.ai in Chrome;
  `video_control` (open, YouTube search, play/pause, next/previous, seek,
  volume); `screen_watch` screenshot reading only with your consent;
  announce caller, optional missed-call auto-SMS and call notes; optional
  Termux commands (off by default, confirmation card first).
- 1.8: final review with crash and Android 14 fixes, Privacy card in Settings
  (10 languages), `PRIVACY.md`, `STORE_LISTING.md`, `TEST_CHECKLIST.md`,
  optional real upload key for an `.aab` (section 5g), HTTPS only for internet
  providers.

Approximate or limited (check on the phone):
- Accessibility flows for YouTube upload, social posts/reels/comments and ride
  booking depend on those apps' current screens. They are best-effort: AETHER
  reports where it stopped and you finish that step by hand.
- Ride fares and driver availability depend on the app and your location; apps
  must be installed and logged in. AETHER never pays.
- Voice matching is approximate, not security-grade.
- Camera look needs a vision-capable model; a text-only model returns an error
  that says so.

Blocked by Android (no app can do these):
- Banking and payment apps hide their screens from accessibility. This app
  also blocks them on purpose.
- Password and PIN fields. The app refuses to type in them.
- Silent SMS sending without making the app your SMS app. This app does not do
  that on purpose.
- The assistant cannot act while the phone is locked; the wake listener does
  not run on the lock screen either.
- Android does not let any app speak into a phone call audio stream.
- The emulator and other screenshots cannot show the accessibility service in
  action; test it on a real phone.

---

## 7. Privacy

- The API key is stored in EncryptedSharedPreferences, encrypted with a
  Keystore key. It is never hardcoded and never logged.
- The key goes only to the base URL you enter in Settings.
- Chat history stays on the phone in the app's private files.
- Screen text is sent to the provider you chose only when the model asks to
  read the screen as part of a task.
- The app uses plain HTTP only for local servers (`localhost`, `127.0.0.1`,
  `10.0.2.2`). Other `http://` addresses are blocked; use `https://` for
  internet providers. The full policy is in `PRIVACY.md` (English and Bangla)
  and in Settings > Privacy.
- The Telegram bot token and chat id are stored encrypted with the same method.
  Telegram messages go only to api.telegram.org when you turn updates on.
- The wake listener keeps the microphone in use only while the switch is on and
  the screen is unlocked; it saves one pitch number, not audio recordings.
- Camera photos for `look_camera` go to your AI provider once, then are deleted
  from the app cache.
- Payment details are stored encrypted on the phone and sent only to your AI
  provider and to people you approved. AETHER never asks for card numbers,
  PINs or OTPs.
- The backup file is plain JSON in Downloads/AETHER. With "Include keys" off
  (the default) it has no API keys. Keep the file safe and delete it when you
  do not need it.
- Video analysis: up to 8 small frames (and a 90-second audio clip with Gemini
  only) go to your AI provider; the audio copy is deleted right after.
- Downloaded videos are saved only to Downloads/AETHER on the phone.
- Voice choices, starred personas, agent lessons and instruction suggestions
  stay on the phone and are kept in the backup/restore file.
- Code files from `write_code` are plain text saved in Downloads/AETHER; only
  `.html` files are opened in the browser, and only when the tool runs.
- Social tools read only the text visible on the app screen at that moment,
  only when you ask for a social action. Draft reply text stays in the chat on
  the phone; nothing is posted, liked, followed, subscribed or saved without
  your yes on the confirmation card.
- Screen watch sends one screenshot to your AI provider only when you turned
  on its consent switch and asked for it; AETHER does not save the image.
  Call notes stay in the app's private files on the phone and in the backup.
  Termux commands run only when you turned the switch on, and you approve the
  exact command on the confirmation card.
- There are no ads, analytics or crash-reporting services.
- 1.8: privacy policy in `PRIVACY.md`, the Privacy card in Settings, and a
  Play permission justifications draft in `STORE_LISTING.md`.

---

# বাংলা ইনস্টল গাইড

ইয়াসিন সহকারী একটি ব্যক্তিগত AI অ্যাপ। আপনি নিজের API কী দেন, তারপর বাংলায়
কথা বলতে বা লিখতে পারেন। এটি ফোনের কাজও করে: অ্যাপ খোলে, স্ক্রিন পড়ে, ট্যাপ
করে, লেখে, অ্যালার্ম দেয়, অনেক অ্যাপে মেসেজ পাঠায়, ইমেইল লেখে, সোশ্যাল অ্যাপে
পোস্ট করে, অফিস ফাইল বানায়, রাইড বুক করে আর ক্যামেরা দিয়ে দেখে।
কিছু পাঠানো, পোস্ট করা, প্রকাশ করা, কল করা বা বুক করার আগে এটি সবসময় একটা
নিশ্চিতকরণ কার্ড দেখিয়ে আপনার হ্যাঁ পাওয়ার জন্য অপেক্ষা করে।

এই অ্যাপটি **Play Store-এ নেই**। APK ফাইল দিয়ে হাতে ইনস্টল করতে হয়।

## ১. APK বানানো

Java 17 আর Android SDK লাগবে (Android Studio ইনস্টল করলে দুটোই আসে)।

```bash
./gradlew assembleDebug
```

APK এখানে থাকবে: `app/build/outputs/apk/debug/app-debug.apk`

ছোট APK চাইলে (প্রায় ১.৫ MB): `./gradlew assembleRelease` — ফাইল
`app/build/outputs/apk/release/app-release.apk`। এটি অনেক ছোট, তাই ফোনে এটিই
ব্যবহার করুন। `dist/` ফোল্ডারে ১.১২ ভার্সনের দুটো APK আছে: `aether-1.12-release.apk`
আর `aether-1.12-debug.apk`।

## ২. Vivo Y03t-এ (Android 14, Funtouch OS) ইনস্টল

1. APK ফাইলটি ফোনে কপি করুন (কেবল দিয়ে বা নিজেকে পাঠিয়ে)।
2. ফাইল ম্যানেজার দিয়ে APK-তে ট্যাপ করুন।
3. "এই সোর্স থেকে ইনস্টল করুন" চালু করুন, তারপর **Install** চাপুন।
4. Play Protect সতর্কতা দেখালে **More details > Install anyway** চাপুন।
5. হোম স্ক্রিন থেকে **AETHER** খুলুন।

## ৩. API কী দেওয়া

1. অ্যাপে **গিয়ার** (সেটিংস) আইকনে ট্যাপ করুন।
2. **API কী সেট করুন** চাপুন।
3. প্রোভাইডার বাছুন। ফ্রি অপশন আছে: **OpenRouter** (নামের শেষে `:free`),
   **Groq**, **Google Gemini**, **Together AI**। অথবা **Custom endpoint**।
4. **API কী** বাক্সে কী পেস্ট করুন।
5. **সংযোগ পরীক্ষা করুন** চাপুন। "OK"-এর মতো উত্তর আসবে।
6. **সেভ করুন** চাপুন।

আপনার কী শুধু ফোনেই থাকে, Android Keystore দিয়ে এনক্রিপ্ট করা ফাইলে। কী শুধু
আপনি যে প্রোভাইডার বাছেছেন তার কাছেই যায়। অ্যাপে কোনো অ্যানালিটিক্স নেই।

অ্যাপের UI ভাষা ১০টি। সেটিংস থেকে বাছুন: **ফোনের ভাষা**, বাংলা, English,
हिन्दी, اردو, العربية, Español, Français, Bahasa Indonesia, 中文, Русский।
**ফোনের ভাষা** মানে বাংলা ফোনে বাংলা, অন্য ফোনে English। সহকারী সাধারণত অ্যাপের
ভাষায় উত্তর দেয়। আপনি অন্য ভাষায় লিখলে সেই ভাষায় উত্তর দেয়। ভয়েস ইনপুট আর
ভয়েস উত্তরও একই ভাষায় হয়।

### প্রথমবারের স্বাগতম

ইনস্টলের পর প্রথমবার অ্যাপ খুললে AETHER কথা বলে স্বাগতম জানাবে আর ধাপে ধাপে
সেটআপ করাবে: API কী, ওভারলে, অ্যাক্সেসিবিলিটি, মাইক্রোফোন আর ব্যাটারি। প্রতি ধাপের
পরে **Next** চাপুন, বা পরে করতে চাইলে **Skip**।

সঙ্গে সঙ্গে AETHER ফোন স্ক্যান করে একটা **ডিভাইস প্রোফাইল** সেভ করে: Android
ভার্সন, RAM, স্টোরেজ, স্ক্রিন, স্পিচ আর TTS ভাষা, ওভারলে ও অ্যাক্সেসিবিলিটির
অবস্থা, ডিফল্ট ব্রাউজার, আর কোন অ্যাপ ইনস্টল আছে (WhatsApp, Gmail, YouTube,
Facebook, TikTok, Instagram, Messenger, Telegram, Excel, Sheets, Word, Docs,
Chrome ইত্যাদি)। সেটিংসে প্রোফাইল দেখা যায়। AETHER AI-কে এর ছোট সারসংক্ষেপ পাঠায়,
যাতে ফোনের ক্ষমতা আর Vivo, MIUI, One UI বা সাধারণ Android-এর নিয়ম বুঝে কাজ করতে
পারে। কিছু না থাকলে প্রোফাইল কার্ডে সহজ ভাষায় লেখা থাকে কী ইনস্টল বা চালু করতে হবে।

## ৪. ফোনের অনুমতি (Vivo-তে অবশ্যই করুন)

**সেটিংস > ফোন সেটআপ** থেকে ধাপগুলো করুন। Funtouch OS ব্যাকগ্রাউন্ড অ্যাপ বন্ধ
করে দেয়, তাই Vivo-র ধাপগুলো জরুরি।

- **অ্যাক্সেসিবিলিটি**: **খুলুন** চাপুন > Downloaded apps > AETHER >
  সুইচ চালু করুন > Allow। এটা স্ক্রিন পড়া, ট্যাপ আর টাইপের জন্য দরকার।
- **অন্য অ্যাপের ওপরে বাটন**: **অনুমতি দিন** চাপুন > সুইচ চালু করুন। তারপর
  অ্যাপে ফিরে **ফ্লোটিং বাটন** চালু করুন। আলোকিত গোল বাটন যেকোনো স্ক্রিনে থাকবে।
  একবার ট্যাপ করলে বাটনটি বড় হয়ে AETHER পিল হবে। আবার ট্যাপ করলে অ্যাপ খুলে কথা
  শোনা শুরু করবে। ৩ সেকেন্ড পরে পিল নিজে থেকে ছোট হয়ে যাবে। টেনে সরাতে পারেন।
- **এজ গ্লো**: AETHER ফোনের কাজ করলে (অ্যাপ খোলা, স্ক্রিন পড়া, ট্যাপ, টাইপ,
  হোয়াটসঅ্যাপ পাঠানো) স্ক্রিনের চারপাশে আলোর বর্ডার ঘুরতে থাকবে। এটি স্পর্শ
  আটকায় না। সেটিংসের **কাজের সময় এজ গ্লো** সুইচ দিয়ে বন্ধ করা যায়। এর জন্য
  একই ওভারলে অনুমতি লাগে।
- **মাইক্রোমাইক**: অনুমতি দিন। ভয়েস ইনপুটের জন্য দরকার।
- **নোটিফিকেশন**: অনুমতি দিন। রিমাইন্ডারের জন্য দরকার।
- **সরাসরি কল** (ইচ্ছা হলে): অনুমতি দিলে আপনি নিশ্চিত করার পরে সহকারী নিজে কল
  করবে। না দিলে ডায়ালার খুলে নম্বর বসিয়ে দেবে, আপনি কল বাটনে চাপবেন।
- **ক্যামেরা** (ইচ্ছা হলে): শুধু ছবি দেখার কাজের জন্য ("এটা দেখো" / look_camera)।
  না দিলে সহকারী স্পষ্ট বলে ক্যামেরার অনুমতি বন্ধ আছে।
- **কন্টাক্ট** (ইচ্ছা হলে): "মাকে কল করো" বা "রহিমকে SMS দাও" নাম ধরে নম্বর
  খুঁজতে দেয়। না দিলে সহকারী নম্বর চাইবে।
- **ব্যাটারি অপটিমাইজেশন বন্ধ**: **খুলুন** > Allow।
- **Vivo অটোস্টার্ট**: Settings > Battery > Background power consumption
  management-এ AETHER-এর জন্য অনুমতি দিন। **i Manager > App manager >
  Autostart**-এ চালু করুন। Settings > Apps > AETHER > Battery-তে
  **Unrestricted** দিন। Recent apps-এ অ্যাপটি **Lock** করুন।

ফ্লোটিং বাটন কয়েক ঘণ্টা পরে হারিয়ে গেলে অ্যাপ একবার খুলে সুইচ বন্ধ-চালু করুন।

## ৫. ব্যবহার

- লিখে কথা বলতে চ্যাট বাক্সে লিখে পাঠান।
- মাইক আইকনে ট্যাপ করুন। AETHER শোনার সময় মাইকের চারপাশে আর ইনপুট বাক্সে আলোর
  রিং স্পন্দিত হবে। থামাতে আবার মাইকে ট্যাপ করুন। ভয়েস চেনার জন্য ফোনে **Google**
  অ্যাপ থাকতে হবে। ভাষা অ্যাপের ভাষা অনুযায়ী হয়।
- জবাব শুনতে ওই ভাষার TTS ভয়েস লাগে। বাংলার জন্য: Settings > Accessibility >
  Text-to-speech output > Google Speech Services > Install voice data > বাংলা।
  ঠিক হলে সেটিংসে "ভয়েস তৈরি" দেখাবে।
- ফ্লোটিং বাটন: যেকোনো স্ক্রিনে গোল বাটনে ট্যাপ করুন। সেটি পিল হয়ে বড় হবে।
  আবার ট্যাপ করলে AETHER খুলে কথা শোনা শুরু করবে।
- সহকারী কাজ করছে তখন থামাতে X বাটনে ট্যাপ করুন।

### চেহারা আর লাইভ অ্যানিমেশন

AETHER-এর চেহারা অন্ধকার, ভবিষ্যতের মতো; সায়ান, বেগুনি আর গোলাপি আলোর রং
আছে। চ্যাট বাবল সরে এসে দেখা দেয়। মডেল ভাবতে থাকলে তিনটি বিন্দু লাফায়।
ফোনের কাজ চললে ছোট স্টেটাস লাইন স্পন্দিত হয়। বাটন চাপলে ছোট হয় আর জ্বলে ওঠে।
সেটিংসের অংশগুলো একটার পর একটা দেখা দেয়। স্ক্রিনগুলো সরে আসে। সবই Compose
অ্যানিমেশন দিয়ে করা, আলাদা কোনো লাইব্রেরি নেই।

উদাহরণ: "হোয়াটসঅ্যাপ খুলে দাও", "স্ক্রিনে কী লেখা আছে পড়ে শোনাও",
"সকাল ৭টায় অ্যালার্ম দাও", "১০ মিনিট পরে পানি খাওয়ার কথা মনে করিয়ে দিও",
"মাকে হোয়াটসঅ্যাপে বলো আমি বাসায় আসছি" (আগে অনুমতি চাইবে)।

### ১.২-এর ফোনের কাজ (সবগুলোতে আগে অনুমতি)

নিচের প্রতিটি কাজের শেষ ধাপে (পাঠানো, পোস্ট, প্রকাশ বা বুক করার ঠিক আগে) AETHER
একটা **নিশ্চিতকরণ কার্ড** দেখায় — কী পাঠানো বা বুক হবে তা লেখা থাকে। আপনি না
বললে কিছুই বাইরে যায় না।

- **যেকোনো কন্টাক্টে মেসেজ** (`send_message`): SMS, WhatsApp, Messenger,
  Telegram, Instagram DM। নাম বা নম্বর দিন। AETHER অ্যাপ খুলে কন্টাক্ট খুঁজে
  চ্যাট খোলে, মেসেজ লেখে, তারপর Send-এ থেমে অনুমতি চায়। হ্যাঁ বললে Send চাপে।
  অ্যাপ না থাকলে স্পষ্ট বলে দেয়।
- **Gmail** (`compose_email`): To, Subject, Body বসিয়ে Gmail খোলে। অনুমতি
  দিলে Send চাপে; না দিলে ড্রাফট থেকে যায়।
- **YouTube** (`youtube_upload`): Create > Upload খুলে প্রথম ভিডিও বাছাই করে,
  টাইটেল, বর্ণনা আর ট্যাগ বসায়, শেষ ধাপে গিয়ে Publish-এর আগে অনুমতি চায়।
  YouTube-এর স্ক্রিন প্রায়ই বদলায়; বাটন না পেলে কোথায় থেমেছে জানায়, আপনি হাতে
  শেষ করবেন।
- **Facebook, TikTok, Instagram** (`make_post`): পোস্ট বা রিল বানায়, বা স্ক্রিনে
  খোলা পোস্ট/ভিডিওতে কমেন্ট করে। Post/Share-এর আগে কার্ড দেখায়।
- **কল** (`make_call`): নাম ধরে (Contacts অনুমতি লাগে) বা নম্বর দিয়ে কল। Android
  কোনো অ্যাপকে কলে কথা বলতে দেয় না, তাই AETHER ডায়াল করে আর আপনি কথা বলেন।
- **অফিস** (`office_write`): CSV (Excel / Google Sheets) বা TXT (Word / Google
  Docs) ফাইল `Downloads/AETHER`-এ সেভ করে সেই অ্যাপে খোলে। সেটিংসে দেখা যায়
  ফোনে কোন অফিস অ্যাপ আছে।
- **রাইড** (`book_ride`): Pathao, Uber বা Rapido। অ্যাপ খুলে পিকআপ আর ড্রপ বসায়,
  বাইক/অটো/কার বাছে, স্ক্রিন থেকে ভাড়া পড়ে কার্ডে দেখায়। হ্যাঁ বললে Book চাপে।
  ভাড়া আর গাড়ি পাওয়া অ্যাপ ও জায়গার ওপর নির্ভর করে; অ্যাপ ইনস্টল আর লগইন করা
  থাকতে হবে।
- **ক্যামেরা দিয়ে দেখা** (`look_camera`): ফোনের ক্যামেরা খুলে একটা ছবি (সামনে বা
  পেছনে) তুলে AI মডেলকে পাঠায় আর সেটা দেখে উত্তর দেয় — সাইন, কাগজ, চারপাশ।
  Camera অনুমতি আর ছবি বোঝা মডেল লাগে (যেমন `gpt-4o-mini`, `gemini-2.5-flash`)।
  ছবি কাজ শেষে সাথে সাথে মুছে যায়।
- **নিজে আবার চেষ্টা**: কোনো কাজ ব্যর্থ হলে AETHER অন্য উপায়ে (অন্য বাটনের লেখা,
  অন্য টুল) ৩ বার পর্যন্ত চেষ্টা করে, তারপর কী কাজ করেছে স্পষ্ট জানায়।

### কমান্ড দিয়ে গল বদল

**"ছেলের গলায় বলো"** বা **"মেয়ের গলায় বলো"** (বা "male voice" / "female
voice") বললে বা লিখলে AETHER ফোনের TTS-এর ছেলের/মেয়ের ভয়েস বেছে নেয় আর সেটা
সেভ করে। ফোনে ওই গলের ভয়েস না থাকলে জানায় আর Settings > Accessibility >
Text-to-speech > Install voice data থেকে ভয়েস ডেটা নামাতে বলে। ElevenLabs বা
Gemini TTS-এ কাস্টম ভয়েস আইডি না দিলে মিলিয়ে ছেলে/মেয়ের ভয়েস ব্যবহার হয়।
সেটিংসে Default / Female / Male-ও বাছা যায়।

### নাম ধরে ভয়েসে ডাকা

**সেটিংস > নাম ধরে ভয়েসে ডাকা**। চালু করলে AETHER তার নাম "AETHER" আর আপনার
পাসফ্রেজ (ডিফল্ট "ইয়াসিন", বদলানো যায়) শোনার জন্য অপেক্ষা করে। ফোন আনলক আর
স্ক্রিন জ্বলা থাকলে এক বাক্যে দুটো বলুন, যেমন "AETHER ইয়াসিন"। AETHER তখন খুলে
গিয়ে শোনে আর গলায় উত্তর দেয়।

- **শুধু আপনার গল**: আগে আপনার গল এনরোল করুন — একটা পুরো বাক্য ৩ বার বলুন।
  AETHER শুধু একটা আনুমানিক পিচ সংখ্যা ফোনে রাখে (রেকর্ডিং নয়)। ডাক শুনলে
  তখনকার পিচ প্রোফাইলের সাথে মেলে; অনেক আলাদা গল বাদ দেয়।
- **সৎ কথা**: ফোনের গল মেলানো **আনুমানিক, নিরাপত্তার জন্য নয়**। কাছাকাছি গল
  বা রেকর্ডিং পার হয়ে যেতে পারে। পাসফ্রেজই আসল রক্ষা।
- এটা একটা **ফোরগ্রাউন্ড সার্ভিস** হিসেবে চলে, নোটিফিকেশনে দেখা যায় ("ভয়েস
  ওয়েক শুনছে")। **ব্যাটারি বেশি লাগে**, কারণ মাইক আর স্পিচ চেনা সবসময় প্রস্তুত
  থাকে। সুইচ বন্ধ করলে থেমে যায়।
- **লক স্ক্রিনে কাজ করে না**, আর AETHER খোলা থাকলে থেমে থাকে।
- Microphone আর Notification অনুমতি লাগে। Google অ্যাপ থাকতে হবে। Vivo-তে
  ব্যাকগ্রাউন্ড ব্যাটারি অনুমতি দিন (৪.৫ আর ৪.৬ দেখুন)।

### AETHER নিজেই কথা শুরু করে

**সেটিংস > AETHER নিজেই কথা শুরু করবে**। চালু থাকলে দিনের বিভিন্ন সময়ে শুভেচ্ছা
জানায় (সকাল, দুপুর, সন্ধ্যা, রাত), প্রতি N মিনিটে (কমপক্ষে ১৫, ডিফল্ট ৯০) খোঁজ
নেয়, আর চার্জার লাগালে মন্তব্য করে। অ্যাপ বন্ধ থাকলে নোটিফিকেশন দেয়; তাতে ট্যাপ
করলে AETHER খুলে কথাটা বলে (ভয়েস উত্তর চালু থাকতে হবে)। সময় একটু দেরিতে হতে
পারে। ডিফল্টে বন্ধ।

### মানুষের মতো কথা আর মুড

AETHER এখন মানুষের মতো কথা বলে: ছোট উষ্ণ বাক্য, ছোট প্রতিক্রিয়া, না চাইলে
রোবটের মতো তালিকা নয়। এর সুর মুহূর্ত অনুযায়ী বদলায় — খুশি, দুষ্টু, যত্নশীল,
শান্ত বা গম্ভীর — আর আপনার কথার ভাষা ও সুর থেকে আপনার মুড বোঝে। সব ভাষায় আর
সব ব্যক্তিত্বেই কাজ করে।

### এজেন্টের স্মৃতি

প্রতিটি এজেন্ট আগের কাজ থেকে ছোট নোট ফোনের `agent_memory.json`-এ রাখে (শেষ
১২টি)। কাজের সময় এজেন্ট `remember_note` দিয়ে শিক্ষা সেভ করতে পারে, আর পরের
কাজে আগে সেগুলো পড়ে। **এজেন্ট** ট্যাবে কারও **স্মৃতি** চাপলে নোটগুলো দেখা যায়,
**স্মৃতি মুছুন** চাপলে মুছে যায়।

এজেন্টরা নিজেদের নির্দেশনা বদলানোর প্রস্তাবও দিতে পারে। কাজের পর এজেন্ট
`suggest_instruction` দিয়ে আরও ভালো নির্দেশনা আর ছোট কারণ জানায়। প্রস্তাবটি
**এজেন্ট** ট্যাবের ওপরের কার্ডে (আর এজেন্টের গায়ে "আপডেট অপেক্ষায়" চিহ্ন)
অপেক্ষা করে। **দেখুন** চেপে **Accept** বা **Reject** করুন। আপনি মেনে না নিলে
কিছুই বদলায় না। **Edit**-এ এজেন্টের এখনকার নির্দেশনা দেখা ও বদলানো যায়;
বিল্ট-ইন এজেন্টে **ডিফল্টে ফিরিয়ে নিন** আছে (আগের নাম, ভূমিকা, নির্দেশনা;
শিক্ষা আর অপেক্ষমাণ প্রস্তাব মুছে যায়)।

### টেলিগ্রাম আপডেট (ইচ্ছা হলে)

**সেটিংস > টেলিগ্রাম আপডেট**। ডিফল্টে বন্ধ। @BotFather দিয়ে বট বানিয়ে বট টোকেন
নিন, আর চ্যাট আইডি নিন (যেমন @userinfobot থেকে)। দুটো পেস্ট করে সেভ করুন।
টোকেন API কী-র মতো এনক্রিপ্ট করে রাখা হয়। **সময়সূচি দেওয়া এজেন্ট** (নোটিফিকেশন
থেকে ট্যাপ করে চালালে) শেষ হলে AETHER ফলাফল আপনার টেলিগ্রাম চ্যাটে পাঠায়। চ্যাট
ট্যাব থেকে চালালে টেলিগ্রামে যায় না।

## ৫খ. ব্যবসার কাজ (ভার্সন ১.৩)

এই অংশের সব কাজেও **নিশ্চিতকরণ কার্ড** লাগে: আপনার হ্যাঁ ছাড়া কোনো মেসেজ,
ইমেইল, শেয়ার, ব্যাকআপ বা রিস্টোর হয় না। কার্ড এখন সব ট্যাবের ওপরে ভাসে, তাই
সেটিংস আর এজেন্ট ট্যাবেও দেখায়।

### সেটিংসে পেমেন্টের তথ্য

**সেটিংস > পেমেন্টের তথ্য**: আপনার bKash / Nagad / ব্যাংক / PayPal / Stripe
লিংক সাধারণ লেখায় লিখে **সেভ** চাপুন। এটি API কী-র মতোই এই ফোনে এনক্রিপ্ট করে
রাখা হয়। AETHER আপনার হ্যাঁ নিয়ে এগুলো মেসেজে বা ইনভয়েসে বসায়। নিজে থেকে
কোনো পেমেন্ট নম্বর বানায় না।
**নিরাপত্তার নিয়ম:** AETHER কখনো কার্ড নম্বর, PIN, OTP, CVV বা পাসওয়ার্ড চায় না,
কেউ চাইলে স্পষ্টভাবে নিষেধ করে। পেমেন্টের তথ্যের বাক্সে কখনো কার্ড নম্বর, PIN
বা OTP লিখবেন না।

### ক্লায়েন্ট সেকশন (এজেন্ট ট্যাব)

**এজেন্ট** খুলে ওপরে **ক্লায়েন্ট** চাপুন। প্রতিটি ক্লায়েন্টের থাকে: নাম, প্ল্যাটফর্ম
(WhatsApp, Fiverr, Facebook...), অবস্থা (`new`, `quoted`, `working`, `delivered`,
`paid`), নোট আর পরের ফলো-আপ তারিখ (`YYYY-MM-DD`)। **নতুন ক্লায়েন্ট** দিয়ে যোগ
করুন, **বদলান** দিয়ে বদলান (অবস্থার বাটনে চাপলে অবস্থা বদলায়), **ড্রাফট মেসেজ**
চাপলে চ্যাট বাক্সে ফলো-আপের ড্রাফট বসে (নিজে থেকে পাঠায় না)।

ক্লায়েন্টের ফলো-আপ তারিখ এলে AETHER নোটিফিকেশন দেয়। তাতে ট্যাপ করলে চ্যাট খুলে
ড্রাফট মেসেজ প্রস্তুত থাকে। দরকার হলে বদলে Send চাপুন; ফোনে সত্যিই পাঠাতে আগের
মতোই অনুমতি কার্ড আসে। তারিখ পার হয়ে গেলে পরদিন সকাল ৯টায় আবার মনে করায়, যতক্ষণ
না ক্লায়েন্ট `paid` হয় বা তারিখ বদলায়। ফলো-আপ অ্যালার্ম ফোন রিস্টার্টে নিজে থেকে
আবার বসে না; রিস্টার্টের পর AETHER একবার খুললেই ঠিক হয়ে যায়।

### Client Manager এজেন্ট (প্রথম মেসেজ থেকে পেমেন্ট)

এজেন্ট ট্যাবে নতুন বিল্ট-ইন এজেন্ট **Client Manager** আছে। এর ধাপগুলো:
১. প্রথম মেসেজ → ক্লায়েন্ট সেভ (`save_client`, অবস্থা `new`)।
২. চাহিদা জিজ্ঞাসা → ২–৩টি ছোট প্রশ্ন (কাজ, সময়, বাজেট)।
৩. দাম আর সময় → পরিষ্কার কোট, অবস্থা `quoted`, ফলো-আপ তারিখ।
৪. ফলো-আপ → উত্তর না এলে ছোট ভদ্র রিমাইন্ডার।
৫. ফাইল ডেলিভারি → নোটসহ অবস্থা `delivered`।
৬. ইনভয়েস → `make_invoice` ফাইল বানায়।
৭. পেমেন্ট ফলো-আপ → দেরি হলে আপনার সেভ করা পেমেন্ট তথ্যসহ রিমাইন্ডার।
৮. পেমেন্ট হয়ে গেলে → আপনি বললে অবস্থা `paid`।

চ্যাটে বলুন, যেমন: "Client Manager, নতুন ক্লায়েন্ট রহিম WhatsApp থেকে লোগো
চায়, দাম ৩০০০ টাকা"। এজেন্ট ক্লায়েন্ট সেভ করে, উত্তর লিখে দেয় আর কিছু পাঠানোর
আগে আপনার হ্যাঁ নেয়।

### ইনভয়েস

`make_invoice` সহজ, প্রিন্টযোগ্য HTML ইনভয়েস `Downloads/AETHER`-এ সেভ করে —
ইনভয়েস নম্বর (INV-তারিখ-সময়), তারিখ, ক্লায়েন্ট, আইটেম, মোট, নোট আর সেটিংসের
পেমেন্ট তথ্য থাকে। আলাদা PDF লাইব্রেরি যোগ করা হয়নি (অ্যাপ হালকা রাখতে); Chrome
দিয়ে HTML ফাইলটি খুলে দেখুন বা Files অ্যাপ থেকে শেয়ার করুন। ইনভয়েসে লেখা
থাকে: কার্ড নম্বর, PIN বা OTP পাঠাবেন না।

### দৈনিক রিপোর্ট

**সেটিংস > দৈনিক রিপোর্ট**: ডিফল্টে চালু, রাত **২১:০০ (৯টা)**-য়ে; ঘণ্টা-মিনিট বদলে
সেভ করুন। সেই সময়ে AETHER ফোনের ডেটা থেকেই রিপোর্ট বানায়: আজ এজেন্টরা কী
করেছে, কী বাকি (খোলা ক্লায়েন্ট, ফলো-আপ দরকার), আর কোনটাতে আপনার হ্যাঁ দরকার
(অপেক্ষমাণ নিশ্চিতকরণ কার্ড)। নোটিফিকেশন আসে। তাতে ট্যাপ করলে চ্যাট খুলে যায় আর
ভয়েস উত্তর চালু থাকলে AETHER রিপোর্টটি পড়ে শোনায়। রিপোর্টের জন্য ইন্টারনেট
লাগে না।

### ব্যাকআপ আর রিস্টোর

**সেটিংস > ব্যাকআপ আর রিস্টোর**:
- **ব্যাকআপ নিন** নিশ্চিতকরণ কার্ডে আপনার হ্যাঁ নেয়, তারপর একটা JSON ফাইল
  (`AETHER_backup_YYYYMMDD_HHMM.json`) `Downloads/AETHER`-এ সেভ করে — সেটিংস,
  এজেন্ট, এজেন্টের স্মৃতি, ক্লায়েন্ট, দৈনিক লগ আর চ্যাট থাকে।
- **কী রাখুন** ডিফল্টে **বন্ধ**। বন্ধ থাকলে API কী, ভয়েস কী আর টেলিগ্রাম টোকেন
  ফাইলে যায় না। চালু করলে সেগুলো সাধারণ লেখায় ফাইলে থাকে, তাই ফাইলটি
  নিরাপদে রাখুন।
- **ফাইল থেকে রিস্টোর** Android-এর ফাইল পিকার খোলে। ব্যাকআপ JSON বেছে কার্ডে
  হ্যাঁ দিলে AETHER সেটিংস আর ডেটা ফিরিয়ে আনে। রিস্টোর আগের ডেটা বদলে দেয়।
- কোনো ক্লাউডে কিছু যায় না। Android 10+ এ ফাইল `Downloads/AETHER`-এ যায়;
  পুরোনো Android-এ অ্যাপের Downloads ফোল্ডারে।

## ৫গ. ভিডিও টুলস (ভার্সন ১.৪)

### ভিডিও বোঝা

১. চ্যাট ট্যাবে ওপরের **প্লে (ভিডিও)** আইকনে ট্যাপ করুন।
২. ফোন থেকে একটা ভিডিও বাছুন। অথবা Gallery / Files থেকে শেয়ার মেনু দিয়ে
   ভিডিওটি **AETHER**-এ শেয়ার করুন।
৩. AETHER সমান সময়ে ৮টা ফ্রেম নেয়, ছোট করে (সর্বোচ্চ ৬৪০ px, JPEG) আপনার AI
   মডেলকে পাঠায়, তারপর চ্যাটে ফলাফল লেখে: ছোট সারাংশ, সময়সহ গুরুত্বপূর্ণ মুহূর্ত,
   কাটের প্রস্তাবিত জায়গা, ৩টা টাইটেল, বর্ণনা, আর ক্যপশন ও হ্যাশট্যাগ।

শব্দ: আপনার প্রোভাইডার **Google Gemini** হলে (সেটিংস > API কী) AETHER প্রথম ৯০
সেকেন্ডের অডিও (শুধু AAC, রি-এনকোড ছাড়া) কপি করে Gemini-কে পাঠায় আর যা শুনেছে
তা যোগ করে। অন্য যেকোনো মডেলে স্পষ্ট বলে শব্দ শোনা যায়নি: অন্য মডেল এখানে
অডিও নেয় না, আর ফোনের স্পিচ রিকগনাইজার ভিডিও ফাইল পড়তে পারে না। মডেল ছবি
দেখতে না পারলে স্পষ্ট বার্তা দিয়ে বিশ্লেষণ ব্যর্থ হয়; `gemini-2.5-flash`,
`gpt-4o-mini` বা OpenRouter-এর ভিশন মডেল ব্যবহার করুন।

মেমোরি: ফ্রেম ছোট করা হয় আর কাজ শেষে সাথে সাথে মুছে ফেলা হয়, তাই ৪ GB ফোন
হালকা থাকে। অডিও অনুরোধের পরে মুছে যায়। ফলাফল চ্যাটে থাকে, আর ডিফল্টে একটা
টেক্সট কপি `Downloads/AETHER`-এ `video_notes_....txt` হিসেবে যায়।
**সেটিংস > ভিডিও টুলস**-এ **ভিডিও নোট Downloads-এ সেভ করুন** সুইচ আছে।

### ফ্রি ভিডিও ডাউনলোড

চ্যাটে বলুন, যেমন: "এই ভিডিও লিংকটা Downloads-এ নামাও"। AETHER নতুন
`download_video` টুলে সাধারণ Android HTTP ব্যবহার করে (আলাদা লাইব্রেরি নেই):

- **সরাসরি লিংক** (mp4, webm, mkv, mov, mp3...) আর যে সাইট ফাইলটা খোলাখুলি
  দেয় সেখানে কাজ করে।
- **YouTube আর একই ধরনের সাইট** ফাইল দেয় না; পাতাটা একটা ওয়েব পেজ হিসেবে
  ফিরে আসে। তখন AETHER স্পষ্ট বলে লিংকটা সরাসরি ফাইল নয় আর সাইটটা ডাউনলোড
  আটকায়। ভান করে না।
- ৪ MB-এর বড় ফাইল বা যার আকার জানা যায় না, সেগুলোর জন্য ডাউনলোড শুরুর আগে
  আকারসহ **নিশ্চিতকরণ কার্ড** আসে। সীমা: ২৫০ MB।
- `Downloads/AETHER`-এ সেভ হয়। ভুল (HTTP 403, 404, টাইমআউট, খালি ফাইল) সহজ
  ভাষায় জানায়। AETHER শুধু ফাইল নামায়, কিছু চালায় না।

### CapCut এডিটিং (পরীক্ষামূলক, ডিফল্টে বন্ধ)

**সেটিংস > ভিডিও টুলস > CapCut এডিটিং (পরীক্ষামূলক)**। এটি **ডিফল্টে বন্ধ**।
AETHER দিয়ে CapCut-এর ধাপ স্ক্রিন পড়ে চালাতে চাইলে চালু করুন। দরকার: CapCut
ইনস্টল, অ্যাক্সেসিবিলিটি সার্ভিস চালু, আর সুইচ চালু।

`capcut_edit` টুলের কাজগুলো: `import_video` (CapCut খুলে New project, প্রথম
ভিডিও বাছাই), `trim`, `add_text` (লেখা টাইপ), `add_music`, আর `export`।
**ট্রিমের আগে** (প্রজেক্ট বদলায়) আর **এক্সপোর্টের আগে** সবসময়
**নিশ্চিতকরণ কার্ড** দেখায়। স্ক্রিন পড়ে "Trim", "Text", "Audio", "Export"
ধরনের বাটনে ট্যাপ করে।

সৎ কথা: এটি **ধীর** (CapCut-এর প্রতি স্ক্রিনে কয়েক সেকেন্ড লাগে) আর
**CapCut-এর বর্তমান স্ক্রিনের ওপর নির্ভর করে**। CapCut প্রায়ই স্ক্রিন বদলায়,
তাই কোনো ধাপ ব্যর্থ হতে পারে; তখন AETHER কোথায় থেমেছে জানায়, আপনি হাতে শেষ
করেন। আপনার আসল ফাইল কখনো বদলায় বা মুছে না: এডিট CapCut প্রজেক্টের ভেতরেই হয়।

### ভাষার কভারেজ

মূল স্ক্রিন: ১০টি ভাষা (১.০ থেকে)। ১.১ থেকে ১.৮-এ যোগ হওয়া স্ক্রিনগুলোতে
(প্রথমবারের স্বাগতম, এজেন্ট, ক্লায়েন্ট, লাইভ কল, ব্যক্তিত্ব, ভয়েস, ভয়েস ওয়েক,
কথা শুরু, টেলিগ্রাম, পেমেন্টের তথ্য, দৈনিক রিপোর্ট, ব্যাকআপ, ভিডিও টুলস,
এজেন্ট টিম ১.৫ লেবেল)
**বাংলা আর English সম্পূর্ণ**। বাকি ৮টি ভাষায় (हिन्दी, اردو, العربية, Español,
Français, Bahasa Indonesia, 中文, Русский) মূল লেবেলগুলো (বাটন, শিরোনাম, অবস্থার
শব্দ) অনূদিত; লম্বা সাহায্য লেখা এ ভাষাগুলোতে English-এ থাকে।

### ব্যক্তিত্ব (Persona)

**সেটিংস > AETHER-এর ব্যক্তিত্ব**: বন্ধুসুলভ, কিউট, গার্লফ্রেন্ড স্টাইল, বা নিজের মতো
(নিজে নির্দেশনা লিখুন)। এটা AETHER-এর কথার ধরন বদলায়। নিরাপত্তার নিয়ম আগের মতোই
থাকে।

### লাইভ কল

চ্যাটের ওপরের **ফোন** আইকনে ট্যাপ করুন। **Call AETHER** মানে হাত ছাড়া কথা;
**Team call** বেছে নিলে এজেন্টরাও থাকে। AETHER শোনে, ভাবে, বলে, আবার শোনে। থামাতে
**End call** চাপুন। উত্তর ছোট রাখা হয়।

### এজেন্ট ট্যাব

নিচের বারে তিনটি ট্যাব: **চ্যাট**, **এজেন্ট**, **সেটিংস**। এজেন্ট ট্যাবে নয়টি
বিল্ট-ইন এজেন্ট: Planner, Freelancer, Social, Mailer, Researcher, Controller,
Client Manager, Marketer, Coder।
**Voice** চেপে সেই এজেন্টের ফোনের ভয়েস (বা বাইরের ভয়েস আইডি) বাছুন।
**☆ তারকা দিন** চাপলে এজেন্ট প্রিয় হয়: তারকা দেওয়া এজেন্ট (★) এজেন্ট ট্যাবে
আর টিম কলের তালিকায় আগে দেখায়। **New agent** খোলার সময় **Marketing
টেমপ্লেট** আর **Coding টেমপ্লেট** বাটন দিয়ে শুরু করা যায়; সেভের আগে সব
বদলানো যায়।
**Run** চাপলে এজেন্ট এখনই চ্যাটে চলে। **Edit** দিয়ে নাম, ভূমিকা, নির্দেশনা বা
সময়সূচি বদলান। **New agent** দিয়ে নিজে বানান। চ্যাটে AETHER-কেও বলা যায়: "এমন
একটা এজেন্ট বানাও যে ..."। AETHER সেটা সাজিয়ে সেভ করার আগে অনুমতি চাইবে।

সময়সূচি দেওয়া এজেন্ট (প্রতি N মিনিটে, কমপক্ষে ১৫) সময় হলে নোটিফিকেশন দেয়।
নোটিফিকেশনে ট্যাপ করলে এজেন্ট চলে।

### টিম কল

টিম কলে AETHER আর বাছাই করা এজেন্টরা একই ভয়েস রুমে থাকে। কোনো এজেন্টের নাম বললে
তাকে জিজ্ঞেস করা হয়। "team", "everyone" বা "সবাই" বললে সবাই এক এক করে উত্তর দেয়।
কাউকে না বললে AETHER উত্তর দেয়। কলে থাকা প্রতিটি এজেন্ট AETHER-এর সব টুল
ব্যবহার করতে পারে আর গলায় উত্তর দেয়। কোনো এজেন্ট কিছু পাঠাতে বা ক্ষতিকর কাজ
করতে চাইলে আগের মতোই নিশ্চিতকরণ কার্ড আসে; কলের সময় কার্ড ভেসে থাকে, আপনি
ট্যাপ করে হ্যাঁ বা না দেন। প্রতিটি এজেন্ট আর পার্সোনা নিজের বাছাই করা ভয়েসে
কথা বলে।

### ভয়েস ইঞ্জিন (ইচ্ছা হলে)

**সেটিংস > ভয়েস ইঞ্জিন**: ফোনের TTS ডিফল্ট আর অফলাইনেও চলে। **ElevenLabs** বা
**Gemini TTS** বেছে নিজের ভয়েস কী দিলে আরও সুন্দর ভয়েস পাওয়া যায়। অনলাইন ভয়েস
ব্যর্থ হলে AETHER ফোনের TTS-এ ফিরে যায়। ভয়েস কী-ও API কী-র মতো এনক্রিপ্ট করে
ফোনেই রাখা হয়।

### ভাষার কথা

বিস্তারিত ৫গ অংশের "ভাষার কভারেজ"-এ: মূল স্ক্রিন ১০টি ভাষায়; নতুন
স্ক্রিনগুলো বাংলা আর English-এ সম্পূর্ণ, বাকি ৮টি ভাষায় মূল লেবেল অনূদিত আর
বাকিটা English।

## ৫ঘ. শক্তিশালী এজেন্ট টিম (ভার্সন ১.৫)

### সব এজেন্ট, সব টুল, গলাতেও

- সব বিল্ট-ইন এজেন্ট আর নিজের বানানো এজেন্ট এখন AETHER-এর **সব** টুল ব্যবহার
  করতে পারে: চ্যাটে, লাইভ কলে আর টিম কলে। আগের মতো এজেন্টপ্রতি আলাদা টুলের
  সীমা নেই।
- টিম কলে এজেন্টের নাম বলুন। সেই এজেন্ট যেকোনো টুল দিয়ে কাজ করে গলায় উত্তর
  দেয়; শোনা আর ফোনের TTS AETHER-এর মতোই। লাইভ কলে এক উত্তরে সর্বোচ্চ ৫ ধাপ
  মডেল চলে; লম্বা কাজের জন্য চ্যাট ব্যবহার করুন।
- কোনো এজেন্ট কিছু পাঠানো, পোস্ট, কল, ডাউনলোড বা মোছার আগে **নিশ্চিতকরণ কার্ড**
  দেখায়। আপনি না বললে সেই কাজ থামে আর আবার চেষ্টা করে না।

### এজেন্ট শেখে, সিদ্ধান্ত আপনার

- প্রতিটি এজেন্টের **শিক্ষা** (কী কাজ করেছে, কী ব্যর্থ হয়েছে) `remember_note`
  দিয়ে সেভ হয়। এজেন্ট কার্ডের **শিক্ষা** চেপে পড়ুন।
- কাজের পর এজেন্ট `suggest_instruction` দিয়ে নিজের জন্য নতুন নির্দেশনার প্রস্তাব
  দিতে পারে। প্রস্তাব **নিজে থেকে কখনো বসে না**। এজেন্ট ট্যাবের ওপরের কার্ডে
  (আর এজেন্টের গায়ে "আপডেট অপেক্ষায়" চিহ্ন) দেখা যায়। **দেখুন** চেপে কারণ,
  নতুন লেখা আর আগের লেখা পড়ে **Accept** (বসে) বা **Reject** (আগেরটাই থাকে) করুন।
- **Edit**-এ প্রতিটি এজেন্টের এখনকার নির্দেশনা দেখা ও বদলানো যায়। বিল্ট-ইন
  এজেন্টে **ডিফল্টে ফিরিয়ে নিন** আগের নাম, ভূমিকা আর নির্দেশনা ফিরিয়ে আনে আর
  শিক্ষা ও অপেক্ষমাণ প্রস্তাব মুছে দেয়।
- ব্যাকআপ আর রিস্টোরে এখন এজেন্টের নির্দেশনা, শিক্ষা, অপেক্ষমাণ প্রস্তাব, ভয়েসের
  পছন্দ আর তারকা দেওয়া পার্সোনাও থাকে।

### মার্কেটিং আর কোডিং এজেন্ট

- বিল্ট-ইন **Marketer**: পোস্টের পরিকল্পনা, ক্যাপশন, হ্যাশট্যাগ আর ৭ দিনের
  কনটেন্ট ক্যালেন্ডার বানায়। `make_post` দিয়ে পোস্ট করে শুধু আপনার হ্যাঁ নিয়ে।
- বিল্ট-ইন **Coder**: নতুন `write_code` টুল দিয়ে ছোট HTML/CSS/JS ফাইল লেখে।
  ফাইল `Downloads/AETHER`-এ সেভ হয়; `.html` ফাইল ব্রাউজারে খুলে যায়। আপনি না
  বললে বাইরের কোনো লাইব্রেরি ব্যবহার করে না।
- **New agent**-এ **Marketing টেমপ্লেট** আর **Coding টেমপ্লেট** বাটন আছে। নিজে
  বা AETHER-কে বলে আগের মতোই যেকোনো এজেন্ট বানানো যায়।

### এজেন্ট আর পার্সোনার আলাদা ভয়েস

- **সেটিংস > ভয়েস**-এ এখন **AETHER আর প্রতিটি পার্সোনার ভয়েস** আছে (AETHER
  ডিফল্ট, বন্ধুসুলভ, কিউট, গার্লফ্রেন্ড স্টাইল, নিজের মতো)। **ভয়েস** চেপে অ্যাপ
  ডিফল্ট, মেয়ের গলা, ছেলের গলা বা এই ভাষার ইনস্টল করা ফোনের ভয়েস বাছুন। বাইরের
  ভয়েস আইডিও লেখা যায়।
- প্রতিটি এজেন্ট কার্ডেও **ভয়েস** বাটন আছে, একই পছন্দ নিয়ে।
- বাছাই করা ফোনের ভয়েস চ্যাটের উত্তর, একা লাইভ কল আর টিম কলে কাজ করে (টিম কলে
  প্রতিটি বক্তার ভয়েস বদলায়)। বাইরের ভয়েস আইডি শুধু সেটিংস > ভয়েস ইঞ্জিনে
  ElevenLabs বা Gemini TTS কী সেভ থাকলে কাজ করে; না থাকলে ফোনের TTS চলে।
- ফোনের Android TTS-এ আপনার ভাষার ছেলে বা মেয়ের ভয়েস না থাকতে পারে। আগে ফোনের
  text-to-speech সেটিংস থেকে ভয়েস ডেটা নামিয়ে নিন।

### প্রিয় (তারকা)

- এজেন্ট কার্ডে **☆ তারকা দিন** আর সেটিংসে পার্সোনার পাশের ☆ চেপে প্রিয় করুন।
  তারকা দেওয়া এজেন্ট (★) এজেন্ট ট্যাবে আর টিম কলের তালিকায় আগে দেখায়। তারকা
  দেওয়া পার্সোনা সেটিংসে আগে দেখায় আর ★ চিহ্ন থাকে।

### সীমা

- লাইভ কলে উত্তর ছোট রাখা হয়। লম্বা কাজ চ্যাটে করুন।
- এজেন্টের নির্দেশনার প্রস্তাব শুধু পরামর্শ; এজেন্ট নিজে নিজের নির্দেশনা বা অ্যাপের
  সেটিংস বদলাতে পারে না।
- নিজের ভয়েস ফোনে ইনস্টল থাকা ভয়েসের ওপর নির্ভর করে। বাইরের ভয়েস আইডি TTS
  প্রোভাইডারের কী আর কোটা অনুযায়ী চলে।
- `write_code` শুধু সাধারণ লেখার কোড ফাইল লেখে (html, htm, css, js, txt, md,
  json, xml, প্রায় ৩০০ KB পর্যন্ত); এটি ফোনে ওয়েব সার্ভার চালায় না।

---

## ৫ঙ. সোশ্যাল টুলস (ভার্সন ১.৬)

AETHER এখন TikTok, YouTube, Facebook আর Instagram-এ মন্তব্য, উত্তর, আপলোড,
লাইক আর ফলোতে সাহায্য করতে পারে। এটি accessibility সার্ভিস আর অ্যাপের স্ক্রিন
ব্যবহার করে (আগের `make_post`-এর মতোই পদ্ধতি)। অ্যাপগুলো ইনস্টল আর লগইন করা
থাকতে হবে, আর accessibility সার্ভিস চালু থাকতে হবে।

**আপনি নিশ্চিতকরণ কার্ডে হ্যাঁ না দিলে কিছুই লেখা, পোস্ট, লাইক, ফলো, সাবস্ক্রাইব
বা সেভ হয় না।** কোনো বাটন বা স্ক্রিন না পেলে AETHER স্পষ্ট বলে কোথায় থেমেছে,
আপনি হাতে শেষ করেন। কাজ হয়েছে বলে কখনো ভান করে না।

### মন্তব্য পড়া আর নিজের স্টাইলে উত্তর তৈরি

- বলেন: "আমার সাম্প্রতিক মন্তব্যগুলো পড়ে আমার স্টাইলে উত্তর তৈরি করো"।
  AETHER `social_inbox` চালায়। অ্যাপের Notifications / Inbox ট্যাব খুলে (সব
  বললে প্রতিটি অ্যাপে) স্ক্রিনে দেখানো লেখা পড়ে, আর আপনার ব্যক্তিত্ব ও সুরে
  প্রতিটি আসল মন্তব্য বা মেনশনের জন্য ছোট উত্তর তৈরি করে।
- উত্তরগুলো চ্যাটে দেখায়। আপনি যে উত্তর মেনে নেন, তার জন্য AETHER
  `social_action` (action `reply`) চালায়: অ্যাপ পোস্ট বা প্রোফাইল খোলে, মন্তব্যের
  ঘর খুঁজে বের করে, ঠিক লেখাটি নিশ্চিতকরণ কার্ডে দেখায়, আর আপনার হ্যাঁ পেলে
  লেখে ও Post/Reply চাপে।
- টুলটি শুধু সেই মুহূর্তে স্ক্রিনে দেখা যাওয়া লেখা পড়ে। কোনো গোপন API বা লুকানো
  তথ্য ব্যবহার করে না।

### পোস্ট বা ভিডিওতে মন্তব্য বা উত্তর

- `social_action`-এ action `comment` বা `reply`, অ্যাপের নাম, আর `query`
  (খোঁজার শব্দ বা আপনি শেয়ার করা লিংক)। AETHER অ্যাপ খুলে খোঁজে, প্রথম মিলে
  যাওয়া পোস্ট বা ভিডিও খোলে, মন্তব্যের ঘর খুঁজে আপনার লেখা নিশ্চিতকরণ কার্ডে
  দেখায়, তারপর আপনার হ্যাঁ পেলে লেখে ও Post/Reply চাপে।
- হাতে পোস্ট খুলেও স্ক্রিনে যা আছে তাতে মন্তব্য চাইতে পারেন (`query` খালি রাখুন)।
- আগের দ্রুত পদ্ধতিও (`make_post`, kind `comment`) আগের মতোই চলে।

### আপলোড: সব অ্যাপের জন্য এক পথ

`social_upload` (আর আগের `youtube_upload`, পোস্ট/রিলের জন্য `make_post`) চারটি
অ্যাপের জন্যই একই পথ ব্যবহার করে:

- **TikTok**: `video`।
- **YouTube**: `video` (সাধারণ আপলোড) বা `short` (Shorts)।
- **Facebook**: `post` (লেখা), `reel`, `video` বা `story` (Facebook Stories,
  সর্বোচ্চ চেষ্টা)।
- **Instagram**: `post` বা `reel`।

ধাপ: AETHER অ্যাপ খোলে, Create চাপে, আপলোডের ধরন বাছে, পিকার থেকে প্রথম সাম্প্রতিক
ছবি/ভিডিও বাছে (বা `file`-এ দেওয়া ফাইলের নাম খোঁজে), শিরোনাম, বর্ণনা, ট্যাগ বা
ক্যাপশন লেখে (চাইলে AETHER-কে দিয়ে সাহায্য নিন), আর নিশ্চিতকরণ কার্ডে
**সবকিছু** দেখায় (প্ল্যাটফর্ম, ধরন, শিরোনাম, ক্যাপশন, বর্ণনা, ট্যাগ, মিডিয়া)।
আপনি হ্যাঁ দিলেই শেষ ধাপে গিয়ে Publish / Share / Post চাপে। কোনো ধাপে বাটন না
পেলে ফলাফলে স্পষ্ট বলে কোন বাটন মেলেনি আর কোথায় থেমেছে। পরে অ্যাপে গিয়ে
আপলোড শেষ হয়েছে কি না দেখে নিন।

### লাইক, ফলো, সাবস্ক্রাইব আর সেভ

- `social_action`-এ action `like`, `follow`, `subscribe` (শুধু YouTube) বা
  `save` (বুকমার্ক)। AETHER এগুলো শুধু করে যখন আপনি বলবেন; নিজে থেকে কখনো করে না।
- প্রতিটির আগে নিশ্চিতকরণ কার্ড আসে ("TikTok-এ এই পোস্টে লাইক দেব?", "Facebook-এ
  এই অ্যাকাউন্ট ফলো করব?" ইত্যাদি)। `follow` বা `subscribe`-এ `target`-এ অ্যাকাউন্ট
  বা পেজের নাম দিলে AETHER সেটি খুঁজে প্রোফাইল আগে খোলে।
- বাটন খোঁজার সময় "Following", "Followers", "Likes", "Subscribed"জাতীয় আংশিক
  লেবেল AETHER এড়িয়ে যায়, যাতে ভুল জিনিসে ট্যাপ না হয়। বাটন না পেলে স্পষ্ট বলে।
- বাটন লুকানো থাকলে (যেমন কোনো মেনুর ভেতর) বা স্ক্রিন বদলে গেলে AETHER তা বলে;
  আপনি হাতে ট্যাপ করেন।

### সোশ্যাল লিংক থেকে ডাউনলোড

`download_video` আগের মতোই শুধু সরাসরি ভিডিও ফাইলের লিংকে কাজ করে। YouTube
(Shorts সহ), TikTok, Facebook আর Instagram-এর লিংক সঙ্গে সঙ্গে স্পষ্ট বার্তা দিয়ে
বাতিল করে যে সাইটটি অ্যাপে ডাউনলোড আটকায় আর কিছুই সেভ হয়নি। লিংক ভিডিও ফাইলের
বদলে ওয়েব পেজ ফেরত দিলেও ফলাফল তা বলে। ভান করে সফল দেখানো হয় না।

### সোশ্যাল টুলের সীমা

- স্ক্রিন অটোমেশন অ্যাপের বর্তমান ভার্সনের ওপর নির্ভর করে। অ্যাপ প্রায়ই বদলায়,
  তাই বাটন না থাকতে বা সরে যেতে পারে; AETHER কোন ধাপে আটকেছে ঠিক তা জানায়।
- মন্তব্য, বিজ্ঞপ্তি আর পিকার শুধু অ্যাপ সেই মুহূর্তে স্ক্রিনে যা দেখায় তা পড়ে।
  ব্যক্তিগত মেসেজ বা লুকানো মেনু পড়ে না।
- পিকারে প্রথম সাম্প্রতিক মিডিয়াই বাছা হয়, যদি না আপনি দেওয়া ফাইলের নাম পিকারে
  দেখায়। পিকার নিশ্চিতকরণ ধাপে ফাইল দেখালে হ্যাঁ দেওয়ার আগে দেখে নিন।
- Facebook Stories, YouTube Shorts আর রিলের ধাপ সর্বোচ্চ চেষ্টা; কিছু স্ক্রিন
  (যেমন কভার ছবি বা অডিয়েন্স বাছাই) হাতে এক ট্যাপ চাইতে পারে।
- লাইক, ফলো আর সেভ স্ক্রিন থেকে সবসময় যাচাই করা যায় না। AETHER শুধু বলে বাটন
  ট্যাপ হয়েছে; অ্যাপে গিয়ে দেখে নিন।
- আনলাইক/আনফলো/মন্তব্য মোছা নেই।
- পোস্ট বা মন্তব্যের জন্য ফোন আনলক আর অ্যাপে লগইন থাকতে হবে।

---

## ৫ছ. আরও টুলস (ভার্সন ১.৭)

### ফোনেই ওয়েবসাইট বানান

- কী চান বলুন, যেমন: "আমার গ্রাফিক ডিজাইন সার্ভিসের জন্য একটা ছোট ল্যান্ডিং পেজ বানাও"। AETHER নতুন `website` টুল ব্যবহার করে। ফাইলগুলো `Downloads/AETHER/websites/<name>/` ফোল্ডারে লেখা হয় (নাম ছোট আর ছোট হাতের অক্ষরে, যেমন `my-shop`)।
- `website`-এর কাজ: `template` একটা ছোট ল্যান্ডিং পেজ লেখে (index.html-এর ভেতরে `<style>`-এ CSS আর `<script>`-এ JavaScript, সঙ্গে README.txt) আর ব্রাউজারে খুলে দেখায়। `write` আপনি বা AETHER লেখা পুরো ফাইল সেভ করে (index.html, style.css, script.js, .txt, .md, .json, .svg) আর index.html লেখা হলে ব্রাউজারে খোলে। `preview` আবার খোলে। `list` ফাইল দেখায়। `hosting` ফ্রি হোস্টিংয়ের কথা বলে।
- সাইট বদলাতে শুধু বলুন ("হেডিং নীল করো", "একটা কন্টাক্ট অংশ যোগ করো")। AETHER পুরো ঠিক করা index.html আবার লেখে। প্রিভিউতে ঠিকভাবে দেখাতে CSS আর JS index.html-এর ভেতরেই রাখুন; আলাদা .css আর .js ফাইল ফোল্ডারে সেভ হয়, তবে কিছু ব্রাউজারে প্রিভিউতে সেগুলো নাও লোড হতে পারে।
- নতুন বিল্ট-ইন এজেন্ট **Web Builder** এই কাজ করে, আর **New agent**-এ **ওয়েবসাইট টেমপ্লেট** বাটন আছে। Coder এজেন্ট আর `write_code` আগের মতোই আছে।
- **হোস্টিংয়ের সততা:** ফ্রি হোস্টিংয়ের (GitHub Pages, Netlify) জন্য ইয়াসিনের নিজের অ্যাকাউন্ট লাগে। AETHER সাইন-আপ পেজ খুলে (`open_url`) ধাপে ধাপে সাহায্য করতে পারে, কিন্তু অ্যাকাউন্ট খুলতে, লগইন করতে বা তাঁর হয়ে আপলোড করতে পারে না; আর সাইট সত্যিই অনলাইনে না থাকলে কখনো বলে না যে অনলাইনে আছে। সাইট ফোল্ডারের README.txt-এ ধাপগুলো লেখা আছে।

### ChatGPT আর Claude-ও ব্যবহার করুন

- **সেটিংস > API কী**: প্রোভাইডারের তালিকায় এখন স্পষ্ট দেখা যায় **OpenAI (ChatGPT)** আর **Anthropic (Claude)**, ফ্রি প্রোভাইডারগুলোর পাশে। Claude এখন Anthropic-এর নিজের Messages API ব্যবহার করে (কী console.anthropic.com থেকে, ডিফল্ট মডেল `claude-3-5-haiku-latest`); OpenAI-এর কী platform.openai.com থেকে। দুটোই পেইড। ChatGPT বা Claude অ্যাপের সাবস্ক্রিপশন এই API কী থেকে আলাদা।
- **ব্রাউজার সহায়তা (API কী ছাড়া):** AETHER-কে বলুন "ChatGPT-কে জিজ্ঞেস করো ..." বা "Claude-কে জিজ্ঞেস করো ..."। `browser_ai` টুল আপনার প্রশ্ন নিশ্চিতকরণ কার্ডে দেখায়, Chrome-এ chatgpt.com বা claude.ai খোলে (যেখানে আপনি লগইন করা আছেন), প্রশ্নটি লেখে আর স্ক্রিনে দেখা উত্তর পড়ে আপনাকে শোনায়।
- এটি সাইটের এখনকার পেজের গঠন আর Chrome-এ আপনার লগইনের ওপর নির্ভর করে। লেখার ঘর না পেলে স্পষ্ট বলে দেয়। সেটিংসের API কী-ই ভরসাযোগ্য পথ; ব্রাউজার সহায়তা ফ্রি বিকল্প, সাইট বদলালে ভেঙে যেতে পারে। কিছু না পড়া গেলে কখনো নিজে থেকে উত্তর বানায় না।

### ভিডিও চালানো আর স্ক্রিন ওয়াচ

- `video_control` লিংক দিয়ে, Downloads-এর ভিডিও ফাইলের নাম দিয়ে ভিডিও খোলে, বা YouTube-এ খোঁজার ফলাফল খোলে (`youtube_search`-এ শব্দ দিয়ে)। তারপর: `play_pause`, `play`, `pause`, `next`, `previous` (চালু প্লেয়ারে মিডিয়া কী পাঠায়), `seek_forward` / `seek_back` (ভিডিওর ডান বা বাম পাশে পরপর দুইবার ট্যাপ, প্রতি ধাপে প্রায় ১০ সেকেন্ড, YouTube-এর মতো; accessibility সার্ভিস বন্ধ থাকলে মিডিয়ার fast-forward/rewind কী ব্যবহার হয়), আর `volume_up`, `volume_down`, `mute`।
- **স্ক্রিন ওয়াচ (স্ক্রিনশটের সম্মতি):** **সেটিংস > স্ক্রিন ওয়াচ** সুইচ, ডিফল্টে বন্ধ। আপনি চালু করলে আর বললেই ("আমার স্ক্রিনে কী আছে?", "এই ভিডিওটা কী নিয়ে?") `screen_watch` টুল বর্তমান স্ক্রিনের একটি স্ক্রিনশট নিয়ে আপনার AI প্রোভাইডারের ভিশন মডেলকে পাঠিয়ে পড়ে নেয়। স্ক্রিনশটে ব্যক্তিগত তথ্য থাকতে পারে (মেসেজ, পাসওয়ার্ড, OTP)। আপনি রাজি হলে তবেই চালু করুন। accessibility সার্ভিস আর Android 11 বা নতুন লাগে। AETHER ছবিটি সেভ করে না; একবার পাঠায়। সুইচ বন্ধ থাকলে টুল রাজি না করে কারণ বলে।
- **ইনকামিং কল (সৎ কথা):** Android কোনো অ্যাপকে কলে কথা বলতে দেয় না। তাই AETHER আপনার হয়ে কল ধরতে বা কলে কথা বলতে পারে না, আর পারে বলে ভানও করে না।
- **কে কল করছে বলা:** ফোন স্টেট অনুমতি (নম্বর আর নামের জন্য কল লগ + কন্টাক্ট) থাকলে কল এলে AETHER আপনার ভাষায় বলে "X থেকে কল আসছে"। সেটিংস > ইনকামিং কলে সাহায্য থেকে বন্ধ করা যায়। Vivo-র ব্যাটারি সেভিংস, Do Not Disturb বা ফোন ব্যস্ত থাকলে দেরি হতে বা বন্ধ থাকতে পারে; কল চলাকালীন কাজ করে না।
- **মিসড কলে স্বয়ংক্রিয় SMS:** ডিফল্টে বন্ধ। সেটিংস > ইনকামিং কলে সাহায্যে চালু করলে মিসড কলের পর কলারকে একটি SMS পাঠায়, সেখানে লেখা লেখাটি দিয়ে (ডিফল্ট "I'll call you back.")। SMS অনুমতি লাগে আর SMS চার্জ লাগতে পারে। নম্বর জানা কলেই SMS যায়।
- **কল নোট:** নম্বরসহ প্রতিটি মিসড বা শেষ হওয়া কল ফোনে ছোট কল নোট তালিকায় সেভ হয় (ব্যাকআপ ফাইলেও থাকে)। AETHER-কে বলে "কল নোট সেভ করো ..." (`save_call_note`) দিয়েও নোট রাখা যায়।
- **ভয়েস ক্লোনিং:** আসল ভয়েস ক্লোনিংয়ের জন্য বাইরের সার্ভিস, নিজের কী আর ভয়েসের মালিকের সম্মতি লাগে। AETHER নিজে ভয়েস ক্লোন করে না। সেটিংস > ভয়েস ইঞ্জিনে ElevenLabs কী সেভ থাকলে নিজের ElevenLabs অ্যাকাউন্টের ক্লোন করা ভয়েস আইডি Voice ID-তে বসালে সেটি ব্যবহার হয়। আগের পিচ মেলানো শুধু আনুমানিক, নিরাপত্তার জন্য নয়।

### Termux (ইচ্ছা হলে, ডিফল্টে বন্ধ)

- **সেটিংস > Termux (ইচ্ছা হলে)**: ডিফল্টে বন্ধ। চালু থাকলে আর Termux ইনস্টল থাকলে AETHER আপনার ফোনে একটি সহজ শেল কমান্ড চালানোর অনুমতি চাইতে পারে (`termux_run`)। ঠিক কোন কমান্ড চলবে তা আগে নিশ্চিতকরণ কার্ডে দেখায়, সঙ্গে সতর্কতা যে এটি আপনার ফোনে চলে।
- AETHER Termux-এর RUN_COMMAND intent দিয়ে কমান্ড পাঠায়। Termux ডিফল্টে বাইরের অ্যাপ আটকায়: Termux-এর সেটিংসে `allow-external-apps` চালু না থাকলে কমান্ড চলে না; ফলাফল তা স্পষ্ট বলে, Termux খুলে দেয় আর কমান্ডটি হাতে লেখার জন্য দেয়। AETHER নিজে Termux-এর ফলাফল পড়তে পারে না। ফল Termux-এ দেখুন।
- সুইচ বন্ধ থাকলে টুল রাজি করে না। নিজে থেকে কিছু চলে না।

### ১.৭-এর সীমা

- ওয়েবসাইট প্রিভিউ Android 10 বা নতুনে কাজ করে; পুরোনো ফোনে ফাইল অ্যাপ ফোল্ডারে সেভ হয়, ফাইল ম্যানেজার থেকে index.html খুলুন।
- `browser_ai` ওই মুহূর্তে ChatGPT / Claude সাইটের গঠনের ওপর নির্ভর করে।
- স্ক্রিন ওয়াচে Android 11+, accessibility সার্ভিস আর আপনার সম্মতির সুইচ লাগে; শুধু লেখার মডেল হলে সেটা জানিয়ে ভুল বার্তা দেয়।
- কলারের নাম বলা আর মিসড কলের SMS ফোনের কাছে phone state পাওয়ার ওপর নির্ভর করে; কিছু Vivo ব্যাটারি মোড তা আটকে দেয়।
- Termux কমান্ডের জন্য Termux ইনস্টল আর তার external-app সেটিং লাগে; AETHER ফলাফল দেখতে পায় না।

---

## ৫জ. প্লে স্টোরের প্রস্তুতি আর শেষ পরিমার্জন (ভার্সন ১.৮)

### ১.৮-এ যা বদলেছে

- প্রতিটি ফাইল আর স্ক্রিনের পূর্ণ পর্যালোচনা: ক্র্যাশের ঝুঁকি, অনুমতির চেক,
  Android ভার্সনের গার্ড, exported সেটিংস, Android 14-এ রিসিভার রেজিস্ট্রেশন,
  আর বাংলা স্ক্রিনের লেখা। ঠিক করা বিষয়গুলো এই অংশের শেষে আছে।
- সেটিংসের একেবারে নিচে নতুন **গোপনীয়তা** কার্ড (১০টি ভাষায়)। এটি
  PRIVACY.md-এর সারমর্ম: কী ফোনে থাকে, কী AI প্রোভাইডারে যায়, আর তথ্য কীভাবে
  মুছবেন।
- প্রজেক্ট ফোল্ডারে এখন `PRIVACY.md`, `STORE_LISTING.md` আর `TEST_CHECKLIST.md`
  ফাইল আছে।
- সাধারণ HTTP এখন শুধু লোকাল মডেল সার্ভারের জন্য (localhost, 127.0.0.1,
  10.0.2.2)। ইন্টারনেটের সব প্রোভাইডার আর সার্ভিসকে HTTPS ব্যবহার করতে হবে।
  অন্য `http://` ঠিকানার কাস্টম প্রোভাইডারের জন্য `https://` বা লোকাল ঠিকানা
  লাগবে।
- ফ্লোটিং বাটন, ওয়েক আর এজ প্লো সার্ভিস এখন Android 14-এর "not exported"
  ফ্ল্যাগ দিয়ে স্ক্রিন রিসিভার রেজিস্টার করে।
- ইচ্ছা হলে আপলোড কী: `keystore.properties` ফাইল থাকলে `assembleRelease` আপনার
  আসল কী দিয়ে সাইন করে; না থাকলে আগের মতো টেস্ট কী ব্যবহার করে। কী ফাইল আর
  `keystore.properties` `.gitignore`-এ আছে, কখনো কমিট হয় না।

### প্লে স্টোরের সাইনিং (গুরুত্বপূর্ণ)

`dist/`-এর APK Android টেস্ট কী দিয়ে সাইন করা। নিজের ফোনে সাইডলোডের জন্য
তাতে সমস্যা নেই। **প্লে স্টোর এটি নেয় না।** প্লে স্টোরে নিজের আপলোড কী দিয়ে
সাইন করা অ্যাপ বান্ডল (`.aab`) লাগে।

১. একবার আপলোড কী বানান (ফাইল আর পাসওয়ার্ড নিরাপদে রাখুন; কমিট করবেন না):

```bash
keytool -genkeypair -v -keystore ~/aether-upload.jks -alias aether \
  -keyalg RSA -keysize 2048 -validity 10000
```

২. প্রজেক্টের মূল ফোল্ডারে (`settings.gradle`-এর পাশে) `keystore.properties`
বানান:

```properties
storeFile=/home/yasin/aether-upload.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=aether
keyPassword=YOUR_KEY_PASSWORD
```

৩. বান্ডল বানান:

```bash
./gradlew bundleRelease
```

Gradle wrapper না থাকলে `gradle bundleRelease` দিয়ে করুন। ফাইলটি:

```
app/build/outputs/bundle/release/app-release.aab
```

এই `.aab` প্লে কনসোলে (আগে Internal testing-এ) আপলোড করুন।

**কী ফাইলটি নিরাপদে রাখুন।** `aether-upload.jks` আর পাসওয়ার্ড নিজের নিয়ন্ত্রণে
নিরাপদ জায়গায় কপি করে রাখুন (যেমন পাসওয়ার্ড ম্যানেজার আর ব্যক্তিগত ব্যাকআপ)।
আপলোড কী হারালে একই কী দিয়ে অ্যাপ আপডেট করা যায় না; প্লে কনসোল পুনরায় আপলোড
কী রিসেট করতে হয়। কী চুরি হলে অন্য কেউ আপনার নামে আপডেট সাইন করতে পারবে। কী
বা পাসওয়ার্ড কখনো প্রজেক্টে, ব্যাকআপ JSON-এ বা চ্যাটে দেবেন না। Play App
Signing থাকলে অ্যাপ সাইনিং কী Google-এর কাছে থাকে, আপনার শুধু আপলোড কী লাগে।

### অনুমতি — প্রতিটি এক লাইনে

ম্যানিফেস্টের প্রতিটি অনুমতি কেন আছে:

| অনুমতি | কেন লাগে |
|---|---|
| `INTERNET` | AI প্রোভাইডার, ভয়েস সার্ভিস, Telegram আর ওয়েবে কথা বলতে। |
| `ACCESS_NETWORK_STATE` | অনুরোধের আগে ফোন অনলাইনে আছে কি না দেখতে। |
| `RECORD_AUDIO` | ভয়েস চ্যাট, নাম ধরে ডাকা আর লাইভ কল (চালু থাকলে)। |
| `POST_NOTIFICATIONS` | রিমাইন্ডার, দৈনিক রিপোর্ট, এজেন্টের খবর, ফ্লোটিং বাটনের নোটিশ। |
| `SYSTEM_ALERT_WINDOW` | ফ্লোটিং বাটন, এজ প্লো আর অন্য অ্যাপের ওপর নিশ্চিতকরণ কার্ড। |
| `FOREGROUND_SERVICE` | ফ্লোটিং বাটন আর ওয়েক শোনা চালু রাখতে। |
| `FOREGROUND_SERVICE_SPECIAL_USE` | Android 14-এ ওই ফোরগ্রাউন্ড সার্ভিসের লেবেল। |
| `CALL_PHONE` | আপনি নিশ্চিত করা একটি নম্বরে কল করতে। |
| `CAMERA` | `look_camera` ছবির প্রশ্ন। |
| `READ_CONTACTS` | নাম ধরে কন্টাক্টে কল বা মেসেজ। |
| `SEND_SMS` | আপনি চাওয়া SMS, আর ইচ্ছা হলে মিসড কলে স্বয়ংক্রিয় SMS। |
| `READ_PHONE_STATE` | কল এলে বুঝে কলারের নাম বলা। |
| `READ_CALL_LOG` | কলারের নম্বর পড়ে নাম বলা আর কল নোট। |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | রিমাইন্ডার, ওয়েক আর রিপোর্ট সময়মতো রাখতে। |
| `QUERY_ALL_PACKAGES` | নাম ধরে অ্যাপ খুলতে আর ফোনের প্রোফাইল বানাতে। |
| Accessibility সার্ভিস | স্ক্রিন পড়া, ট্যাপ, টাইপ, ব্রাউজার সহায়তা, ভিডিও নিয়ন্ত্রণ, স্ক্রিন ওয়াচ। |
| Termux `RUN_COMMAND` | ইচ্ছা হলে, ডিফল্টে বন্ধ; আপনি অনুমোদন করা একটি কমান্ড পাঠায়। |

এর কোনগুলোর জন্য প্লে কনসোলে লিখিত কারণ লাগে, আর কোনগুলো Google সহকারী অ্যাপের
জন্য নাও দিতে পারে (SMS আর কল লগ সীমিত), তা `STORE_LISTING.md`-এ আছে।

### ১.৮ পর্যালোচনায় ঠিক করা

- Android 14-এ ওয়েক সার্ভিসের রিসিভার এখন স্পষ্ট "not exported" ফ্ল্যাগ দিয়ে
  রেজিস্টার হয়।
- নেটওয়ার্ক সিকিউরিটি কনফিগ দিয়ে HTTP শুধু লোকাল সার্ভারে সীমিত; বাকি
  প্রোভাইডারে HTTPS লাগবে।
- `keystore.properties` থাকলে রিলিজ বিল্ড আসল আপলোড কী ব্যবহার করতে পারে; ফাইল
  আর কী `.gitignore`-এ আছে।
- সেটিংসে ৮ ভাষার লেবেলসহ গোপনীয়তা কার্ড যোগ হয়েছে।
- দেখা হয়েছে: `Tools.kt`-এর সব ৩৮টি টুলের হ্যান্ডলার আছে; exported কম্পোনেন্ট
  গুলো ইচ্ছাকৃত (শেয়ার/লঞ্চের মূল অ্যাক্টিভিটি, bind অনুমতিসহ accessibility
  সার্ভিস, কলের জন্য phone-state রিসিভার); সব `PendingIntent`-এ
  `FLAG_IMMUTABLE`; প্রতিটি `registerReceiver`, `startActivity` আর সার্ভিস কল
  সুরক্ষিত; কোনো `Log.`/প্রিন্ট ডিবাগ কোড নেই; স্ক্রিনে কোনো কাঁচা অনুমতি বা
  প্রেফারেন্স কী দেখায় না।

### ১.৮-এ যোগ হওয়া ফাইল

- পাবলিক লিংক (উপরের "Public links (1.10)" অংশেও আছে): গোপনীয়তা নীতি
  https://aether-privacy-foxlbg.freebuff.site/ আর রিলিজ APK ডাউনলোড
  https://aether-privacy-foxlbg.freebuff.site/8b2f4c6d1a90/5e7c3b9f21d4/aether-1.12-release.apk
  (সাধারণ ফাইল ডাউনলোড, ১,৭৩৩,৯২৪ বাইট)। এই লিংক শুধু বিশ্বস্ত মানুষকে দিন।
- `PRIVACY.md` — ইংরেজি আর বাংলায় সহজ গোপনীয়তা নীতি। এটি প্রকাশিত আছে
  https://aether-privacy-foxlbg.freebuff.site/ ঠিকানায় (সাধারণ Markdown কপি:
  https://aether-privacy-foxlbg.freebuff.site/PRIVACY.md)। Play Console-এ
  গোপনীয়তা নীতি আর accessibility ঘোষণার জন্য এই লিংক দিন। পেজের সোর্স
  `site/` ফোল্ডারে আছে; `PRIVACY.md` বদলালে `python3 site/build_page.py` চালিয়ে
  `site/manifest.json` ম্যানিফেস্ট আবার ডিপ্লয় করুন।
- `STORE_LISTING.md` — নাম, ৮০ অক্ষরের ছোট বর্ণনা, পুরো বর্ণনা (ইংরেজি ও
  বাংলা), ফিচার তালিকা আর প্লের জন্য অনুমতির কারণ।
- `TEST_CHECKLIST.md` — ফোনে পরীক্ষার একত্রিত তালিকা, আগে বাংলা তারপর ইংরেজি।

---

## ৫ঝ. নতুন লোগো আইকন (ভার্সন ১.৯)

- অ্যাপের লঞ্চার আইকন এখন ইয়াসিনের নিজের AETHER ছবি (জ্বলজ্বলে A অক্ষরের
  ওপর ঘুমন্ত সাদা রোবট)। `aether-logo.jpg` (1254x1254) থেকে
  `icon-tools/gen_icons.py` আইকনগুলো বানায়।
- অ্যাডাপ্টিভ আইকন (`mipmap-anydpi-v26/ic_launcher.xml` আর
  `ic_launcher_round.xml`) ব্যবহার করে `@drawable/ic_launcher_foreground`
  (WebP: mdpi 108, hdpi 162, xhdpi 216, xxhdpi 324, xxxhdpi 432 px) আর
  `@color/ic_launcher_background` (#000005)। লোগো ১০৮ dp-র মধ্যে ৬৬ dp জায়গায়
  বসে, তাই গোল আর স্কয়ার্কল মাস্কেও রোবট আর A অক্ষর কাটে না।
- পুরোনো ডেন্সিটির চৌকো `mipmap-*/ic_launcher.webp` (48/72/96/144/192 px) আর গোল
  `mipmap-*/ic_launcher_round.webp` একই ছবি থেকে বানানো।
- অ্যাপের ভেতরে লোগোটি চ্যাট, এজেন্ট আর সেটিংসের ওপরের বার, প্রথমবারের
  ওয়েলকাম স্ক্রিন আর গোপনীয়তা কার্ডে দেখায়; একটি ছোট WebP
  (`drawable-xxhdpi/ic_logo.webp`, 360 px) থেকে। নোটিফিকেশনের ছোট আইকন
  (`drawable/ic_stat.xml`) সাদা A অক্ষরের সিলুয়েট।
- ভার্সন ১.৯ (versionCode 10)। অন্য কোনো ফিচার বদলায়নি।

---

## ৫ঞ. ভার্সন ১.১০ (মডেল, এরর, ভয়েস, ভিডিও, সেটিংস)

- ভার্সন ১.১০ (versionCode 11)। প্যাকেজ আগের মতোই `com.yasin.assistant`।
  ১.০ থেকে ১.৯-এর সব ফিচার আছে।
- নতুন ডিফল্ট মডেল: Gemini `gemini-3.5-flash-lite`, Groq `openai/gpt-oss-120b`।
  পুরোনো সেভ করা নাম অ্যাপ খোলার সময় নিজে থেকেই বদলে যায়। সেটিংস >
  AI মডেল আর কী থেকে Gemini আর Groq-এর মডেলের নাম বদলানো যায়।
- Gemini 3-এর `thought_signature`: প্রতিটি টুল কলে আসা সিগনেচার সেভ হয়ে
  হুবহু ফেরত যায়। সিগনেচার না থাকলে নিরাপদ প্লেসহোল্ডার যায়। তবু Gemini 400
  দিলে একবার thinking বন্ধ করে চেষ্টা হয়, তারপর পরের প্রোভাইডারে যায়। এই
  এরর চ্যাটে কখনো দেখায় না।
- অটো ফলব্যাক: কী সেভ থাকলে Gemini -> Groq -> OpenAI। কাজ না করা মডেলের নাম
  বদলে কাজ করা নাম সেভ হয়। সব ব্যর্থ হলে চ্যাটে এক ছোট বাংলা/ইংরেজি লাইন
  দেখিয়ে আবার চেষ্টা করে। কোনো HTTP কোড, স্ট্যাক ট্রেস বা "server problem"
  লেখা দেখায় না।
- সেটিংসে "কী পরীক্ষা" বাটন: Gemini, Groq, OpenAI, ElevenLabs আর Gemini TTS-এর
  জন্য। ফল ছোট কথায়: কী ঠিক আছে, কী খালি, কী ভুল, মডেলের নাম ভুল, সীমা শেষ,
  বা ইন্টারনেট নেই।
- ভয়েস: ফোনের নিজের TTS ভয়েস আর কখনো ব্যবহার হয় না। AETHER শুধু ElevenLabs
  (ডিফল্ট Laura ভয়েস `FGY2WhTYpPnrIDTdsKH5`, মডেল `eleven_multilingual_v2`,
  বাংলায় `bn` language code) বা ফলব্যাক হিসেবে Gemini TTS-এ বলে। নতুন ভয়েস
  গতির স্লাইডার (০.৭০ থেকে ১.২০, ডিফল্ট ০.৮৮ ধীর আর স্বাভাবিক) চ্যাট, লাইভ কল,
  টিম কল আর কলারের নাম বলায় কাজ করে।
- ElevenLabs Voice Design: সেটিংস > ভয়েস ইঞ্জিনে ভয়েসের বর্ণনা লিখে
  "ভয়েস বানান" চাপলে প্রথম প্রিভিউটাই AETHER-এর ভয়েস হিসেবে সেভ হয়। Voice
  Design সাপোর্ট করা ElevenLabs কী লাগে।
- অ্যাক্সেসিবিলিটি আর অনুমতি: অ্যাপ ফোন থেকে সত্যিকারের অবস্থা পড়ে, সার্ভিস
  সত্যিই বন্ধ থাকলে অ্যাক্সেসিবিলিটি সেটিংস পেজ খোলে, আর নিজের চেক ছাড়া
  "অ্যাক্সেসিবিলিটি বন্ধ" বা "LinkedIn নেই" বলে না। LinkedIn
  (`com.linkedin.android`) আর অন্য ইনস্টল করা অ্যাপ নাম বা প্যাকেজ দিয়ে খুঁজে
  পাওয়া যায়; অ্যাপ সত্যিই না থাকলে ব্রাউজারে linkedin.com খোলে।
- সেটিংসের লেখা: সব লেবেল, মান, বর্ণনা, রেডিও লেখা আর সুইচ এখন গাঢ় ব্যাকগ্রাউন্ডে
  হালকা রঙে দেখায়। লাল "এই গলার ভয়েস ডেটা নেই" লাইন বাদ; শান্ত নোটে ভয়েসের
  অপশন বোঝানো আছে।
- চ্যাট হালকা: মেসেজের স্থির কী, প্রতিটি মেসেজের অ্যানিমেশন বন্ধ, অ্যানিমেশন শুধু
  ছোট অংশে। লম্বা চ্যাটে শুধু শেষ কয়েকটি টার্ন AI-তে যায়। মেসেজ চেপে ধরলে কপি
  হয়। ডাস্টবিন আইকন নতুন চ্যাট শুরু করে।
- অ্যাটাচ বাটন (পেপারক্লিপ): ছবি বা ভিডিও বাছুন। চ্যাটে ছোট থাম্বনেইল দেখায়।
  ছবি ভিশন মডেল দেখে বোঝে। ভিডিওর ফ্রেম আর শব্দ বিশ্লেষণ হয় (শব্দের জন্য
  Gemini কী লাগে); সারাংশ CapCut ধাপের মতো এডিটিং সাহায্যের জন্য রাখা থাকে।
  Gallery থেকে ছবি শেয়ারও করা যায়।
- YouTube কন্ট্রোল: সার্চের পর প্রথম আসল ভিডিওতে (বিজ্ঞাপন বা Shorts নয়) ট্যাপ
  করে, প্লেয়ারের জন্য অপেক্ষা করে, Skip ad চাপে, আর পজ বাটন বা প্রোগ্রেস বার
  দেখলে তবেই "চলছে" বলে। দরকারে পরের রেজাল্ট চেষ্টা করে। নতুন অ্যাকশন:
  play/pause, next/previous, seek, বর্তমান ভিডিওর নাম পড়া আর সারাংশ।
- লাইভ কল: সব পথে সুরক্ষা আছে; মাইক, স্পিচ সার্ভিস বা ভয়েস কী না থাকলে এক ছোট
  লাইন দেখায়, ক্র্যাশ করে না। ElevenLabs কী ছাড়া Gemini বা Groq কী দিয়েও কল
  চলে (বলার জন্য Gemini ভয়েস ব্যবহার হয়)।
- বিল্ড নোট: ক্লাউডের ৪ GB মেশিনে lint-এ মেমরি শেষ হওয়ায় রিলিজ বিল্ডে
  `lintVitalRelease` বাদ দেওয়া হয়েছে; Kotlin কম্পাইল আর রিলিজ R8 মিনিফাই দুটোই
  পাস করেছে।

---

## ৬. কী হয় না

- ব্যাংকিং আর পেমেন্ট অ্যাপের স্ক্রিন Android লুকিয়ে রাখে। এই অ্যাপ সেগুলো
  ইচ্ছা করে বন্ধও রাখে।
- পাসওয়ার্ড বা PIN লেখার ঘরে অ্যাপ লেখে না।
- Android কোনো অ্যাপকে ফোন কলে কথা বলতে দেয় না; AETHER ডায়াল করে, আপনি কথা বলেন।
- হোয়াটসঅ্যাপ/মেসেঞ্জার/টেলিগ্রাম/ইনস্টাগ্রামে নাম ধরে মেসেজ পাঠানো অ্যাপের
  স্ক্রিন বদলালে নাও কাজ করতে পারে। তখন চ্যাট খোলা থাকবে, আপনি Send চাপবেন।
- YouTube আপলোড, সোশ্যাল পোস্ট/রিল/কমেন্ট আর রাইড বুকিং অ্যাপের বর্তমান
  স্ক্রিনের ওপর নির্ভর করে; কোথাও আটকে গেলে AETHER জানায়, আপনি হাতে শেষ করেন।
- রাইডের ভাড়া আর গাড়ি পাওয়া অ্যাপ ও জায়গার ওপর নির্ভর করে; অ্যাপে লগইন থাকতে
  হবে। AETHER কোনো পেমেন্ট করে না।
- গল মেলানো আনুমানিক, নিরাপত্তার জন্য নয়। ভয়েস ওয়েক ফোন আনলক থাকলে আর স্ক্রিন
  জ্বললে শুধু কাজ করে; লক স্ক্রিনে নয়। ব্যাটারি বেশি লাগে।
- ছবি দেখা মডেলের ওপর নির্ভর করে; শুধু লেখার মডেল হলে AETHER সেটা জানিয়ে দেয়।
- AETHER কখনো কার্ড নম্বর, PIN বা OTP চায় না; কেউ চাইলে নিষেধ করে।
- ইনভয়েস HTML ফাইল, PDF নয় (অ্যাপ হালকা রাখতে)।
- ব্যাকআপ ফাইল `Downloads/AETHER`-এ সাধারণ JSON; "কী রাখুন" বন্ধ থাকলে তাতে কোনো
  API কী থাকে না। ফাইলটি নিরাপদে রাখুন, দরকার না হলে মুছে দিন।
- ভিডিও বিশ্লেষণ: ফ্রেম ভিশন মডেলকে যায়, শব্দ শুধু Google Gemini-তে;
  ফলাফল চ্যাটে আর `Downloads/AETHER`-এ টেক্সট ফাইলে থাকে।
- সরাসরি ফাইল লিংকের ফ্রি ভিডিও ডাউনলোড; ডাউনলোড আটকানো সাইটের জন্য স্পষ্ট
  ব্যর্থতার বার্তা।
- CapCut এডিটিং স্ক্রিন অটোমেশন দিয়ে (পরীক্ষামূলক, ডিফল্টে বন্ধ, ট্রিম আর
  এক্সপোর্টের আগে নিশ্চিতকরণ)।
- এজেন্ট টিম ১.৫: প্রতিটি এজেন্ট চ্যাটে, লাইভ কলে আর টিম কলে সব টুল গলায়
  ব্যবহার করে; শিক্ষা আর নিজের নির্দেশনার প্রস্তাব আপনি দেখে মেনে নেন;
  Marketer আর Coder এজেন্ট ও টেমপ্লেট; `write_code` দিয়ে `Downloads/AETHER`-এ
  কোড ফাইল; এজেন্ট আর পার্সোনার আলাদা ভয়েস; তারকা দেওয়া এজেন্ট ও পার্সোনা।
- সোশ্যাল টুলস ১.৬: সাম্প্রতিক মন্তব্য/বিজ্ঞপ্তি পড়ে নিজের স্টাইলে উত্তর তৈরি;
  খোঁজার শব্দ বা লিংক দিয়ে পোস্ট/ভিডিওতে মন্তব্য বা উত্তর; TikTok, YouTube
  (video আর Shorts), Facebook (post, reel, story) আর Instagram (post, reel)-এ
  এক পথে আপলোড; আপনি বললেই লাইক, ফলো, সাবস্ক্রাইব আর সেভ। সবকিছুর আগে
  নিশ্চিতকরণ কার্ড। সোশ্যাল ডাউনলোড লিংক আগের মতোই সৎভাবে ব্যর্থ হয়, কিছু সেভ
  হয় না।
- টুলস ১.৭: ওয়েবসাইট বিল্ডার (`website`: template, write, preview, list,
  hosting-এর সততা) `Downloads/AETHER/websites/<name>/`-এ, Web Builder এজেন্ট আর
  ওয়েবসাইট টেমপ্লেটসহ; OpenAI (ChatGPT) আর Anthropic (Claude) API প্রোভাইডার;
  Chrome-এ chatgpt.com / claude.ai-র ব্রাউজার সহায়তা; `video_control` (খোলা,
  YouTube খোঁজা, play/pause, next/previous, seek, volume); আপনার সম্মতি থাকলেই
  `screen_watch` স্ক্রিনশট পড়া; কলারের নাম বলা, ইচ্ছা হলে মিসড কলে স্বয়ংক্রিয়
  SMS আর কল নোট; ইচ্ছা হলে Termux কমান্ড (ডিফল্টে বন্ধ, আগে নিশ্চিতকরণ কার্ড)।
- ফলো-আপ আর দৈনিক রিপোর্টের অ্যালার্ম ফোন রিস্টার্টে নিজে থেকে বসে না;
  রিস্টার্টের পর AETHER একবার খুললে আবার বসে যায়।
- ১.৮: পূর্ণ পর্যালোচনা ও Android 14/ক্র্যাশ ঠিক করা, সেটিংসে গোপনীয়তা কার্ড
  (১০ ভাষায়), `PRIVACY.md`, `STORE_LISTING.md`, `TEST_CHECKLIST.md`, `.aab`-এর
  জন্য ইচ্ছা হলে আসল আপলোড কী (অংশ ৫জ), ইন্টারনেট প্রোভাইডারে শুধু HTTPS।
- ফোন লক থাকলে সহকারী কাজ করে না।


---

## 6. Version 1.11 (build 13)

### What is new

- **Gemini thought_signature fix (Part A):** the signature is read from every reply field (`tool_calls[].extra_content.google.thought_signature`, `thought_signature`, `thoughtSignature`, message-level `thoughtSignature`). The follow-up request keeps it byte-for-byte on the tool call and on the assistant message, and uses the safe dummy `skip_thought_signature_validator` when one is missing, so a bare function call is never sent. Stale tool calls with no tool result are dropped. A 400 that mentions `thought_signature` retries once with thinking off, then switches to the next provider (Groq `openai/gpt-oss-120b`, then OpenAI) with all Gemini-only fields stripped. Every unknown error becomes one short line (`একটু সমস্যা হয়েছে, আবার চেষ্টা করছি।`) and never raw HTTP or JSON text.
- **Universal tools (Part B first four):** `universal_message` sends a message in ANY app (TikTok, X, Instagram, Messenger, WhatsApp, LinkedIn, Telegram, SMS) with per-app hints and an approval card before Send. `read_chat` reads messages in a chat. `universal_action` likes, comments, follows, subscribes, shares, saves, scrolls, watches or plays a named video. `universal_navigate` opens any app, goes to a screen, taps text, types, presses back/home, swipes and reads the screen. AETHER never says "no tool" for messaging again.
- **New look (Part C core):** black navy + light blue `#7CC4FF` + soft gray + warm accent theme, animated star/aurora background, new Home tab with an always-moving layered-ring orb, Tap to Talk button, live waveform and quick cards. Live call screen now has the breathing orb, call timer, waveform, small captions and round Mute / End buttons.
- Release APK: 1,766,688 bytes, sha256 `5d15cb087cf7bbf02a7e5b1abfc0df9abdafcbfa484b9d01529e798d07b8f653`.
- Debug APK in `dist/aether-1.11-debug.apk`.

### Left for 1.11.1

Phone guard scan, full agent editor, group call polish, voice design presets, n8n automation, CapCut walkthrough tool, video generation tool, per-option Bangla+English Settings explanations.

---

## ৭. ভার্সন ১.১১ (বিল্ড ১৩)

### নতুন কী আছে

- **Gemini thought_signature সমাধান (Part A):** রিপ্লাই থেকে সব জায়গায় সিগনেচার পড়া হয় (`tool_calls[].extra_content.google.thought_signature`, `thought_signature`, `thoughtSignature`, মেসেজ-লেভেল `thoughtSignature`)। পরের রিকোয়েস্টে টুল কলে আর অ্যাসিস্ট্যান্ট মেসেজে হুবহু ফেরত যায়; না থাকলে `skip_thought_signature_validator` ডামি বসে, তাই কখনো সিগনেচার ছাড়া ফাংশন কল যায় না। টুল রেজাল্ট ছাড়া পুরোনো টুল কল বাদ পড়ে। `thought_signature` সহ 400 এলে একবার থিংকিং বন্ধ করে চেষ্টা, তারপর Groq `openai/gpt-oss-120b` (এবং OpenAI কী থাকলে) তে চলে যায়। যেকোনো এরর এক লাইনের সহজ বার্তা হয় (`একটু সমস্যা হয়েছে, আবার চেষ্টা করছি।`), কাঁচা HTTP/JSON কখনো দেখায় না।
- **ইউনিভার্সাল টুল (Part B প্রথম চারটি):** `universal_message` দিয়ে যেকোনো অ্যাপে মেসেজ (TikTok, X, Instagram, Messenger, WhatsApp, LinkedIn, Telegram, SMS) পাঠানো যায়; Send চাপার আগে অনুমোদনের কার্ড দেখায়। `read_chat` চ্যাটের মেসেজ পড়ে। `universal_action` লাইক, কমেন্ট, ফলো, সাবস্ক্রাইব, শেয়ার, সেভ, স্ক্রল, ভিডিও দেখা বা নাম ধরে ভিডিও চালায়। `universal_navigate` যেকোনো অ্যাপ খুলে স্ক্রিনে যায়, লেখায় ট্যাপ করে, লেখে, ব্যাক/হোম চাপে, স্বাইপ করে আর স্ক্রিন পড়ে। মেসেজের জন্য আর "টুল নেই" বলবে না।
- **নতুন চেহারা (Part C):** কালো নেভি + হালকা নীল `#7CC4FF` + ধূসর + উষ্ণ অ্যাকসেন্ট, চলমান তারা/অরোরা ব্যাকগ্রাউন্ড, নতুন হোম ট্যাবে ঘূর্ণায়মান রিংসহ অর্ব, Tap to Talk, লাইভ ওয়েভফর্ম আর কুইক কার্ড। লাইভ কলে শ্বাস নেওয়া অর্ব, কল টাইমার, ওয়েভফর্ম, ছোট ক্যাপশন আর গোল Mute / End বাটন।
- রিলিজ APK: 1,766,688 বাইট, sha256 `5d15cb087cf7bbf02a7e5b1abfc0df9abdafcbfa484b9d01529e798d07b8f653`।
- ডিবাগ APK: `dist/aether-1.11-debug.apk`।

### ১.১১.১ এর জন্য বাকি

ফোন গার্ড স্ক্যান, পূর্ণ এজেন্ট এডিটর, গ্রুপ কল পলিশ, ভয়েস ডিজাইন প্রিসেট, n8n অটোমেশন, CapCut টুল, ভিডিও জেনারেশন টুল, প্রতিটি সেটিংস অপশনের নিচে বাংলা+ইংরেজি ব্যাখ্যা।

## 8. Version 1.12 (build 14)

- Accessibility service crash fix: every node access is guarded, the tree is cached (220 ms), and the service keeps itself alive with a low-priority foreground notification. The real system state is read from Settings.
- Voice input no longer uses Android SpeechRecognizer. AETHER records the microphone itself (auto-stop on silence), sends the WAV to speech-to-text (Gemini audio, then Groq/OpenAI Whisper) and retries silently. No English error lines.
- Voice default: ElevenLabs Swati S (sweet Bengali female), Laura alternative, male on request. Voice presets are in Settings > Voice engine. Phone TTS is never initialised.
- phone_control: ONE all-in-one phone tool (open any app incl. iManager, Phone Manager, imo; read, tap, type, scroll, search, navigate, back/home/recents, open_url, brightness, play/watch, like, comment, subscribe, follow, share, save, send_message, read_chat). Faster: waits for the exact node instead of fixed sleeps.
- Messaging: clear box, tap box to open keyboard, type in one go, send arrow with Enter fallback, verify the box is empty before saying sent. Per-contact auto-reply agents (Agents > Edit > Auto-reply contact + app + on) use notification access and log what they send. Approval shows as a small bubble on top of the target app when overlay is allowed. "এই মেসেজ পাঠাও" / "send this message" skips the card.
- Device profile: real RAM shown as 4.0 GB on a 4 GB phone; app detection uses the real PackageManager list; all installed apps (incl. system) are in the profile and in app_list.
- Gmail compose fills To/Subject/Body separately, reads the From account and reports which account sent.
- New tools: generate_image (shown inline in chat, saved to Downloads/AETHER), video_transcript (YouTube captions first, then on-screen captions), phone_guard, n8n_automation, app_list. browser_ai supports chatgpt, claude, gemini, grok, deepseek, perplexity, copilot. CapCut adds auto_edit and captions.
- Home: full blue-black space background (nebula, depth starfield) with a glossy orb and orbiting sparks. Walkie-talkie card starts hands-free continuous voice.
- Settings: notification access row, brightness permission row, AI self-test, phone guard scan, voice presets.
- APK: aether-1.12-release.apk; sha256 e0071ce0383c53ec10799d6fedc2fdd6b82d1e52d2805e69161c9a20900dc3e1.

## ৯. ভার্সন ১.১২ (বিল্ড ১৪)

- অ্যাক্সেসিবিলিটি সার্ভিসের ক্র্যাশ ঠিক করা হয়েছে: প্রতিটি নোড পড়া নিরাপদ, ট্রি ক্যাশ (২২০ মি.সে.), আর সার্ভিস নিজেকে ফোরগ্রাউন্ড নোটিফিকেশনে সচল রাখে।
- ভয়েস ইনপুটে আর Android SpeechRecognizer নেই। AETHER নিজেই মাইক রেকর্ড করে (চুপ হলে থেমে যায়), WAV ফাইল speech-to-text-এ পাঠায় (Gemini audio, তারপর Whisper)। ইংরেজি এরর লাইন নেই।
- ডিফল্ট ভয়েস: ElevenLabs Swati S (মিষ্টি বাংলা মেয়ের গলা), বিকল্প Laura, চাইলে ছেলের গলা। প্রিসেট আছে সেটিংস > ভয়েস ইঞ্জিনে। ফোনের TTS ব্যবহার হয় না।
- phone_control: একটাই সব-কাজের টুল (iManager, Phone Manager, imo সহ যেকোনো অ্যাপ খোলা, পড়া, ট্যাপ, টাইপ, স্ক্রল, সার্চ, ব্রাইটনেস, ভিডিও চালানো, লাইক/কমেন্ট/ফলো, মেসেজ পাঠানো)।
- মেসেজ: বক্স খালি, কীবোর্ড খোলে, একবারে লেখা, Send তীর চাপা (দরকারে Enter), বক্স সত্যিই খালি হলেই "পাঠিয়েছি"। নির্দিষ্ট ব্যক্তির অটো-রিপ্লাই এজেন্ট (এজেন্ট > Edit > Auto-reply) নোটিফিকেশন অ্যাক্সেস দিয়ে নিজেই উত্তর দেয় আর লগ করে। অনুমোদনের ছোট বাবল টার্গেট অ্যাপের ওপরেই আসে। "এই মেসেজ পাঠাও" বললে কার্ড ছাড়া সঙ্গে সঙ্গে যায়।
- ডিভাইস প্রোফাইল: ৪ জিবি ফোনে ৪.০ জিবি র‍্যাম দেখায়, আসল ইনস্টল করা অ্যাপের তালিকা (সিস্টেম অ্যাপ সহ) দেখায়।
- নতুন টুল: generate_image (ছবি চ্যাটেই দেখা যায়), video_transcript, phone_guard, n8n_automation, app_list; browser_ai-তে ChatGPT, Claude, Gemini, Grok, DeepSeek, Perplexity, Copilot; CapCut-এ auto_edit আর captions।
- হোম: নীল-কালো মহাকাশ (নীহারিকা, তারার গভীরতা) আর চকচকে গ্লসি অর্ব। ওয়াকি-টকি কার্ডে হাত ছাড়া একটানা কথা।

## 10. Version 1.12.1 (build 15)

- Follow-up polish for 1.12. Agents: full editor with app, on/off, auto-reply contact, logged activity, memory and past log used by the agent. Group call: member chips, add/remove live, who is speaking, mute, clear end. Settings: short Bangla and English lines under every option. Fixes in CapCut, video transcript, n8n webhook, image generation, auto-reply and the approval bubble.
- Release APK: aether-1.12.1-release.apk (1,816,052 bytes); sha256 bd38a4505cab77b377d34b256b85f59e0e43819582337572fc1d6a7387dc43a1.
- Download: https://aether-privacy-foxlbg.freebuff.site/4f1d9c7a2e60/b7a3e91c5d42/aether-1.12.1-release.apk

## ১০. ভার্সন ১.১২.১ (বিল্ড ১৫)

- ১.১২-এর পরের পলিশ। এজেন্ট: অ্যাপ, চালু/বন্ধ, অটো-রিপ্লাই কন্টাক্ট আর কাজের লগসহ পূর্ণ এডিটর; এজেন্ট নিজের স্মৃতি আর আগের লগ পড়ে কাজ করে। গ্রুপ কল: সদস্যের চিপ, কলের মাঝে যোগ/বাদ, কে বলছে, মিউট, পরিষ্কার শেষ। সেটিংস: প্রতিটি অপশনের নিচে ছোট বাংলা আর ইংরেজি লাইন। CapCut, ভিডিও ট্রান্সক্রিপ্ট, n8n, ছবি বানানো, অটো-রিপ্লাই আর অনুমোদনের বাবলের ভুল ঠিক করা হয়েছে।
- ডাউনলোড: https://aether-privacy-foxlbg.freebuff.site/4f1d9c7a2e60/b7a3e91c5d42/aether-1.12.1-release.apk

## 11. Version 1.13 (build 16)

Download: https://aether-privacy-foxlbg.freebuff.site/9c3d7e1a4f60/2a8b5d6e7c91/aether-1.13-release.apk
Size: 1,816,108 bytes
SHA-256: 0e7c59d97d2d53831278185d9722a010bc56d381033290fe0794267a0c3bac15

Voice fix: wrong ElevenLabs parameter removed, Gemini TTS moved to gemini-3.8-flash-tts, mic freed and audio focus added before playback, voice self-test added in Settings. One phone-control session, steady side glow, chat task queue, true accessibility state, Bangla-only speech-to-text and call replies, visible chat list first for messages, Meta AI guard, app-first ChatGPT, Clear all notifications, and phone control during live call.

## ১১. ভার্সন ১.১৩ (বিল্ড ১৬)

ডাউনলোড: https://aether-privacy-foxlbg.freebuff.site/9c3d7e1a4f60/2a8b5d6e7c91/aether-1.13-release.apk
সাইজ: ১,৮১৬,১০৮ বাইট
SHA-256: 0e7c59d97d2d53831278185d9722a010bc56d381033290fe0794267a0c3bac15

গলার ভয়েসের আসল কারণ ঠিক করা হয়েছে: ElevenLabs-এ ভুল প্যারামিটার সরানো, Gemini TTS নতুন মডেল gemini-3.8-flash-tts-এ, শোনানোর আগে মাইক ছেড়ে দেওয়া আর অডিও ফোকাস, সেটিংসে গলার ভয়েস সেলফ-টেস্ট। সাথে একটানা ফোন নিয়ন্ত্রণ, স্থির সাইড গ্লো, চ্যাটের কাজের লাইন, সত্যিকারের অ্যাক্সেসিবিলিটি অবস্থা, শুধু বাংলায় কথা ও উত্তর, মেসেজে আগে দৃশ্যমান চ্যাট লিস্ট, Meta AI বাঁধা, আগে ইনস্টল করা অ্যাপ খোলা, Clear all নোটিফিকেশন আর কলে থাকতে থাকতে ফোন নিয়ন্ত্রণ।

## 12. Version 1.14 (build 17) — voice-only fix

What was wrong in 1.13 (real causes):

- Gemini TTS request sent both `voice` and `prebuiltVoiceConfig` in one `voice_config` oneof. Google rejects that with 400 INVALID_ARGUMENT, so Gemini TTS never made audio in chat or call.
- ElevenLabs models used (`eleven_multilingual_v2`, `eleven_flash_v2_5`) do not list Bengali. Bangla requests now use `eleven_v4_turbo`, then `eleven_v4`, then `eleven_v3`, with stability 0.5 (the value `eleven_v3` accepts).
- Saving a Gemini key in Settings > Voice engine also wrote that key into the ElevenLabs slot, so ElevenLabs got a bad key and failed. Keys are now kept apart; an old Gemini key in the wrong slot is moved automatically at start.
- Speech playback is now checked before playing (MP3 frame/ID3 check, WAV header and size fix). A WAV that MediaPlayer cannot start falls back to AudioTrack. The self-test now waits for the line to really finish and says which engine played it.

Voice self-test in Settings now shows the engine used and a short Bangla reason for each engine that failed, and a small "Voice log" with the last tries. Phone TTS is still never used.

## ১২. ভার্সন ১.১৪ (বিল্ড ১৭) — শুধু গলার ভয়েসের ঠিক

১.১৩-এ কী ভুল ছিল (আসল কারণ):

- Gemini TTS-এর অনুরোধে একই `voice_config` oneof-এ `voice` আর `prebuiltVoiceConfig` দুটোই যাচ্ছিল। Google এটাকে 400 INVALID_ARGUMENT দিয়ে ফিরিয়ে দিত, তাই চ্যাটে বা কলে Gemini TTS কখনো শব্দ বানায়নি।
- ElevenLabs-এর যে মডেল ব্যবহার হতো (`eleven_multilingual_v2`, `eleven_flash_v2_5`) সেগুলোর ভাষার তালিকায় বাংলা নেই। এখন বাংলায় `eleven_v4_turbo`, তারপর `eleven_v4`, তারপর `eleven_v3`; stability 0.5 (`eleven_v3` যেটা নেয়)।
- সেটিংস > ভয়েস ইঞ্জিনে Gemini কী সেভ করলে সেটা ElevenLabs-এর স্লটেও চলে যেত, তাই ElevenLabs খারাপ কী পেয়ে ব্যর্থ হতো। এখন দুই কী আলাদা থাকে; পুরোনো ভুল স্লটের Gemini কী অ্যাপ শুরু হলে নিজেই ঠিক জায়গায় যায়।
- শোনানোর আগে অডিও পরীক্ষা হয় (MP3/ID3 আর WAV হেডার ও সাইজ ঠিক করা)। MediaPlayer WAV চালাতে না পারলে AudioTrack দিয়ে চলে। সেলফ-টেস্ট এখন বাক্যটা সত্যিই শেষ হওয়া পর্যন্ত অপেক্ষা করে আর কোন ইঞ্জিন শোনাল তা লেখে।

সেটিংসের গলার ভয়েস সেলফ-টেস্ট এখন কোন ইঞ্জিন চলল আর যেটা ব্যর্থ হলো তার ছোট বাংলা কারণ দেখায়, আর শেষ চেষ্টাগুলোর ছোট "ভয়েস লগ" দেখায়। ফোনের নিজের TTS এখনো ব্যবহার হয় না।

## 13. Version 1.15 (build 18) — voice must play and tasks must finish

APK: https://aether-privacy-foxlbg.freebuff.site/3b1f9c2d4a77/6e2d8f1a0c93/aether-1.15-release.apk
Size: 1,832,564 bytes
SHA-256: c14456dae2679db141b6f381002218198dfcb0d3719393f65b229623ce97468b

Voice (real causes fixed in 1.15):

- Gemini TTS body: 1.13 sent both oneof fields (HTTP 400); 1.14 sent only `voice`, which is not the documented field, so the reply had no audio. Now `speechConfig.voiceConfig.prebuiltVoiceConfig.voiceName` (TtsCodec.kt).
- Gemini TTS model: `gemini-2.5-flash-preview-tts` first, then `gemini-2.5-flash-tts`, then the old name. PCM is decoded with Base64.DEFAULT and wrapped in a 44-byte WAV header at 24000 Hz / 16 bit / 1 channel.
- ElevenLabs: model order `eleven_multilingual_v2 -> eleven_turbo_v2_5 -> eleven_flash_v2_5`, then the Bangla-capable `eleven_v4_turbo / eleven_v4 / eleven_v3`, then the default voice (Swati S). A refused model falls through to the next one. stability 0.5, similarity_boost 0.75.
- Keys: saved with `commit()` and read back. Settings shows "সেভ হয়েছে (শেষ ৪: xxxx)" only when the read-back matches. Each engine has its own field and a Clear key button. A Gemini key is never accepted in the ElevenLabs field.
- Playback: one shared `VoicePlayer` for chat, live call, self-test and caller announce. Audio focus (AUDIOFOCUS_GAIN_TRANSIENT), media stream, previous player released first, Bluetooth/headset device preferred when connected. The call microphone never starts while audio plays.
- Voice log in Settings: engine, model, real HTTP status, bytes, play yes/no, first 120 chars of error. The old "এই মুহূর্তে গলার শব্দ আসছে না" line is removed; a failure only writes one line in the log.
- Live call answers with a short Bangla greeting, then listens. Speech-to-text stays locked to Bangla; it retries silently 3 times, then one short Bangla line.
- Voice selection is stored per engine and shown as "এখন সক্রিয় গলা" in Settings.

Tasks and phone control:

- Send: send arrow (id, text, aria "Send", ImageButton), else IME action, else a coordinate tap on the bottom-right of the input bar, then checks the box is empty / the bubble appears / a tick appears. Never says "send button not found".
- imo: from a contact profile taps "Message", waits for the chat, types, sends, checks.
- Gmail: compose, confirm, tap send (or IME / top-right coordinate), wait for "Message sent" or the compose screen to close, then check the Sent folder for the subject.
- Tap fallback: nearest clickable ancestor of a text node, 2 retries with 300 ms wait, bounds centre tap, then a screen-ratio tap on a fresh root.
- Accessibility: caps at 1500 nodes and depth 60, null-safe and caught, `settingsActivity` points at the real MainActivity.
- App lookup: one PackageManager resolver with fuzzy labels, system apps and aliases (imo, iManager, Pathao).

Tests: TtsCodecTest (8), VoiceKeysTest (4), NodeFinderTest (6) all pass on the computer.

## ১৩. ভার্সন ১.১৫ (বিল্ড ১৮) — গলা শুনতে হবে আর কাজ শেষ করতে হবে

APK: https://aether-privacy-foxlbg.freebuff.site/3b1f9c2d4a77/6e2d8f1a0c93/aether-1.15-release.apk
সাইজ: ১,৮৩২,৫৬৪ বাইট
SHA-256: c14456dae2679db141b6f381002218198dfcb0d3719393f65b229623ce97468b

গলার আসল কারণ ও ঠিক (১.১৫):

- Gemini TTS: ১.১৩-এ একই oneof-এ দুটো ফিল্ড গিয়েছিল (HTTP 400); ১.১৪-এ শুধু `voice` গিয়েছিল, যেটা আসল ফিল্ড নয়, তাই শব্দ আসেনি। এখন `speechConfig.voiceConfig.prebuiltVoiceConfig.voiceName` (TtsCodec.kt)।
- Gemini মডেল: আগে `gemini-2.5-flash-preview-tts`, তারপর `gemini-2.5-flash-tts`, তারপর পুরোনো নাম। PCM Base64.DEFAULT দিয়ে খুলে ২৪০০০ Hz / ১৬ বিট / ১ চ্যানেলের ৪৪ বাইট WAV হেডারে মোড়া হয়।
- ElevenLabs: মডেলের ক্রম `eleven_multilingual_v2 -> eleven_turbo_v2_5 -> eleven_flash_v2_5`, তারপর বাংলা সমর্থিত `eleven_v4_turbo / eleven_v4 / eleven_v3`, শেষে ডিফল্ট গলা (Swati S)। একটা মডেল না নিলে পরেরটা চেষ্টা হয়। stability 0.5, similarity_boost 0.75।
- কী: `commit()` দিয়ে সেভ করে আবার পড়ে দেখা হয়। সেটিংসে "সেভ হয়েছে (শেষ ৪: xxxx)" তখনই দেখায় যখন পড়া কী মেলে। দুই ইঞ্জিনের আলাদা ঘর আর আলাদা "কী মুছুন" বাটন। ElevenLabs ঘরে Gemini কী নেওয়া হয় না।
- শোনানো: চ্যাট, লাইভ কল, সেলফ-টেস্ট আর কলার ঘোষণার জন্য একটাই `VoicePlayer`। অডিও ফোকাস (AUDIOFOCUS_GAIN_TRANSIENT), মিডিয়া স্ট্রিম, নতুন শোনানোর আগে আগেরটা ছেড়ে দেওয়া, ব্লুটুথ/হেডসেট থাকলে সেখানে বাজানো। শব্দ চলার সময় কলে মাইক চালু হয় না।
- সেটিংসের ভয়েস লগ: ইঞ্জিন, মডেল, আসল HTTP স্ট্যাটাস, বাইট, শব্দ হয়েছে কি না, ভুলের প্রথম ১২০ অক্ষর। পুরোনো "এই মুহূর্তে গলার শব্দ আসছে না" লাইন বাদ; ব্যর্থ হলে শুধু লগে এক লাইন যায়।
- লাইভ কল ছোট বাংলা সম্ভাষণে উত্তর দেয়, তারপর শোনে। স্পিচ-টু-টেক্সট বাংলাতেই থাকে; ৩ বার চুপচাপ আবার চেষ্টা করে, তারপর এক ছোট বাংলা লাইন।
- বাছা গলা প্রতি ইঞ্জিনে আলাদা রাখা আর সেটিংসে "এখন সক্রিয় গলা" দেখায়।

কাজ ও ফোন নিয়ন্ত্রণ:

- পাঠানো: সেন্ড অ্যারো (আইডি, লেখা, aria "Send", ImageButton), না মিললে IME অ্যাকশন, না মিললে ইনপুট বারের নিচ-ডান কোণে কোঅর্ডিনেট ট্যাপ, তারপর বক্স খালি / বাবল / টিক দেখে যাচাই। "সেন্ড বাটন পাইনি" আর বলে না।
- imo: প্রোফাইল থেকে "Message" চাপে, চ্যাটের জন্য অপেক্ষা করে, লেখে, পাঠায়, যাচাই করে।
- Gmail: ড্রাফট, অনুমতি, সেন্ড (বা IME / উপরে-ডানে কোঅর্ডিনেট), "Message sent" বা কম্পোজ বন্ধ হওয়ার অপেক্ষা, তারপর Sent ফোল্ডারে সাবজেক্ট দেখে যাচাই।
- ট্যাপ ফলব্যাক: লেখার নোডের নিকটতম ক্লিকযোগ্য প্যারেন্ট, ৩০০ মি.সে. ব্যবধানে ২ বার, বাউন্ডের মাঝে ট্যাপ, শেষে নতুন রুটে স্ক্রিন-অনুপাত ট্যাপ।
- অ্যাক্সেসিবিলিটি: সর্বোচ্চ ১৫০০ নোড আর গভীরতা ৬০, সব null-safe ও ধরা, `settingsActivity` আসল MainActivity-তে।
- অ্যাপ খোঁজা: একটাই PackageManager রিসলভার, ফাজি নাম, সিস্টেম অ্যাপ আর উপনাম (imo, iManager, Pathao) সহ।

পরীক্ষা: TtsCodecTest (৮), VoiceKeysTest (৪), NodeFinderTest (৬) — সব কম্পিউটারে পাস।

## 14. Version 1.16 (build 19)

Download: https://aether-privacy-foxlbg.freebuff.site/3b1f9c2d4a77/5e8d1c9a2b47/aether-1.16-release.apk
Size: 1,865,332 bytes. sha256: f87e70735836f1df149f2d692b661014362df6c8a3614578148af053395c5760

Fixes from the 1.15 phone test:
- Message vs call routing runs before any tap ("msg dite" = send, "call dao" = call, mixed sentences in order).
- Fuzzy contact match: "Badsha" finds "Badsha M" in Imo and other chat apps; Imo profile taps Message; phone contact fallback.
- Self-scan ("nijeke scan kor") reads real facts: accessibility service, screen nodes, current app, overlay, network, last voice result. No made-up permissions, no question at the end.
- YouTube: one verified flow (play, like, subscribe, comment) with real state checks; fails with the exact step instead of blaming a mini player.
- "ভয়েস ঠিক করো" button in Settings runs key saved -> key accepted -> audio received -> audio played and makes the first working engine active.

## ১৪. ভার্সন ১.১৬ (বিল্ড ১৯)

ডাউনলোড: https://aether-privacy-foxlbg.freebuff.site/3b1f9c2d4a77/5e8d1c9a2b47/aether-1.16-release.apk
সাইজ: ১,৮৬৫,৩৩২ বাইট। sha256: f87e70735836f1df149f2d692b661014362df6c8a3614578148af053395c5760

১.১৫ ফোন টেস্টের ঠিক করা সমস্যা:
- মেসেজ আর কলের রুটিং আগে থেকেই ঠিক হয় ("msg dite" = মেসেজ, "call dao" = কল, একসাথে দুটো থাকলে বলার ক্রমে)।
- "Badsha" লিখলেই "Badsha M" পাওয়া যায় (Imo ও অন্য চ্যাট অ্যাপে); Imo প্রোফাইলে Message বাটন চাপে; ফোন কন্টাক্ট ফলব্যাক আছে।
- "নিজেকে স্ক্যান কর" এখন সত্যি তথ্য দেখায়: অ্যাক্সেসিবিলিটি সেবা, স্ক্রিনের নোড, এখন কোন অ্যাপ, ওভারলে, নেটওয়ার্ক, শেষ ভয়েস ফল। বানানো পারমিশন নেই, শেষে প্রশ্ন করে না।
- YouTube: প্লে, লাইক, সাবস্ক্রাইব, কমেন্ট একসাথে যাচাই করে; কোন ধাপে আটকেছে সেটাই বলে, মিনি প্লেয়ারকে দোষ দেয় না।
- Settings-এ "ভয়েস ঠিক করো" বাটন: কী সেভ → কী গ্রহণ → অডিও আসা → ফোনে বাজা — প্রতিটা ধাপের ছোট বাংলা ফল দেখায় আর যেটা আগে শব্দ দেয় সেটাই সক্রিয় করে।

## 15. Version 1.16.1 (build 20)

Download: https://aether-privacy-foxlbg.freebuff.site/3b1f9c2d4a77/8a3e7f1c5d92/aether-1.16.1-release.apk
Size: 1,865,332 bytes. sha256: 8fbc196b9ee0622ea85a1d95f52690fb59f2b05aca29d8cafcbd2615c5988b41

Verification pass fixes: question/remark guard in routing, message body kept after commas and with "je", mixed sentences in order, send is "verified" only on a new bubble or new tick (box empty alone is not confirmed), call search never types in the message box, call "verified" only on the real call screen, group chats no longer beat a person in contact match, YouTube mini player must be gone and "playing" needs the Pause control on the watch screen.

## ১৫. ভার্সন ১.১৬.১ (বিল্ড ২০)

ডাউনলোড: https://aether-privacy-foxlbg.freebuff.site/3b1f9c2d4a77/8a3e7f1c5d92/aether-1.16.1-release.apk
সাইজ: ১,৮৬৫,৩৩২ বাইট। sha256: 8fbc196b9ee0622ea85a1d95f52690fb59f2b05aca29d8cafcbd2615c5988b41

যাচাই পাসের ঠিক করা: প্রশ্ন/বকাঝকা আর কমান্ড আলাদা, কমার পরে বা "je" থাকলেও মেসেজের কথা কাটে না, একসাথে দুটো কমান্ড বলার ক্রমে চলে, নতুন বাবল বা নতুন টিক দেখলেই কেবল "পাঠানো হয়েছে" বলে (শুধু বাক্স খালি হলেই নয়), কলের সময় সার্চের ঘরে না মেসেজের ঘরে লেখে, আসল কল স্ক্রিন দেখলেই কল যাচাই, গ্রুপ চ্যাট মানুষের নামকে হারায় না, YouTube-এ মিনি প্লেয়ার সরে না গেলে থেমে আসল কারণ বলে আর "চলছে" কেবল আসল Pause বাটন দেখলেই বলে।

## ১৬. AETHER 1.17 (versionCode 21)

ডাউনলোড: https://aether-privacy-foxlbg.freebuff.site/3b1f9c2d4a77/d1f7a9c3e5b2/aether-1.17-release.apk
সাইজ: ২,০৩২,৩১৫ বাইট। sha256: c700af9ea79b457af3db218f6123d1af4fc9a26351753386f0a5f05e426436af

নতুন কী আছে:
- গান/ভিডিও চালানোর কমান্ড (charo, chalao, bajao, play, sunao, gan, song) এখন সরাসরি যাচাই করা ইউটিউব ফ্লোতে যায়; Pause বাটন না দেখা গেলে কখনো "বাজছে" বলে না। যাচাই না করা "চালিয়ে দিয়েছি / পাঠিয়ে দিয়েছি" লেখা ব্লক করা হয়। chat থেকে **markdown**, ## আর - চিহ্ন সরানো হয়।
- ভয়েস: ElevenLabs আর Gemini দুটোই ব্যর্থ হলে ফোনের নিজের গলা দিয়ে শেষ চেষ্টা (সেটিংসে "ফোনের গলায় ব্যাকআপ", ডিফল্টভাবে চালু)।
- প্রতিটি কাজের আগে টুলের নাম আর তথ্যের ধরন/সীমা যাচাই; ভুল হলে এক লাইনে বাংলা বার্তা। শেষ ২৫টি কাজের রেকর্ড: Settings → নতুন টুল → অ্যাক্টিভিটি।
- Room মেমোরি: যোগ, খোঁজা, বন্ধ করা, মোছা, JSON এক্সপোর্ট/ইমপোর্ট, পুরনো নোট কপি (পুরনো ফাইল মুছে না)। মেমোরিতে সেভ কেবল আপনি বললে বা অনুমতি দিলে।
- WorkManager অটোমেশন: ম্যানুয়াল/সময়সূচি/ব্যাটারি/চার্জিং ট্রিগার, শর্ত, অ্যাকশন, যাচাই, ইতিহাস, বাতিল, ৩ বার পর্যন্ত রিট্রাই, ব্যর্থতার কারণ।
- SAF ফাইল পড়া (টেক্সট আর পিডিএফ, সীমিত মেমোরিতে), সারসংক্ষেপ, ফাইলের নাম দিয়ে খোঁজা; কখনো মোছে/বদলায়/শেয়ার করে না।
- সূত্রসহ রিসার্চ টুল: পাতা অবিশ্বস্ত তথ্য, ভেতরের নির্দেশ মানে না, সবসময় সূত্রের লিংক দেয়।
- ডিভাইস মনিটর: আসল ব্যাটারি, চার্জিং, মেমোরি চাপ, অ্যাপের স্বাস্থ্য, শেষ সমস্যা।
- self-scan এখন শেষ সমস্যার তালিকা দেখায়; অ্যাডমিন/ফাউন্ডারকে কোড ঠিক করতে বলা, নিজের প্রশংসা করা আর বানানো কারণ বলা সিস্টেম প্রম্পটে নিষিদ্ধ।

## ১৭. AETHER 1.18 (versionCode 22)

ডাউনলোড: https://aether-privacy-foxlbg.freebuff.site/3b1f9c2d4a77/e7b2c9a4f1d6/aether-1.18-release.apk
সাইজ: ২,০৪৮,৭৫৯ বাইট। sha256: 119cece2dfa82f09ab86658fce5d61b1228ff861bf2604ef41b06ef1bec4cace

নতুন কী আছে:
- লম্বা কাজের জন্য আসল ফোরগ্রাউন্ড সার্ভিস: কম গুরুত্বের স্থায়ী নোটিফিকেশন "AETHER কাজ করছে", কাজ চললেই ব্যাকআপ লক, শেষ হলেই ছাড়া হয়। কাজের মাঝে অ্যাপ মার খেলে START_STICKY আবার চালু করে আর সেভ করা কমান্ড আবার শুরু করে।
- Settings-এ "ব্যাকগ্রাউন্ডে চলতে দাও" বাটন: Vivo iManager/অটোস্টার্ট ও ব্যাটারি পেজ খোলে, না খুললে বাংলা+ইংরেজিতে ম্যানুয়াল ধাপ দেখায় (Android কোড থেকে এই সেটিং বদলানো যায় না)।
- অনুমতি বন্ধ থাকলে চ্যাটের নিচে এক-ট্যাপ কার্ড; আসল অবস্থা প্রতিবার নতুন করে পড়া হয়।
- অপেক্ষা এখন ছোট ছোট ব্যবধানে (আসল নোড এলেই থামে), সাধারণ পপআপ বন্ধকারী, কিবোর্ড নিচে চাপা বাটন শনাক্ত।
- Like / subscribe / comment পাঠানোতে ৩টি আলাদা চেষ্টা; সব ব্যর্থ হলে "FAILED at: <ধাপ>" লাইন।
- মডেল, খোঁজা, পাতা পড়া, অপেক্ষা — সবতে সময়ের সীমা; সময় শেষ হলে ধাপের নামসহ বাংলা বার্তা, একবার আবার চেষ্টা।
- বাংলা/ইমোজি/লম্বা লেখা: ক্লিপবোর্ড পেস্ট এবং ভাগ করে লেখা, বক্সে লেখা মিলিয়ে দেখা হয়।
- স্ক্রিনশট ১০৮০ পিক্সেলে ছোট ও RGB_565, ব্যবহারের পরেই ছাড়া হয়।
- ফোন বন্ধ থাকার সময় মিস হওয়া রিমাইন্ডার আর সময়সূচি অ্যাপ খোলার পর চলে এবং ইতিহাসে "মিসড" আসল সময়সহ লেখা হয়।

## ১৮. AETHER 1.19 (versionCode 23)

ডাউনলোড: https://aether-privacy-foxlbg.freebuff.site/3b1f9c2d4a77/f3a8d6b2c9e1/aether-1.19-release.apk
সাইজ: ২,০৮১,৫২৭ বাইট। sha256: 79a797d580ac3fc6c9e6d1c3d69659b2eafbf7ddbafc5bb335e8a728988cf74b

নতুন কী আছে:
- মেসেজ পাঠানোর ধাপ নতুন করে লেখা: অপেক্ষা এখন নোড এলে থামে, পপআপ বন্ধ হয়, কিবোর্ড খুললে বক্স আবার পড়া হয়, বক্স পুরো মুছে লেখা হয় ও মিলিয়ে দেখা হয়, কিবোর্ডের উপরে সেন্ড বাটন খোঁজা হয়। নতুন মেসেজ বুদবুদ বা নতুন টিক দেখা গেলেই কেবল "পাঠানো হয়েছে" বলা হয়; না হলে শেষে "FAILED at: <ধাপ> (text, id_or_desc, coordinate)" লেখা আসে।
- Like, follow, subscribe, play, search, ভিডিও খোলা, অ্যাপ খোলা, কমেন্ট — সবখানে ৩টি আলাদা চেষ্টা ও FAILED লাইন।
- চ্যাটের ছবি ১০২৪ পিক্সেলে সীমাবদ্ধ; মেমোরি কম হলে চ্যাটের ছবি ও অস্থায়ী ফাইল ছাড়া হয়।
- screen_find_contact: চ্যাট তালিকা নিজে পড়ে ও স্ক্রল করে বাংলা বা ইংরেজি নামে (যেমন "বাচ্চা") চ্যাট খুঁজে খোলে, তারপর যাচাই করা সেন্ড ফ্লো-তে দেয়। তালিকা শেষে না পেলে সৎভাবে বলে দেয়।
- চ্যাট ও এজেন্ট কাজের ইতিহাস এখন ফোনের Room ডেটাবেসে থাকে; চ্যাটের উপরে "নতুন চ্যাট" ও "চ্যাট তালিকা" বাটন (খোলা, মুছুন)।
- More → TikTok ম্যানেজার (ব্যাকগ্রাউন্ড): কমেন্ট পড়া ও পোস্ট ফ্লো শুরু করা যায়; স্ক্রিন বন্ধ বা ফোন লক থাকলে বাংলায় বলে থেমে যায়। শেষ পোস্ট বাটন নিজে চাপতে হবে।
- এজেন্ট টিম পাতায় "AETHER যে শিক্ষা মনে রাখে": "ei jinis mone rakho" বললে কার্ড মেনে নিলে শিক্ষা সেভ হয়, তালিকা দেখা ও রিসেট করা যায়; নতুন জিনিস শেখানোর সুইচ আছে।

## ১৯. AETHER 1.19.1 (versionCode 24)

ডাউনলোড: https://aether-privacy-foxlbg.freebuff.site/3b1f9c2d4a77/b9d4e7a1c6f3/aether-1.19.1-release.apk

1.19-এর রিভিউতে পাওয়া বাগের ছোট ফিক্স:
- ফোরগ্রাউন্ড সার্ভিস চালু হতে না পারলে (যেমন Android 14 ব্যাকগ্রাউন্ড থেকে না দিলে) সার্ভিস সঙ্গে সঙ্গে বন্ধ হয়; আগে এটি অ্যাপ ক্র্যাশ করাতে পারত। TikTok ম্যানেজার এখন সার্ভিস না চললে বাংলায় নোট দেখায়।
- ব্যাকআপ এক্সপোর্ট/রিস্টোর আবার চ্যাট ইতিহাস সঙ্গে নেয় (Room Rees-এর সাথে chat.json আপডেট থাকে; রিস্টোরের পর Room চ্যাট মুছে chat.json আবার পড়া হয়)।
- চ্যাট সেভ একটার পর একটা চলে, পুরনো সেভ নতুন সেভকে মুছতে পারে না; মেসেজ সেভ এক ট্রানজ্যাকশনে হয়।

## ২০. AETHER 1.19.2 (versionCode 25)

ডাউনলোড: https://aether-privacy-foxlbg.freebuff.site/3b1f9c2d4a77/c7d2e4f6a8b1/aether-1.19.2-release.apk
সাইজ: ২,০৯৭,৯০৭ বাইট। sha256: 66b7c8dd0d09998a12d2a60038e3105d94f3a8721756ac33f2e78635cf268440

আসল ফোনে (Vivo Y03t) দেখা বাগের ফিক্স:
- আধুনিক WhatsApp / imo-তে সেন্ড তীরটা মেসেজ পিলের বাইরে আলাদা গোল বাটন। এখন সেটি content-desc (Send / পাঠান, ছোট-বড় হাতের অক্ষর যেকোনো), view id (com.whatsapp:id/send ইত্যাদি) বা পিলের ডানে থাকা ডানদিকের গোল clickable বাটন হিসেবে খুঁজে চাপা হয়। লেখা টাইপ করার পরে ও কিবোর্ড খোলার পরে স্ক্রিন আবার পড়ে ২.৬ সেকেন্ড পর্যন্ত অপেক্ষা করা হয়, কারণ WhatsApp-এ খালি বক্সে মাইক থাকে আর লেখা থাকলে তীর আসে।
- কিবোর্ডের Enter আর অন্ধভাবে চাপা হয় না; একাধিক লাইনের বক্সে (WhatsApp/imo) Enter নতুন লাইন দেয়, তাই সেটি বাদ। শেষ চেষ্টায় ট্যাপ হয় বক্সের সারির একেবারে ডান ধারে, বক্সের মাঝ-উচ্চতায় (পিলের ভেতরের + বা ইমোজি বাটনে নয়)।
- চ্যাট আগে থেকেই খোলা থাকলে (হেডারে নাম দেখা গেলে) আর "চ্যাট পাওয়া যায়নি" বলে না; সরাসরি সেই চ্যাটে পাঠায়। তালিকায় নাম দুই টেক্সট নোডে ভাগ থাকলেও ("Badsha" + "M") আর "Badsha M" / "Badsha" / "BadshaM" মিলিয়ে দেখা হয়। তালিকায় না পেলে অ্যাপের সার্চ আইকন/সার্চ ঘরে নাম লিখে খোঁজা হয়।
- একই বক্সে মেসেজ দুইবার লেখা হয় না: আগের লেখা থাকলে আগে পুরো মুছে খালি হয়েছে কি না দেখা হয়, না মুছলে নতুন লেখা টাইপ না করে সৎভাবে জানায়।
- পাঠানো নিশ্চিত করা আগের মতোই: নতুন বুদবুদ বা নতুন টিক দেখলেই কেবল "পাঠানো হয়েছে"। আগে টাইপ করা লেখাটা নিজেই "আগে ছিল" তালিকায় ঢুকে নতুন বুদবুদ ধরা পড়ত না, সেটি ঠিক হয়েছে। ব্যর্থ হলে বাংলায় কারণ (সেন্ড বাটন পাওয়া যায়নি / নিশ্চিত হয়নি) বলা হয় আর লেখা বক্সে রেখে দেওয়া হয় যাতে নিজে চাপা যায়।

## ২১. AETHER 1.19.3 (versionCode 26)

ডাউনলোড: https://aether-privacy-foxlbg.freebuff.site/3b1f9c2d4a77/d1e3f5a7b9c2/aether-1.19.3-release.apk
সাইজ: ২,০৯৭,৯০৭ বাইট। sha256: f6a562dbfa28ee401a29ecd6b747f73bd1221c68650d994e8a124728ab11dd91

ফিক্স:
- YouTube সার্চ: "Search YouTube" ম্যাগনিফায়ার (content-desc / search_icon id) আগে খুঁজে চাপা হয়; মাইক ("Voice search") কখনোই চাপা হয় না। সার্চ ঘর ও কিবোর্ডের জন্য অপেক্ষা, লেখা, কিবোর্ডের সার্চ বা সাজেশন, ফল না এলে সৎ ব্যর্থতা। ভয়েস ওভারলে ("Listening...", "Try saying") এলে Back দিয়ে বন্ধ করা হয়। "বাজছে" কেবল তখনই বলা হয় যখন Pause বাটন দেখা যায় বা এলাপ্সড সময় সত্যিই বাড়ে।
- স্ক্রিন পড়া: শুধু আসল অ্যাপ উইন্ডো পড়া হয় (নোটিফিকেশন শেড, কুইক সেটিংস, স্ট্যাটাস বার নয়); পুরো ট্রি, ৩০০০ নোড পর্যন্ত, খালি ট্রি হলে ২ সেকেন্ড পর্যন্ত আবার চেষ্টা; সীমা লাগলে "(screen read ...)" নোট লেখা থাকে, চুপচাপ কাটা হয় না। এরর লাইনের "Screen:" এখন পুরো লেখা দেখায়।
- TikTok ম্যানেজার: পড়ার আগে ফোরগ্রাউন্ড অ্যাপ TikTok কি না দেখে; না হলে TikTok খোলে ও আবার দেখে। শেড/কুইক সেটিংস থাকলে সৎ বাংলা বার্তা দিয়ে থামে, শেড পড়ে না।
- সেটিংস ধাপ: প্রতিটি ধাপের আগে ফোরগ্রাউন্ড প্যাকেൻ যাচাই ও দরকারে অ্যাপ আবার খোলা; Recents/শেডে ট্যাপ করে না; "About phone", "System update" ইত্যাদি Settings সার্চ ঘরে লিখে ফলাফলে ট্যাপ করা হয়।open_settings "about" সরাসরি About phone খোলে।
- বাংলা লেখা: "মেসেজ পাঠানো হয়েছে কিনা নিশ্চিত হওয়া যায়নি", "এই কাজে 'x' নামের তথ্যটা ব্যবহার করা যায় না"। TikTok ম্যানেজারের বাটন/লেবেল এখন বাংলা প্রথম, নিচে ছোট ইংরেজি লাইন।
- 1.19.2-এর সেন্ড ফিক্স অপরিবর্তিত।

## ২২. AETHER 1.19.4 (versionCode 27)

ডাউনলোড: https://aether-privacy-foxlbg.freebuff.site/3b1f9c2d4a77/a4d8f1c6e2b9/aether-1.19.4-release.apk
সাইজ: ২,১৩০,৬৭৯ বাইট। sha256: f3f70868289a47ed12e19f6db5d180702579ce776d55586fcb231ab0b87f75b1

ফিক্স:
- ভুয়া অজুহাত বন্ধ (ExcuseGuard): কোনো টুল বা ধাপ ব্যর্থ হলে উত্তরে এখন (ক) ব্যর্থ টুল ও ধাপের নাম, (খ) টুল ফলাফল/এক্সসেপশনের আসল ইংরেজি ত্রুটি (HTTP স্টেটাসসহ), (গ) এক লাইনের স্পষ্ট বাংলা কারণ থাকে। "স্ক্রিন পড়ার সিস্টেমে সমস্যা", "অ্যাক্সেসিবিলিটি পারমিশন চেক করে নিতে হবে", "সেটিংস থেকে ঠিক করে দিলে", "তুমি একটু নিজে গানটা চালিয়ে নাও", "আমি ঠিক করে নিচ্ছি", "কোন দিক ঠিক করব" — এই বাক্যগুলো আর কখনো উত্তর হিসেবে যেতে পারে না; গার্ড সেগুলো বদলে আসল ত্রুটির রিপোর্ট বসায়। আসল অ্যাক্সেসিবিলিটি চেক (সেটিং চালু + সার্ভিস সংযুক্ত কি না) না মিললে অ্যাক্সেসিবিলিটির কথা বলা হয় না। "kon tool ki hocche / কী হচ্ছে / what is wrong" জিজ্ঞেস করলে শেষ ব্যর্থ ধাপ ও আসল কারণ জানায়।
- YouTube গান: open_app → ফোরগ্রাউন্ড প্যাকেজ com.google.android.youtube যাচাই (না মিললে একবার আবার খোলে) → "Search YouTube"/search_icon (মাইক কখনো নয়) → সার্চ ঘরে লেখা → প্রথম ফল/প্লে → Pause বাটন বা এলাপ্সড সময় দিয়ে বাজছে কি না যাচাই। পুরো চেষ্টা ব্যর্থ হলে ফ্রেশ নোড ট্রি, refresh ও YouTube আবার খুলে একবার পুরো রিট্রাই, তারপরই আসল ত্রুটি।
- ভয়েস (ElevenLabs): HTTP স্টেটাস ও আসল error body আর গেলা হয় না। 402 এ "ElevenLabs ক্রেডিট শেষ (HTTP 402)" এবং কী করতে হবে (elevenlabs.io-তে Usage, রিসেটের অপেক্ষা, ফ্রি ভয়েস) লেখা আসে। Voice Design/সেভ অনুরোধে voice_description ২০–১০০০ অক্ষরের মধ্যে পাঠানো হয়; কী-তে voices-write অনুমতি না থাকলে বা প্ল্যানে Voice Design না থাকলে আসল ইংরেজি ত্রুটি + বাংলা লাইন দেখিয়ে Voice Design বন্ধ করে সেভ করা গলা বাছতে বলে।
- সেভ করা গলা: Swati S (q4yUdydpWxqfmkQH7gK7, প্রথম), Laura, Arfa, Bhumi — এক চাপে সক্রিয় হয়। "Load my ElevenLabs voices" GET /v1/voices থেকে তালিকা আনে; ব্যর্থ হলে আসল HTTP ত্রুটি + বাংলা কারণ দেখায়।
- ফ্রি অনলাইন ভয়েস (কী ছাড়া): Microsoft Edge read-aloud WebSocket। বাংলা মেয়ে: bn-BD-NabanitaNeural → bn-IN-TanishaaNeural; ছেলে: bn-BD-PradeepNeural → bn-IN-BashkarNeural। ক্রম: ElevenLabs/Gemini → Edge → ফোনের TTS ব্যাকআপ (ডিফল্ট চালু, শেষ চেষ্টা)। ElevenLabs ও Gemini সীমা শেষ হলেও গলা চলে।
- গলার পরীক্ষা: কোন ইঞ্জিন সত্যিই শব্দ দিল তা লেখে (ok:edge / ok:local সহ)। ফোনের TTS বাজলে "কোনো শব্দ আসেনি" আর বলে না।
- মেসেজ: 1.19.3-এর সেন্ড ফ্লো অপরিবর্তিত; বক্স খালি হওয়া ও লেখা বসার যাচাই এখন একই SendControl নিয়মে (ইউনিট টেস্টসহ)।

ইউনিট টেস্ট: ১৫১টি, ০ ব্যর্থ। ফোনে যাচাই করা হয়নি (এই পরিবেশে ফোন/এমুলেটর নেই)।


---

## 21. Version 1.19.7 (versionCode 30) — voice repair

- Live-call VAD now uses an adaptive noise floor (phone ambient floor was 900-1500 RMS while the
  fixed threshold was 700, so rounds never ended). Speech threshold is
  `max(700, noiseFloor*1.8 + 250)`; speech start and silence end use hysteresis.
- Live-call TTS playback keeps `MODE_IN_COMMUNICATION` and restores it after speech; audio focus is
  per playback generation and cache files are unique per playback.
- Approval bypass removed: every outbound message/post/call needs the confirmation card. Approval
  is one-time, bound to the exact action (name + arguments + full preview) and expires after 2 min.
- Accessibility service no longer starts a foreground notification (was stuck CONNECTING on some
  phones); screen watch now has `canTakeScreenshot`; Boot receiver restores alarms after reboot.
- Permissions note: `WRITE_SETTINGS` is requested only for the brightness setting action the user
  asks for; AETHER opens the system screen for the user to allow it, and does not change other
  system settings. `RECEIVE_BOOT_COMPLETED` re-arms existing reminders/reports/follow-ups only.
- All unit tests are JVM/mock only. On-device items stay NOT TESTED until tested on the phone.

Source ZIP (v1.19.6 / vc29): https://aether-privacy-foxlbg.freebuff.site/3b1f9c2d4a77/a1c7e5f9b3d2/aether-1.19.6-source.zip
