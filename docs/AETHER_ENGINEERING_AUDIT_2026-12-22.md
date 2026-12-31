# AETHER Engineering Audit — 2026-12-22

Read-only audit. No source file, Gradle file, manifest, resource or test was changed. Only this document was created.
Evidence labels: **VERIFIED** (seen in source, tool output or command result), **LIKELY** (supported, not reproduced), **UNVERIFIED** (not tested), **BLOCKED** (cannot proceed here).

---

## A. Audit scope and method

### What was inspected (read-only)
- Root: `settings.gradle`, `build.gradle`, `gradle.properties`, `gradle/wrapper/gradle-wrapper.properties`, `local.properties`, `app/build.gradle`, `app/proguard-rules.pro`, `.gitignore`.
- Manifest: `app/src/main/AndroidManifest.xml`, `res/xml/accessibility_service_config.xml`, `res/xml/network_security_config.xml`, `res/xml/file_paths.xml`, `res/values/strings.xml`, `res/values-bn/strings.xml`.
- Source (95 main `.kt` files): full read of `ExcuseGuard.kt`, `Claims.kt`, `ActionGuard.kt`, `SendControl.kt`, `YouTubeCheck.kt`, `YouTubeSearch.kt`, `VoiceDesign.kt`, `EdgeTtsCodec.kt`, `EdgeTts.kt`, `VoiceEngine.kt`, `VoicePlayer.kt`, `VoiceRecorder.kt`, `VoiceLog.kt`, `TikTokWindow.kt`, `TikTokManager.kt`, `AssistantAccessibilityService.kt`, `MainActivity.kt`, `TaskForegroundService.kt`, `LiveCallService.kt`, `IncomingCallReceiver.kt`, `VoiceRecorder.kt`, `Tools.kt`, `Prefs.kt`, `HistoryDb.kt`, `Backup.kt`, `Agent.kt`, `ActionLog.kt`, `ErrorLog.kt`, `FlowPolicy.kt`, `WorkflowWorker.kt`; targeted read of `AppViewModel.kt` (3656 lines), `ToolExecutor.kt` (2939), `UniversalAutomator.kt` (2693), `SettingsScreen.kt` (1772), `LlmClient.kt`.
- Tests (23 files, 151 `@Test`): inspected test result XML and test names/counts.
- Docs in repo: `PRIVACY.md`, `STORE_LISTING.md`, `TEST_CHECKLIST.md`, `install-guide.md`, `site/*`.

### Foundation docs
The uploaded Foundation (9 docs incl. `00_START_HERE.md`, `07_PROJECT_STATE_REGISTER.md`) and Skills pack (9 docs) are **not present** in this workspace: `glob **/*.md` and `find` found no such files. **VERIFIED absent.** This audit compares the baseline values stated in the task brief (versionName 1.15, versionCode 17, minSdk 26, targetSdk 34) against the real repo.

### Commands run (from workspace root)
| Command | Exit | Result |
|---|---|---|
| `git branch --show-current; git log; git status --short; git ls-files` | 0 | Branch `freebuff/c1aba8c198eee1dbd2403d79`; 2 commits (2026-12-16 import); 0 tracked files; 33 untracked entries |
| `./gradlew --version` | 0 | Gradle 8.9, Launcher JVM 17.0.21.1 (Adoptium) |
| `./gradlew test --max-workers=1 --no-daemon` | **0** | BUILD SUCCESSFUL in 3m 53s; 46 suites (debug+release), 302 executions, 0 failures, 0 errors, 0 skipped (= 151 distinct tests) |
| `./gradlew assembleDebug --max-workers=1 --no-daemon` | **0** | BUILD SUCCESSFUL in 1m 36s; `app-debug.apk` 11,709,980 bytes, sha256 `1a0a4c01ce29425224dd5d6018e757a5ac011826626d6362aede7449a2b5011d` |
| `./gradlew lint --max-workers=1 --no-daemon` | **1** | BUILD FAILED in 2m 21s; **3 errors, 42 warnings** |
| `./gradlew assembleRelease -x lintVitalRelease -x lintVitalAnalyzeRelease -x lintVitalReportRelease --max-workers=1 --no-daemon` | **0** | BUILD SUCCESSFUL in 2m 8s; `app-release.apk` 2,130,679 bytes, sha256 `437c540b0780fe92b032f3aa30359192f019fa519294248d008a55b0c9cefe97` |
| `aapt dump badging` (debug, fresh release, published 1.19.4) | 0 | All three: `com.yasin.assistant`, versionCode 27, versionName 1.19.4, sdk 26, target 35, compileSdk 35 |
| `apksigner verify --print-certs` (published 1.19.4, fresh debug, fresh release) | 0 | All signed by `CN=Android Debug`, cert SHA-256 `b62c9c50…bcee0a` |
| `sha256sum aether-1.19.4-release.apk site/public/…/aether-1.19.4-release.apk dist/aether-1.19.4-release.apk` | 0 | All three identical: `f3f70868289a47ed12e19f6db5d180702579ce776d55586fcb231ab0b87f75b1`, 2,130,679 bytes |

Toolchain note: `/tmp/tools` (JDK + Android SDK) was absent at audit start. JDK 17 (Adoptium 17.0.21.1) and Android SDK (platform 35, build-tools 35.0.0/34.0.0, platform-tools) were installed into `/tmp/tools` to run the real tasks. No project file was changed (`local.properties` already pointed to `/tmp/tools/sdk`).

---

## B. Verified project facts

| Fact | Value | Evidence | Label |
|---|---|---|---|
| applicationId / namespace | `com.yasin.assistant` | `app/build.gradle:18-22`; aapt badging | VERIFIED |
| compileSdk / minSdk / targetSdk | 35 / 26 / 35 | `app/build.gradle:19,23-24`; aapt | VERIFIED |
| versionName / versionCode (source) | 1.19.4 / 27 | `app/build.gradle:25-26` | VERIFIED |
| versionName / versionCode (published APK) | 1.19.4 / 27 | `aapt dump badging aether-1.19.4-release.apk` | VERIFIED |
| AGP | 8.7.3 | root `build.gradle:2` | VERIFIED |
| Kotlin / Compose compiler plugin | 2.0.21 / 2.0.21 | root `build.gradle:3-4` | VERIFIED |
| KSP | 2.0.21-1.0.28 | root `build.gradle:5` | VERIFIED |
| Gradle wrapper | 8.9 | `gradle-wrapper.properties`; `./gradlew --version` | VERIFIED |
| JDK required | 17 (Java 17 source/target, jvmTarget 17) | `app/build.gradle` compileOptions/kotlinOptions | VERIFIED |
| buildTypes | debug: minify off. release: minify + shrinkResources, proguard rules | `app/build.gradle` | VERIFIED |
| Signing | No `keystore.properties` present → release is signed with the debug key. Cert DN `C=US, O=Android, CN=Android Debug`, SHA-256 `b62c9c5045c64d725a15d0f4bacb3c89280af93d0b6185c7c500566627bcee0a`. Keystore file sits in `~/.android/debug.keystore` (persistent home). No secret printed. | `app/build.gradle:3-11,29-45`; apksigner | VERIFIED |
| Reproducible build | Fresh `assembleRelease` gives the same byte size (2,130,679) but a different sha256 (`437c540b…`) than the published APK (`f3f70868…`). Builds are not byte-reproducible. | sha256sum | VERIFIED |
| Published APK copies | Root, `dist/`, `site/public/3b1f9c2d4a77/a4d8f1c6e2b9/` are byte-identical | sha256sum | VERIFIED |
| Repositories | `google()`, `mavenCentral()`, `gradlePluginPortal()`; `FAIL_ON_PROJECT_REPOS` | `settings.gradle` | VERIFIED |
| Dependencies | Compose BOM 2024.10.01 (ui, foundation, material3), activity-compose/ktx 1.9.3, lifecycle 2.8.7, core-ktx 1.13.1, security-crypto 1.1.0-alpha06, coroutines-android 1.8.1, Room 2.6.1 (+KSP), Work 2.10.0, junit 4.13.2, org.json 20231013 | `app/build.gradle:72-91` | VERIFIED |
| Source tree | 1 module `:app`; 95 main `.kt` = 28,733 lines; 23 test `.kt` = 1,971 lines, 151 `@Test`; resources: 16 webp, 12 xml | `find`/`wc` | VERIFIED |
| Lines per package | root 4,014; core 563; data 1,900 (plus automation/history/memory); net 2,497; service 2,252; tools 6,203; ui 7,475; util 2,791 | `wc` per directory | VERIFIED |
| Largest files | AppViewModel 3,656; ToolExecutor 2,939; UniversalAutomator 2,693; SettingsScreen 1,772; AgentsScreen 947; Translations 854; ChatScreen 742; Centers 639; Tools 571; VoiceEngine 554 | `wc -l` | VERIFIED |
| Git state | Branch `freebuff/c1aba8c198eee1dbd2403d79`; commits `4f8dca0` and `d0970f1` (both 2026-12-16, import); **0 tracked files**; 33 untracked entries (dirty) | git | VERIFIED |

Manifest and permissions (all from `AndroidManifest.xml`, VERIFIED):
- Permissions (18 declared): INTERNET, ACCESS_NETWORK_STATE, RECORD_AUDIO, MODIFY_AUDIO_SETTINGS, POST_NOTIFICATIONS, SYSTEM_ALERT_WINDOW, FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE, FOREGROUND_SERVICE_MICROPHONE, CALL_PHONE, CAMERA, READ_CONTACTS, SEND_SMS, READ_PHONE_STATE, READ_CALL_LOG, REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, WRITE_SETTINGS, QUERY_ALL_PACKAGES.
- `queries`: RecognitionService, TTS_SERVICE. No BOOT_COMPLETED permission or receiver (**VERIFIED absent**).
- `allowBackup="false"`; `networkSecurityConfig` = cleartext false except localhost / 127.0.0.1 / 10.0.2.2; no `dataExtractionRules` (lint warning); no WebView found in source.
- Exported components:
  - `MainActivity` (exported=true; MAIN/LAUNCHER; ACTION_SEND for `video/*` and `image/*` with no permission).
  - `AssistantAccessibilityService` (exported=true, `BIND_ACCESSIBILITY_SERVICE`; foregroundServiceType `specialUse`; subtype `phone_control_accessibility`).
  - `MessageListenerService` (exported=true, `BIND_NOTIFICATION_LISTENER_SERVICE`).
  - `IncomingCallReceiver` (exported=true, **no permission attribute**; PHONE_STATE filter).
- Non-exported: OverlayService, WakeService, LiveCallService, EdgeGlowService, TaskForegroundService, TakePhotoActivity, FileProvider, ReminderReceiver, AgentAlarmReceiver, ProactiveReceiver, DailyReportReceiver, ClientFollowupReceiver.
- Foreground service types: `specialUse` (Accessibility, Overlay, Wake, EdgeGlow, TaskForeground), `microphone` (LiveCall).
- Hardcoded secrets: no user API keys/tokens in repo. Only the public Edge read-aloud client token `6A5AA1D4EAFF4E9FB37E23D68491D6F4` in `util/EdgeTtsCodec.kt:19` and legacy key header in the same file. API keys are user-entered and stored in EncryptedSharedPreferences. `.gitignore` excludes `keystore.properties`, `*.jks`, `*.keystore`; none present.

---

## C. Build and test results

Exact commands and exits are in section A.

- Unit tests: `./gradlew test` → exit 0. 23 test files, 151 distinct `@Test`; Gradle runs debug and release variants = 46 test suites, 302 test executions; **0 failures, 0 errors, 0 skipped** (parsed from `app/build/test-results/**/*.xml`).
- `assembleDebug`: exit 0. APK badging confirmed `versionCode='27' versionName='1.19.4'`.
- `lint`: exit 1. Exact errors:
  - `AndroidManifest.xml:14: Error: Permission exists without corresponding hardware <uses-feature android:name="android.hardware.telephony" required="false"> tag [PermissionImpliesUnsupportedChromeOsHardware]` (CALL_PHONE)
  - `AndroidManifest.xml:15: Error: Permission exists without corresponding hardware <uses-feature android:name="android.hardware.camera" required="false"> tag [PermissionImpliesUnsupportedChromeOsHardware]` (CAMERA)
  - `AndroidManifest.xml:17: Error: Permission exists without corresponding hardware <uses-feature android:name="android.hardware.telephony" required="false"> tag [PermissionImpliesUnsupportedChromeOsHardware]` (READ_PHONE_STATE / SEND_SMS area)
  - 42 warnings: 11 GradleDependency (newer library versions exist), 8 ApplySharedPref (`commit()`), 5 ObsoleteSdkInt, 3 SetTextI18n, 3 IconDensities, 3 BatteryLife (Play policy warning for REQUEST_IGNORE_BATTERY_OPTIMIZATIONS), 2 StaticFieldLeak (ConfirmBubble), 2 MonochromeLauncherIcon, 2 ClickableViewAccessibility, 1 each DefaultLocale, SdCardPath, DataExtractionRules.
- `assembleRelease` (with the three `lintVital*` tasks excluded): exit 0. APK generated (2,130,679 bytes). The release build type is the repo's publish artifact (same size as published 1.19.4); the publish flow does not record the exact Gradle command, so whether `lintVital` was excluded historically is **UNVERIFIED**.
- Note: plain `assembleRelease` without `-x lintVital*` would run `lintVitalRelease`, which normally fails on lint errors. **LIKELY.**

Build levels:
| Level | Status | Evidence |
|---|---|---|
| 1. Source compiles | **VERIFIED** | `test` and `assembleDebug`/`assembleRelease` compile Kotlin/debug/release |
| 2. Unit tests pass | **VERIFIED** | exit 0, 302 executions, 0 failures |
| 3. APK generated | **VERIFIED** | debug 11,709,980 B; release 2,130,679 B; badging ok |
| 4. Artifact installs | **BLOCKED** | No phone/emulator/ADB device in this VM |
| 5. App launches | **BLOCKED** | Same |
| 6. Critical workflows on Vivo Y03t | **BLOCKED** | Same |

---

## D. Confirmed bugs (code-evidenced)

### Confirmed
1. **[High] Exported `IncomingCallReceiver` can be triggered by another app → automatic SMS to an arbitrary number.**
   - File/line: `AndroidManifest.xml:174-179` (exported=true, no `android:permission`); `service/IncomingCallReceiver.kt:39-88` (reads `EXTRA_STATE`/`EXTRA_INCOMING_NUMBER`, on RINGING→IDLE calls `sendTextMessage` at line 82).
   - Evidence: no sender check and no signature/permission guard on the receiver. Default `missedCallSms` is false (`Prefs.kt:192`), `announceCaller` is true.
   - Failure scenario: any installed app sends an explicit broadcast to `com.yasin.assistant/.service.IncomingCallReceiver` with `EXTRA_STATE=RINGING` then `IDLE` and a victim number; if Yasin turned on "missed-call SMS" and granted SEND_SMS, AETHER sends the SMS.
   - Impact: unwanted charged SMS sent in Yasin's name; caller-name announcement can be triggered with a spoofed number.
   - Minimal fix: set `android:exported="false"` (system broadcasts still reach non-exported receivers) and/or verify the broadcast is a protected system broadcast; keep the SMS path behind the existing user switch.
   - Label: code path VERIFIED; exploit behaviour on the Vivo UNVERIFIED.

2. **[High] Backup/restore loses data and can wipe chat history.**
   - File/line: `data/Backup.kt:22` (`dataFiles` = chat.json, agents.json, agent_memory.json, agent_suggestions.json, clients.json, daily_log.json, call_notes.json); `data/history/HistoryDb.kt:54-100` (chats, messages, agent_tasks, lessons in Room); `AppViewModel.kt:3049-3051` (restore calls `historyRepo.clearAllChats()` then `loadChat()`); `AppViewModel.kt:3501-3513` (`chat.json` holds only the active chat).
   - Evidence: the Room DB `aether_history.db` (chats, messages, agent_tasks, lessons) is not exported by Backup. On restore, all Room chats/messages are cleared and only the single chat saved in `chat.json` is re-imported. Lessons and agent task history are neither backed up nor restored.
   - Failure scenario: Yasin restores an older backup on the same phone → all newer chats and every chat except the active one are deleted; on a new phone, all lessons and agent task history are gone.
   - Impact: confirmed data loss path behind a user-facing "Restore" action that reports "Restored N settings and M data files".
   - Minimal fix: export Room tables (chats, messages, lessons, agent_tasks) into the backup JSON and restore them in one transaction; do not clear Room before a successful parse of the backup.

3. **[Medium] Blocking Room DB calls on the main thread at startup and on UI taps.**
   - File/line: `AppViewModel.kt:392` (`loadChat()` inside `init`), `3525-3562` (`runBlocking(Dispatchers.IO)` ×4), `3573-3607` (`newChat`, `switchChat`, `deleteChat`), `3624-3643` (`addLesson`, `deleteLesson`, `clearLessons`); UI call sites `ui/ChatScreen.kt:233,270,273`, `ui/AgentsScreen.kt:220,226`; `AppViewModel.kt:3050` inside `withContext(Dispatchers.Main)`.
   - Evidence: these functions are called from Compose click handlers (main thread) and `init`, and block the caller with `runBlocking`.
   - Failure scenario: cold start or chat switch with a large history on the 4 GB Vivo freezes the UI; Android may show ANR if the DB open/query is slow.
   - Impact: jank/freeze, possible ANR; main-thread disk I/O.
   - Minimal fix: make `loadChat`, `newChat`, `switchChat`, `deleteChat`, lesson functions `suspend` on `Dispatchers.IO` (or launch in `viewModelScope`) and update UI state on Main.

4. **[Medium] Storage encryption claim in the privacy policy is false; personal content is stored in plaintext and logged.**
   - File/line: `PRIVACY.md:19-30` (English) and `PRIVACY.md:112-123` (Bangla): all listed data is "encrypted with a key kept by Android Keystore". Actual: only `Prefs` uses `EncryptedSharedPreferences` (`data/Prefs.kt:16-23`). Chats are in Room `aether_history.db` (plain, `HistoryDb.kt:113-120`), agents/clients/chat.json in `filesDir` plain files (`data/Agent.kt:77-82`), `ActionLog` plaintext JSON with tool params and up to 600 chars of result/screen text (`data/ActionLog.kt:37-59`), `DailyLog` plaintext incl. AI replies (`AppViewModel.kt:1139`) and auto-replied message bodies (`net/AutoReplyHandler.kt:106`).
   - Failure scenario: a backup/rooted-device extraction reads chat history, action log (screen text) and logs without the Keystore key.
   - Impact: privacy-policy mismatch and real confidentiality gap.
   - Minimal fix: either encrypt these stores or correct `PRIVACY.md` and the Settings privacy text to say which data is encrypted and which is app-private plaintext.

5. **[Medium] "Opened / Calling / Alarm set" are reported and treated as verified from `startActivity` dispatch only.**
   - File/line: `tools/ToolExecutor.kt:406-411` (`openApp` returns "Opened …" after `delay(900)` with no foreground check), `487` (`open_settings`), `494` (`open_url`), `508` (`set_alarm`); `core/Claims.kt:78-90` (`verifiedTags` adds `open_app` when the string starts with "Opened"; `call` when "Calling"/"Call started"); `ToolExecutor.kt:555-557` (`makeCall` returns "Calling …" right after `start`).
   - Failure scenario: Android opens another screen, ignores the alarm intent, or resolves a different activity; the tool still returns success and the claim guard accepts it as verified. This contradicts the rule that a dispatch is not proof the device state changed.
   - Impact: user is told an action succeeded when the postcondition was never checked.
   - Minimal fix: verify the foreground package/activity after `startActivity` (via `AssistantAccessibilityService.currentPackage()`) before using the "Opened"/"Calling" text; for `set_alarm` read back the clock/alarm state or phrase the result as "clock app opened with 07:00".
   - Label: code VERIFIED; wrong-success frequency on the Vivo UNVERIFIED.

6. **[Medium] Room is configured to destroy all history on any schema change.**
   - File/line: `data/history/HistoryDb.kt:105` (`version = 1`), `119` (`.fallbackToDestructiveMigration()`).
   - Failure scenario: a later release adds a column/table and bumps the version without a Migration → Room deletes `aether_history.db` on first launch; all chats, messages, lessons, agent tasks are lost silently.
   - Impact: future data loss; it also blocks any safe schema evolution.
   - Minimal fix: remove `fallbackToDestructiveMigration()` (or scope it to a specific old version) and add real `Migration` objects before the next schema change; add a migration test.

7. **[Low] Two foreground services share notification id 5.**
   - File/line: `service/TaskForegroundService.kt:31`, `service/LiveCallService.kt:24`.
   - Failure scenario: a task starts while a live call service is running (or the reverse) → one notification replaces the other; the live-call notification may vanish while the mic is held.
   - Minimal fix: use distinct notification ids.

8. **[Low] Hardcoded Edge read-aloud token and unofficial endpoint.**
   - File/line: `util/EdgeTtsCodec.kt:19` (`TRUSTED_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"`), line 58 (token in `Ocp-Apim-Subscription-Key` query), `net/EdgeTts.kt:9-10` (endpoint/Origin/UA).
   - Evidence: this is a public Edge client token, not Yasin's credential, but it is a hardcoded token literal against an undocumented Microsoft service.
   - Failure scenario: Microsoft rotates the token or changes `Sec-MS-GEC`; Edge TTS fails and every request falls to phone TTS. Secret scanners flag the literal.
   - Minimal fix: keep the token in one clearly marked constant with a comment and a remote-config/update note, treat Edge TTS as best-effort, and assert the fallback path is tested. No user secret is exposed.

9. **[Low] `GlobalScope` with no cancellation in the notification auto-reply path.**
   - File/line: `net/AutoReplyHandler.kt:9,44`.
   - Failure scenario: work outlives the service/ViewModel and cannot be cancelled; repeated events can start overlapping sends.
   - Minimal fix: use the service's own scope (or a SupervisorJob owned by MessageListenerService).

10. **[Low] Silent error swallowing in persistence paths.**
    - File/line: counts: 689 `catch (` clauses; 474 `catch (e: Exception)`, of which 191 have an empty body; 172 `catch (e: Throwable)`. Examples with user-visible effect: `AppViewModel.kt:3505-3517` (`saveChat` catch ignores and still marks sequence done), `3603-3613` (`deleteChat` catch empty), `3618-3630` (`addLesson` catch returns generic error), `HistoryDb` callers; `data/Agent.kt` `save()` catch empty.
    - Failure scenario: a full disk or DB error makes a save/delete fail silently; the UI shows the action as done and chat/lesson data is lost with no error line.
    - Minimal fix: log failures to `ErrorLog` and surface one short Bangla error line for user-initiated save/delete.

11. **[Low] Dead/duplicate legacy code and stale comments that contradict real behaviour.**
    - File/line: `tools/UniversalAutomator.kt:1204` (`sendMessageLegacy`, unused), `tools/ToolExecutor.kt:584` (`legacySendMessageDisabled`, unused), `AppViewModel.kt:2021` (`phoneTts` empty stub); comments "Phone TTS is never used" at `data/Prefs.kt:89`, `net/VoiceEngine.kt:10`, `AppViewModel.kt:1875`, `service/IncomingCallReceiver.kt:122` while `localTtsBackup` is implemented and on by default.
    - Impact: review confusion, risk of editing the wrong path, larger APK/code surface.
    - Minimal fix: delete unused functions and fix comments in a later cleanup PR.

12. **[Low] Lint gate fails on the manifest.**
    - File/line: `AndroidManifest.xml:14,15,17`; report `app/build/intermediates/.../lint-results-debug.txt`.
    - Impact: `./gradlew lint` exits 1; any release path that runs `lintVital` fails; Play/ChromeOS compatibility gate.
    - Minimal fix: add `<uses-feature android:name="android.hardware.telephony" android:required="false"/>` and the camera feature line, then rerun lint.

### Suspected / unverified (not confirmed bugs)
- YouTube chain on the real Vivo: search-icon picker, mini-player handling, result tap, Pause/elapsed-time proof — pure Kotlin helpers unit-tested (`YouTubeCheckTest`, `YouTubeSearchTest1193`), full flow only by code. **UNVERIFIED on device.**
- WhatsApp/imo send proof (send arrow pick, box cleared, new bubble/tick) — pure helpers unit-tested (`SendControlTest1192`, `SendProofTest1194`); real node trees and chance of false negative/positive **UNVERIFIED**.
- Edge TTS over `SSLSocket` on Android runtime (TLS, frame parsing, 8 s/15 s timeouts) — codec unit-tested (`EdgeTtsCodecTest1194`); live call only from the build machine earlier, not from the phone. **UNVERIFIED on device.**
- STT path (`transcribeAudio` → Gemini/Whisper), live-call loop, audio focus/route, phone TTS backup callback — **UNVERIFIED on device**.
- ElevenLabs real 402 body/Yasin's key permission state — cannot be fetched here (key is on the phone). **BLOCKED.**
- Battery/background survival (START_STICKY task service, wake service, Vivo Funtouch OEM policy) — **UNVERIFIED on device.**
- Accessibility reconnect after kill/reboot — code exists (`AssistantAccessibilityService.instance`, refresh on service restart), **UNVERIFIED on device.**
- Reminder/alarm timing after reboot: **VERIFIED** that there is no BOOT_COMPLETED receiver; a reminder AlarmManager entry set before a reboot will not fire until the app is opened again (missed reminders are shown on next app start via `ReminderLog` in `AppViewModel.kt:536-573`). This is a confirmed limitation, not a crash.

---

## E. Architectural and technical risks (ranked)

1. **God classes mixing UI, tools and persistence** — VERIFIED. `AppViewModel.kt` 3,656 lines holds chat state, tool loop, voice/TTS, agents, backup, Room access and UI state; `ToolExecutor.kt` 2,939; `UniversalAutomator.kt` 2,693; `SettingsScreen.kt` 1,772 (UI + direct network calls, e.g. `SettingsScreen.kt:1090-1110`). High change-risk and test difficulty.
2. **No version control of the real source** — VERIFIED. 0 tracked files, 2 import commits, everything untracked. There is no diff, no rollback point and no review history for any release.
3. **Duplicate parallel implementations** — VERIFIED. Two YouTube play paths (`UniversalAutomator.youtubeFlow` and `ToolExecutor.videoControl/youtubeSearchAndPlay` at `ToolExecutor.kt:2624`); three send-message implementations (two dead); two synthesizer entry points; stale comments contradicting the live phone-TTS fallback. High drift risk.
4. **String-protocol tool results parsed by regex** — VERIFIED/LIKELY. `ExcuseGuard.parseFailure` and `Claims.verifiedTags` depend on exact English prefixes ("Error:", "FAILED at", "Opened", "(verified"). Any wording change in a tool silently weakens the fake-excuse/claim guards.
5. **Lint is failing and excluded from release** — VERIFIED. 3 errors, 42 warnings, no lint baseline/config; release builds explicitly skip `lintVital*` in the publish command used last night.
6. **Failure handling by broad catch** — VERIFIED counts (689 catch clauses; 191 empty `catch (e: Exception) {}`). Silent data-path failures possible (see D10).
7. **Main-thread blocking DB work** — VERIFIED code (D3).
8. **Timing by fixed `delay()` / `Thread.sleep`** — VERIFIED: 248 `delay(` calls; fixed waits after taps (`delay(600)`, `delay(800)`, `delay(900)`, `delay(1000)`, `delay(3000)`) mixed with polling (`pollUntil`, `pollValue`). On slow/loaded Vivo this causes flaky automation. Loops are bounded (scrolls ≤ 16, play/send attempts ≤ 2–3, step limit 12).
9. **Third-party unofficial Edge TTS dependency** — VERIFIED code; availability outside AETHER's control. Falls back to phone TTS by design.
10. **`!!` non-null assertions** — VERIFIED 39 uses, mostly `svc!!`/`acc!!` after an explicit null check (`accMissing`/`accOrError`) and `outcome.bytes!!` after `outcome.ok`; safe today but a refactor hazard.
11. **Release signing with the Android debug key** — VERIFIED. Sideload updates only work while `~/.android/debug.keystore` survives; if that file is lost or another machine builds, the next APK cannot install over 1.19.4 ("App not installed"). Not acceptable as a Play upload key.
12. **Heavy permission surface** — VERIFIED: `QUERY_ALL_PACKAGES`, `WRITE_SETTINGS`, `SEND_SMS`, `CALL_PHONE`, `READ_CALL_LOG`, `READ_PHONE_STATE`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`. Justified by features but Play-policy sensitive (3 BatteryLife warnings).
13. **Testing is JVM-only** — VERIFIED. 151 tests cover pure-Kotlin logic; no instrumentation/UI tests, no device tests; Android-specific behaviour (Room, Keystore encryption, AudioRecord/AudioTrack, Accessibility, notifications, foreground services) has no automated coverage.
14. **No CI or repeatable build script** — VERIFIED. No CI config, no build script in repo; publish flow commands are not recorded in the repo.

---

## F. Missing evidence and how to get it

| Missing | Why | How to get it |
|---|---|---|
| Install, launch, upgrade over 1.19.3 on Vivo Y03t | No phone/ADB here | `adb install -r aether-1.19.4-release.apk`; check no signature error; launch; `adb logcat -b crash` |
| Real YouTube song flow (search icon, result, playback proof) | Device only | On phone: say "ইউটিউবে <গান> চালাও"; also capture `adb shell uiautomator dump` or Settings > Error log |
| WhatsApp / imo send proof (arrow found, box empty, bubble/tick) | Device only | Send to a test chat; check Action log / Error log; dump screen XML if it fails |
| Edge TTS playback on Android | Device only | Settings > voice self-test; capture Voice log lines (`play=yes/play=no | …`) |
| ElevenLabs 402 / key permissions | Yusin's key not here; cannot call API | On phone Settings > Voice Design; read the shown English error line and Voice log |
| Accessibility reconnect / wake / battery after kill | Device only | Test WakeService + task kill; `adb shell dumpsys activity services | grep yasin` |
| Real screen texts of target apps | Device only | `adb shell uiautomator dump /sdcard/ui.xml && adb pull /sdcard/ui.xml` during each step |
| Lint clean baseline | Not run in publish flow | `./gradlew lint` locally after manifest fixes |
| Published build provenance | Publish command not recorded in repo | Record exact Gradle command + sha256 per release in a `RELEASES.md` |

---

## G. Conflict list (uploaded docs / repo docs vs actual project)

| # | Claim | Actual (VERIFIED) | Label |
|---|---|---|---|
| 1 | Foundation baseline: versionName 1.15, versionCode 17 | versionName 1.19.4, versionCode 27 in source, published APK and fresh build | VERIFIED conflict (baseline is historical) |
| 2 | Foundation baseline: targetSdk 34 | targetSdk 35 | VERIFIED conflict |
| 3 | Foundation baseline: minSdk 26, package `com.yasin.assistant`, Kotlin + Compose | minSdk 26, package `com.yasin.assistant`, Kotlin 2.0.21 + Compose — matches | VERIFIED match |
| 4 | Uploaded Foundation (including `00_START_HERE.md`, `07_PROJECT_STATE_REGISTER.md`) and Skills pack are persistent project standards | None of these 18 docs exist in the workspace/repo | VERIFIED absent |
| 5 | `TEST_CHECKLIST.md` title "AETHER 1.8", references `aether-1.8-release.apk` and "three tabs (Chat, Agents, Settings)" | Current app has four tabs Home/Chat/Agents/Settings (`MainActivity.kt`) and version 1.19.4 | VERIFIED outdated |
| 6 | `STORE_LISTING.md`: "version 1.8 (versionCode 9)", "features in versions 1.0 to 1.8" | Current 1.19.4 (27) with Room, agents, automations, voice chain, Edge TTS | VERIFIED outdated |
| 7 | `PRIVACY.md`: chat history, agents, memory, clients, call notes, daily log are "encrypted with a key kept by Android Keystore" | Only `Prefs` is encrypted; Room DB and all JSON files are plaintext in app private storage | VERIFIED conflict |
| 8 | `PRIVACY.md` permission list | Omits `WRITE_SETTINGS` (used for brightness, `UniversalAutomator.kt:2483-2488`) and `QUERY_ALL_PACKAGES` (used for app lists); `READ_PHONE_STATE`/`READ_CALL_LOG` are summarized as "Phone state, Call log, SMS" | VERIFIED omission |
| 9 | Source comments: "Phone TTS is never used" (`Prefs.kt:89`, `VoiceEngine.kt:10`, `AppViewModel.kt:1875`, `IncomingCallReceiver.kt:122`) | Phone TTS is implemented as last-resort fallback (`localTtsBackup`, on by default; `AppViewModel.trySpeakLocal`/`speakNext`) | VERIFIED conflict |
| 10 | `install-guide.md` section ২২ describes 1.19.4 | Current version in Gradle is 1.19.4; consistent | VERIFIED match |
| 11 | No README / release provenance document | Repo has no README and no record of build/publish commands | VERIFIED absent |

---

## H. Prioritized recovery plan (no implementation here)

### P0 — safety, data loss, honesty
1. **Protect `IncomingCallReceiver`.**
   - Smallest safe change: `android:exported="false"` in the manifest; keep the missed-call SMS behind the existing switch.
   - Files: `app/src/main/AndroidManifest.xml`.
   - Verify: `./gradlew assembleDebug`, inspect merged manifest; device test: normal incoming call still triggers announcement, synthetic broadcast from another app is ignored (`adb shell am broadcast -n com.yasin.assistant/.service.IncomingCallReceiver ...` should be refused).
   - Evidence needed: merged manifest + device logcat.
2. **Fix backup/restore data loss.**
   - Smallest safe change: add Room tables (chats, messages, lessons, agent_tasks) to `Backup.export`/`restore`; stop calling `clearAllChats()` before a successful backup parse; restore in one Room transaction.
   - Files: `data/Backup.kt`, `data/history/HistoryDb.kt`, `AppViewModel.kt` restore path.
   - Verify: JVM unit test on export/restore JSON mapping; device test export → change data → restore → all chats/lessons present.
   - Evidence needed: unit test output + device test.
3. **Remove destructive Room fallback and set migration policy.**
   - Smallest safe change: delete `.fallbackToDestructiveMigration()`; keep version 1 now; add migration test harness for the next bump.
   - Files: `data/history/HistoryDb.kt`.
   - Verify: build + a Room migration test (instrumentation or Robolectric — none present today).
   - Evidence needed: test output.
4. **Move Room calls off the main thread.**
   - Smallest safe change: convert `loadChat`, `newChat`, `switchChat`, `deleteChat`, lesson functions to suspend on `Dispatchers.IO`; launch from `viewModelScope`; update state on Main.
   - Files: `AppViewModel.kt`, `ui/ChatScreen.kt`, `ui/AgentsScreen.kt`.
   - Verify: `./gradlew test`, StrictMode check on device, cold-start timing; no ANR.
   - Evidence needed: test result + device logcat/StrictMode.
5. **Honest postconditions for open/call/alarm.**
   - Smallest safe change: after `startActivity`, check `currentPackage()` when accessibility is on; if it cannot be checked, return "asked Android to open X, not verified" instead of "Opened"; stop `Claims.verifiedTags` treating bare "Opened"/"Calling" as verified.
   - Files: `tools/ToolExecutor.kt` (openApp/openSettings/openUrl/setAlarm/makeCall), `core/Claims.kt`, `AppViewModel.kt` callReply if needed.
   - Verify: unit tests for `Claims.verifiedTags`; device test with a fake/uninstalled app.
   - Evidence needed: test output + device test.
6. **Make storage privacy statement true.**
   - Smallest safe change: correct `PRIVACY.md` and the Settings privacy card to say exactly which data is Keystore-encrypted (Prefs) and which is app-private plaintext; optionally encrypt `action_log.json`/`daily_log.json` later.
   - Files: `PRIVACY.md`, `SettingsScreen.kt` privacy card text, `site/public/PRIVACY.md`.
   - Verify: text review; no code behaviour change.
7. **Make `./gradlew lint` pass.**
   - Smallest safe change: add `<uses-feature android:name="android.hardware.telephony" android:required="false"/>` and `<uses-feature android:name="android.hardware.camera" android:required="false"/>`.
   - Files: `AndroidManifest.xml`.
   - Verify: `./gradlew lint` exit 0 with only warnings.
8. **Protect the release signing key.**
   - Smallest safe change: document/backup `~/.android/debug.keystore`, or create a dedicated upload key via `keystore.properties` (ignored by git) for all future builds.
   - Files: none in git; process + `.gitignore` already covers keystore files.
   - Verify: `apksigner verify --print-certs` shows the same cert across two releases; test `adb install -r` over 1.19.4.
   - Evidence needed: cert digest recorded per release.

### P1 — core user problems (voice, YouTube, WhatsApp/imo)
1. **Device-verify YouTube chain** (`UniversalAutomator.youtubeFlowOnce`), collect screen dumps for failures, fix only observed failures; keep tests in `YouTubeCheckTest`/`YouTubeSearchTest1193`.
2. **Device-verify WhatsApp/imo send** (`sendMessage`, `SendControl`, `findContactAndSend`), confirm send-arrow pick, box-clear proof and bubble/tick proof; add pure tests for any new node shape found.
3. **Device-verify voice chain**: ElevenLabs → Gemini → Edge TTS → phone TTS; capture the real ElevenLabs 402 body and Voice log lines; confirm self-test reports the real engine; confirm audio focus/route on speaker and Bluetooth.
4. **Verify TikTok foreground check** with shade/quick settings open; confirm it refuses to read.
5. **Error-report honesty check**: force each failure class (accessibility off, no results, send not verified, Edge network down) and confirm `ExcuseGuard` prints tool, step, real English error and one Bangla line.

### P2 — quality, performance, tests
1. Split `AppViewModel`/`ToolExecutor`/`UniversalAutomator`/`SettingsScreen` along existing pure helpers; delete dead legacy send and comment contradictions.
2. Add JVM tests for Backup export/restore mapping, `Claims.verifiedTags`, tool-result wording contracts, settings/privacy text constants.
3. Fix lint warnings with value: `ApplySharedPref` commits on main, `StaticFieldLeak` in `ConfirmBubble`, `DataExtractionRules`, `DefaultLocale`, `SdCardPath`.
4. Replace fixed `delay()` waits with bounded polling where a condition is observable.
5. Add a `RELEASES.md` with exact build command, sha256 and signing cert digest per release; commit the source tree to git.
6. Review dependency versions (11 GradleDependency warnings) in a separate, tested change.

---

## I. Proposed updated `07_PROJECT_STATE_REGISTER.md` table (evidence-backed only)

| Field | Current value | Evidence | Label |
|---|---|---|---|
| Project | AETHER, personal Android assistant, `com.yasin.assistant` | Gradle, manifest | VERIFIED |
| versionName / versionCode (source & published APK) | 1.19.4 / 27 | `app/build.gradle`; aapt on APK | VERIFIED |
| compileSdk / minSdk / targetSdk | 35 / 26 / 35 | Gradle; aapt | VERIFIED |
| Toolchain | AGP 8.7.3, Kotlin 2.0.21, Compose plugin 2.0.21, KSP 2.0.21-1.0.28, Gradle 8.9, JDK 17 | Gradle files | VERIFIED |
| Build type / signing | debug = no minify; release = minify + shrink, signed with Android Debug cert `b62c9c50…` (no upload key) | Gradle, apksigner | VERIFIED |
| Source size | 95 main `.kt` / 28,733 lines; 23 test `.kt` / 151 tests | file count | VERIFIED |
| Git | branch `freebuff/c1aba8c198eee1dbd2403d79`; 0 tracked files; all work untracked | git | VERIFIED |
| Unit tests | `./gradlew test` exit 0, 302 executions (151×2), 0 failures | test XML | VERIFIED |
| Lint | `./gradlew lint` exit 1, 3 errors, 42 warnings | lint report | VERIFIED |
| Debug APK | builds, 11,709,980 B, versionCode 27 | assembleDebug, aapt | VERIFIED |
| Release APK 1.19.4 | published, 2,130,679 B, sha256 `f3f70868…f75b1`, same as dist/site copy | sha256sum | VERIFIED |
| Install / launch / Vivo workflows | not tested in this audit | no device | BLOCKED |
| Voice (ElevenLabs/Gemini/Edge/phone TTS) on device | code + JVM tests only | no device | UNVERIFIED |
| YouTube chain on device | code + JVM tests only | no device | UNVERIFIED |
| WhatsApp/imo send on device | code + JVM tests only | no device | UNVERIFIED |
| TikTok foreground check on device | code + JVM tests only | no device | UNVERIFIED |
| Backup/restore completeness | confirmed gap (Room tables not backed up; restore clears chats) | `Backup.kt`, `AppViewModel.kt` | VERIFIED defect |
| Storage encryption | only Prefs encrypted; PRIVACY.md overstates | `Prefs.kt`, `HistoryDb.kt`, `PRIVACY.md` | VERIFIED mismatch |
| IncomingCallReceiver exposure | exported with no permission; SMS path reachable from other apps | manifest + receiver | VERIFIED defect |
| Device baseline | Vivo Y03t, Android 14, 4 GB RAM, 720×1497 (from brief; not re-measured) | brief only | UNVERIFIED |

---

## J. Missing engineering practices (9 skills vs project)

| Skill | Currently used? | Evidence | Gap |
|---|---|---|---|
| Kotlin | Partly | Kotlin 2.0.21, coroutines, sealed/internal helpers present | Broad `catch (Exception)` (191 empty), 39 `!!`, `runBlocking` on main-bound paths, dead duplicate functions |
| Architecture | Weak | God classes (AppViewModel 3,656; ToolExecutor 2,939; UniversalAutomator 2,693); UI calls network in SettingsScreen | No separation of UI / domain / device / data; duplicate YouTube and send paths |
| Design | Partly | Clear Bangla/English UI texts; several pure helpers | No design doc in repo; SettingsScreen mixes UI, state, network and logs |
| Strict review | Not evidenced | No review records, no git history (0 tracked files), stale comments | Reviews cannot see diffs; contradictions persist |
| Performance | Weak evidence | Bounded loops, poll helpers, bitmap budget exist | Main-thread DB, fixed sleeps, no measurement on device, no baseline profiles check beyond default |
| Debugging | Partly | ErrorLog, ActionLog, VoiceLog, Device monitor | Logs are plaintext, silently swallow failures, no structured log levels/tags |
| QA / testing | Weak | 151 JVM tests for pure helpers; no instrumentation/UI/device tests | Android behaviour, Room, backup round-trip, audio, accessibility untested |
| Security | Weak | EncryptedSharedPreferences for keys, ActionGuard allowlist, network security config, `allowBackup=false`, immutable PendingIntents | Exported unprotected receiver, privacy mismatch, plaintext sensitive logs, debug signing key, Edge hardcoded token |
| Build / release | Weak | Real Gradle tasks run; APK published | Lint fails and is skipped in release; non-reproducible builds; no recorded build command/provenance; debug key; no CI |

Prioritized improvement plan for these skills:
1. **Build/release first**: pass lint, record the exact release command + sha256 + cert digest, create/backup an upload key. Without this every future change is hard to trust.
2. **Security/strict review second**: fix the exported receiver, align PRIVACY.md, commit the source baseline to git so reviews have diffs.
3. **Architecture/QA third**: extract pure modules already hinted at (Backup mapping, Claims tags, tool result protocol) and add JVM tests; split the God classes after tests exist.
4. **Kotlin/debugging fourth**: remove empty catches on data paths (report through ErrorLog), remove main-thread `runBlocking`, delete dead legacy code.
5. **Performance fifth**: replace fixed sleeps with observable polling, measure cold start and chat-load time on the Vivo.

---

## K. CAPABILITY MATRIX

### K.0 Labels and sources

- Status vocabulary: IMPLEMENTED / PARTIAL / ABSENT / BLOCKED / UNSUPPORTED / UNVERIFIED. The six capability labels are separate columns and never collapse into one claim.
- For the new matrix the strict rule from the standard is applied: **VERIFIED** requires source inspection plus a passing test or device result. Where a label rests on source reading only it is written **source VERIFIED**, not VERIFIED.
- Unit tests here are JVM tests (Robolectric not in use, `build.gradle` has only junit 4.13.2). A JVM test of a pure helper never proves an accessibility flow, a device action, or an external API call.
- No phone, emulator or ADB is attached in this environment. Every **DEVICE VERIFIED** cell is **NO (BLOCKED)**.
- Reproduction steps below are the generic owner flow; the Vivo Y03t (Android 14, 4 GB, 720×1497, from brief) was not available.

### K.1 Summary matrix

| # | Capability | Implemented | Build verified | Test verified | Device verified | External API verified | Completion verified |
|---|---|---|---|---|---|---|---|
| 1 | TTS output | YES | YES | PARTIAL (pure codec/voice/edge helpers only) | NO — BLOCKED | NO — BLOCKED (ElevenLabs/Gemini keys on phone; Edge not run here) | NO |
| 2 | STT input | YES | YES | NO (no test touches `AiRouter.transcribe`/`VoiceRecorder`) | NO — BLOCKED | NO — BLOCKED | NO |
| 3 | Live voice session | PARTIAL (turn-based, 3 phases) | YES | NO | NO — BLOCKED | NO — BLOCKED | NO |
| 4 | Phone control actions | YES | YES | PARTIAL (pure helpers + ActionGuard only) | NO — BLOCKED | n/a | NO |
| 5 | YouTube search + play | YES (2 paths) | YES | PARTIAL (pure title/search/playback-check helpers) | NO — BLOCKED | n/a (no official API used) | NO |
| 6 | YouTube comment | YES (accessibility only) | YES | PARTIAL (FlowPolicy only) | NO — BLOCKED | NO — BLOCKED (Data API not implemented; needs Cloud project + OAuth) | NO |
| 7 | YouTube subscribe | YES (accessibility only) | YES | PARTIAL (FlowPolicy only) | NO — BLOCKED | NO — BLOCKED (same) | NO |
| 8 | WhatsApp send | YES (accessibility; `wa.me` user-mediated fallback) | YES | PARTIAL (SendControl/SendProof helpers) | NO — BLOCKED | NO — BLOCKED (Cloud API not implemented) | NO |
| 9 | imo send | YES (accessibility only) | YES | PARTIAL (SendControl/SendProof helpers) | NO — BLOCKED | n/a (no official API exists) | NO |
| 10 | End-to-end task with verification | YES (guarded chain) | YES | PARTIAL (guards/helpers, no tool integration test) | NO — BLOCKED | NO — BLOCKED | NO |

Evidence for Build and Test labels: `./gradlew test` exit 0 (151 tests, 302 executions, 0 failures) and `assembleDebug`/`assembleRelease` exit 0 in section G; test helper files listed in section G. No test was added, changed or run for this section.

### K.2 Per-capability detail

#### K2.1 TTS output

- **Current status:** PARTIAL end-to-end; implemented multi-engine chain, device playback unverified.
- **Reproduction:** Settings → Voice engine → pick voice/provider → tap self-test, or ask a question in chat/live call. Chain: reply text → `speakNext`/`trySpeakItem` (`ElevenLabs` ↔ `Gemini` via `VoiceEngine.synthChain`) → `trySpeakEdge` (`EdgeTts` WebSocket, public Edge read-aloud endpoint, token in `EdgeTtsCodec.kt:19`) → `trySpeakLocal` (Android `TextToSpeech`) → `VoicePlayer` (audio focus `GAIN_TRANSIENT`, `USAGE_MEDIA`/`CONTENT_TYPE_SPEECH`, preferred device Bluetooth/wired).
- **Evidence today:** source VERIFIED in `AppViewModel.kt:1875-2160`, `net/VoiceEngine.kt`, `net/VoicePlayer.kt`, `net/EdgeTts.kt`, `net/EdgeTtsCodec.kt`, `util/VoiceDesign.kt`. TEST VERIFIED for `TtsCodecTest`, `EdgeTtsCodecTest1194`, `VoiceDesignTest1194`, `VoiceKeysTest` (pure only). No audio output test exists.
- **Confirmed root cause:** unknown for the owner's "voice not audible" report. Historical 1.19.3 notes say the ElevenLabs error body was discarded when playback was skipped; that is LIKELY the earlier cause but not re-verified because the key lives only on the phone.
- **External dependency:** ElevenLabs API (credits/plan/key), Gemini TTS API, Microsoft Edge read-aloud endpoint (unofficial, not documented for third-party use), Android TextToSpeech engine and its voice data.
- **Acceptance test:** on the Vivo, each configured provider plays audible Bangla+English audio through speaker and Bluetooth; Voice log records `play=yes` and the engine name; a failing provider returns a readable HTTP status in the self-test and falls through the chain; no AudioTrack/MediaPlayer error in `adb logcat`.
- **BLOCKED / UNSUPPORTED reason:** no phone; provider keys are on the phone only; no measurement of audio routing here.

#### K2.2 STT input

- **Current status:** IMPLEMENTED; device and provider unverified.
- **Reproduction:** hold the mic in chat, or start a live call and speak. `VoiceRecorder` (`AudioRecord`, 16 kHz mono WAV, auto-stop on silence) → `onChatAudio`/`onLiveAudio` → `AppViewModel.transcribeAudio` (`AppViewModel.kt:1471-1472`) → `AiRouter.transcribe` (`AiRouter.kt:312-364`).
- **Evidence today:** source VERIFIED: Gemini audio with two attempts and a Bangla-script lock, then Groq `whisper-large-v3-turbo`, then OpenAI `whisper-1`; returns `fallbackLatin` or null. No Android `SpeechRecognizer` is used. TEST VERIFIED: none for STT.
- **Confirmed root cause:** unknown; no phone logs.
- **External dependency:** Gemini API key and/or Groq key and/or OpenAI key; `RECORD_AUDIO` grant.
- **Acceptance test:** grant mic, speak one Bangla and one English sentence; transcript appears in the chat box within 10 s; revoke mic → honest error, no silent failure; airplane mode → honest error; wrong-script output is rejected by the Bangla lock.
- **BLOCKED reason:** no phone; keys unavailable here.

#### K2.3 Live voice session

- **Current status:** PARTIAL. Turn-based loop only; not a duplex stream.
- **Reproduction:** Home → Live call → speak → wait for reply → speak again.
- **Evidence today:** source VERIFIED: `LivePhase` has only `IDLE, LISTENING, THINKING, SPEAKING` (`AppViewModel.kt:107`); `startLiveCall` 2363-2392, `stopLiveCall` 2394-2411, `onLiveHeard` 2425, `runLiveSingle` 2474; `LiveCallService` is a microphone foreground service with notification id 5; `LiveCallScreen.kt:76-90` starts `VoiceRecorder` only when phase is `LISTENING` and `VoicePlayer` is not playing; `VoiceRecorder.pauseForSpeech()` runs before TTS. No barge-in state machine, no reconnect, no network-loss state, no explicit ended/error state. Missing states compared with the standard's 10-state session model. TEST VERIFIED: none for the live loop (no test references `LivePhase`, `LiveCallService` or `LiveCallScreen`).
- **Confirmed root cause:** unknown; not device-tested.
- **External dependency:** same TTS and STT providers; `RECORD_AUDIO`, foreground-service microphone type, battery/OEM policy on Funtouch.
- **Acceptance test:** 3 consecutive turns with audible Bangla replies; tapping the screen while AETHER speaks interrupts playback and the next utterance is captured; ending the call releases the mic (system mic indicator off); going to another app keeps the session alive with the FGS notification; no recorder leak in `dumpsys media.audio_flinger`/logcat after exit.
- **BLOCKED reason:** no phone.

#### K2.4 Phone control actions

- **Current status:** IMPLEMENTED; guarded; device unverified.
- **Reproduction:** ask AETHER to open an app/page, set an alarm, call a contact, or run a social/app action.
- **Evidence today:** source VERIFIED: tool call → `ActionGuard.validate` (allowlist/schema/risk, `core/ActionGuard.kt`, 52 tools matching `Tools.definitions()`) → `ToolExecutor.execute` (`ToolExecutor.kt:139-235`) with runtime checks (accessibility instance, permissions, blocked banking keywords) → confirm for `needsConfirm` set (`ToolExecutor.kt:65`: send_whatsapp, send_sms, make_call, create_agent, n8n_automation, memory_save, remember_lesson, screen_find_contact) → executor → `Claims`/`ExcuseGuard`. Tools not in `needsConfirm` that still can have side effects (`phone_control`, `universal_message`, `social_action`, `youtube_do`, `video_control`) rely on the executor-internal `ask()`/`confirmLater`. `ask()` (`ToolExecutor.kt:116-120`) returns true for "send/message/comment/post/dm" when `autoSend=true`. TEST VERIFIED: partial (`ActionGuardTest` 6, `NodeFinderTest`, `ScreenTextTest1193`, `FlowPolicyTest` 9, `SendControlTest1192` 11, `SendProofTest1194` 3, `YouTubeSearchTest1193` 7, `YouTubeCheckTest` 7, `TikTokWindowTest1193`, `IntentRouterTest`, `ContactMatchTest`). DEVICE: no.
- **Confirmed root cause:** unknown for individual reported failures. Structural gaps confirmed by reading: postcondition verification missing for open_app/open_settings/open_url/set_alarm/make_call (section D5); approval bypass when `autoSendTurn` matches a phrase (section M); banking block is a keyword check on the foreground package name (`ToolExecutor.blockedError`) so a bank website in Chrome is not blocked.
- **External dependency:** Accessibility service enabled and running; Android/OEM app UI nodes.
- **Acceptance test:** per action, a verified postcondition recorded in the event log; a negative test where the service is off returns the honest error; banking package is refused; all existing pure tests still pass.
- **BLOCKED reason:** no phone for the touch/UI flows.

#### K2.5 YouTube search + play

- **Current status:** IMPLEMENTED with two paths; device unverified.
- **Reproduction:** "Play <song> on YouTube" in chat.
- **Evidence today:** source VERIFIED: path A `phone_control(action=youtube)` → `UniversalAutomator.youtubeFlowOnce` (`UniversalAutomator.kt:1654`): foreground package check, popup dismiss, close mini player, `YouTubeSearch.rankSearchEntries` (search icon/desc only, never the mic), click, poll for editable field, `typeFast`, `submitTyped`, collect result titles, `YouTubeCheck.bestTitleIndex`, click title/desc or coordinate tap, `watchReady` (Pause/play/like/subscribe/comment), then playback proof via Pause control or elapsed-time movement; one full retry. Path B `video_control(action=youtube_search)` → `ToolExecutor.youtubeSearchAndPlay` (`ToolExecutor.kt:2624`) opens `https://www.youtube.com/results?search_query=` in the YouTube app, taps a result, verifies pause control/skip-ad. TEST VERIFIED: pure helpers only (`YouTubeSearchTest1193`, `YouTubeCheckTest`, `FlowPolicyTest`). DEVICE: no. EXTERNAL API: none used (no Data API in code).
- **Confirmed root cause:** unknown for the Vivo; 1.19.3 fixed a wrong mic-pick cause (per release notes, not re-tested here).
- **External dependency:** YouTube app UI/version, network, ads/surveys; accessibility.
- **Acceptance test:** song plays audibly on the Vivo; log shows result title + proof tag (pause or elapsed time increased ≥2 s); a slow/offline run ends with an honest failure naming the step; retry does not double-play or leave the mini player open.
- **BLOCKED reason:** no phone.

#### K2.6 YouTube comment

- **Current status:** IMPLEMENTED as accessibility automation only; official API route ABSENT (BLOCKED_PENDING_ACCESS).
- **Reproduction:** "Comment <text> on <video>" via `phone_control(action=youtube)` with comment text, or a `universal_action` comment.
- **Evidence today:** source VERIFIED: `youtubeFlowOnce` opens the comment box, types with `typeFast`, taps Send/Post, and checks the text appears in the list, with `ask("Post comment on …?")` when `autoSend=false` (`UniversalAutomator.kt:2220`). Repo-wide search: no `googleapis.com/youtube`, no `commentThreads`, no OAuth/OAuth2 library, no `GoogleAuthUtil`/`AccountManager`, no Google Sign-In dependency in `build.gradle`. TEST VERIFIED: `FlowPolicyTest` only. DEVICE: no.
- **YouTube Data API v3 route (researched, official docs, 2026-12):** `commentThreads.insert` creates a top-level comment; requires OAuth 2.0 scope `https://www.googleapis.com/auth/youtube.force-ssl`; quota cost **50 units**; body must set `snippet.topLevelComment.snippet.textOriginal` (1–10,000 chars) and `snippet.videoId` (post comments are pilot-only for approved projects). Default project allocation: 100 `search.list` calls/day plus 10,000 units/day for all other endpoints; quota extension requires an API Compliance Audit. Policy prerequisites: Google Cloud project with YouTube Data API v3 enabled and an OAuth consent screen/client; YouTube API Services Terms and Developer Policies apply; YouTube actions must be clearly initiated by the user and not automated spam; quota must not be circumvented. Availability: the app's default quota is enough for personal use if the owner creates the Cloud project and completes OAuth once.
- **Current route classification:** the implemented route is **UNSUPPORTED** in the API/intent taxonomy (no official YouTube intent or API is used; it is screen automation under accessibility). Official supported route = **OFFICIAL_API_SUPPORTED (YouTube Data API v3), currently BLOCKED_PENDING_ACCESS** (needs Cloud project, OAuth client, consent, scope, key/token storage).
- **Confirmed root cause:** unknown for on-device comment posting; the earlier failure of "comment/subscribe" in the brief is consistent with UI text/id mismatch but unproven.
- **External dependency (current route):** YouTube app UI + signed-in account; accessibility. (API route): Google OAuth and YouTube Data API quota.
- **Acceptance test:** API route: `commentThreads.insert` returns a comment id and the comment is visible on the video from a second account; 401/403/quota error is reported verbatim; user approval precedes every call. Current route: comment visible after refresh; cancel leaves nothing posted.
- **BLOCKED / UNSUPPORTED reason:** no phone; no Google Cloud project/OAuth in the app; accessibility path cannot be verified here.

#### K2.7 YouTube subscribe

- **Current status:** IMPLEMENTED as accessibility automation only; official API route ABSENT (BLOCKED_PENDING_ACCESS).
- **Reproduction:** "Subscribe to <channel>" through `youtubeFlow` with the subscribe option (or `universal_action` subscribe).
- **Evidence today:** source VERIFIED: `youtubeFlowOnce` finds the subscribe button (`isSubscribeButton`) and verifies the subscribed state (`isSubscribed`), Stage 5 of the flow. No OAuth/API code exists (same search as K2.6). TEST VERIFIED: pure helper only. DEVICE: no.
- **YouTube Data API v3 route (researched, official docs, 2026-12):** `subscriptions.insert` adds a subscription for the authenticated user's channel; requires one of `https://www.googleapis.com/auth/youtube`, `…/youtubepartner`, `…/youtube.force-ssl`; quota cost **50 units**; `snippet.resourceId.channelId` is required; the authenticated user needs a verified email. Same Cloud project, OAuth consent and policy prerequisites as K2.6.
- **Current route classification:** implemented route **UNSUPPORTED** (accessibility); official route = **OFFICIAL_API_SUPPORTED (YouTube Data API v3), currently BLOCKED_PENDING_ACCESS**.
- **Confirmed root cause:** unknown on device.
- **Acceptance test:** API route: `subscriptions.insert` returns a subscription id, channel appears in subscriptions; duplicate subscribe returns the API error honestly; approval precedes the call. Current route: button state changes to subscribed and survives reopening the channel.
- **BLOCKED / UNSUPPORTED reason:** same as K2.6.

#### K2.8 WhatsApp message send

- **Current status:** IMPLEMENTED; two sub-paths; device unverified.
- **Reproduction:** "Send <text> to <name/number> on WhatsApp".
- **Evidence today:** source VERIFIED:
  - Primary: `ToolExecutor.sendWhatsapp` / `UniversalAutomator.findContactAndSend` → `sendMessage("whatsapp", …)` (`UniversalAutomator.kt:974`): open app, inbox, chat list, search, header match, clear box, `typeFast`, box verification (`SendControl.boxHasMessage`), approval via `ask` unless `autoSend` (lines 1099-1103), then `tapSendStrategies`, then proof.
  - Fallback without accessibility and for numeric targets: `https://wa.me/<number>?text=<encoded>` `ACTION_VIEW` (`ToolExecutor.kt:596-603`, `631`) → official click-to-chat compose screen, user must tap send.
  - TEST VERIFIED: `SendControlTest1192` (11), `SendProofTest1194` (3), `ContactMatchTest*`. DEVICE: no.
- **Signal treated as "sent" (exact):** `proof()` (`UniversalAutomator.kt:1117-1131`) returns three booleans: box cleared, a new non-editable node whose text is not in the before-snapshot and contains the first 12 trimmed characters of the message (new bubble), or a higher count of tick nodes (`NodeFinder.isTick` on text/contentDescription). `successText` (`1132-1137`) accepts **only** new bubble **or** new tick; box-empty alone is **not** accepted and returns failure text after the second attempt. Proof is polled 3.5 s; if it fails, a second send tap is tried (duplicate-send risk, section M).
- **Route classification:** primary accessibility route = **UNSUPPORTED** in the API/intent taxonomy (no official WhatsApp personal send API/intent; UI automation under accessibility). Numeric fallback `wa.me` = **DOCUMENTED_INTENT_SUPPORTED**, but **USER_MEDIATED_ONLY** (compose opens prefilled; AETHER does not send). WhatsApp Business Cloud API = **OFFICIAL_API_SUPPORTED** only for a registered business number with business portfolio, Messaging account, access token, and template/24-hour customer-service window; it sends from the business number, not Yasin's personal number, so for this use case it is **BLOCKED_PENDING_ACCESS**.
- **Confirmed root cause:** unknown for the Vivo failures.
- **External dependency:** WhatsApp app UI version, accessibility, network; or Meta business onboarding for the API.
- **Acceptance test:** on the Vivo, approval card shows recipient + full body; after approval exactly one bubble appears and the receiver phone shows it; box-empty with no bubble returns "not confirmed" (no fake success); `wa.me` fallback leaves the draft unsent until the user taps send; repeat run does not duplicate.
- **BLOCKED reason:** no phone; WhatsApp not installed here; Cloud API credentials absent.

#### K2.9 imo message send

- **Current status:** IMPLEMENTED as accessibility automation only; device unverified.
- **Reproduction:** "Send <text> to <name> on imo".
- **Evidence today:** source VERIFIED: same `UniversalAutomator.sendMessage` flow with the `imo` hint; profile-first handling when the row opens a profile with a Message button; header must match; contact-name fallback from phone contacts (`ContactMatch`); `ask` before send unless `autoSend`; `tapSendStrategies`; proof as K2.8. No imo API, OAuth, or documented intent exists in the code; no official public imo developer API was found in research (imo FAQ documents only the app's ✓/✓✓/o/! delivery marks; the old imo.im developer page is reported dead). TEST VERIFIED: same pure helpers as K2.8. DEVICE: no.
- **Signal treated as "sent":** identical `proof()` rule: new bubble containing the first 12 chars of the message, or tick-node count increase; box-empty alone is not accepted. Whether the Vivo imo build exposes ticks as readable nodes in text/contentDescription is UNVERIFIED.
- **Route classification:** implemented route **UNSUPPORTED** in the API/intent taxonomy (accessibility automation; no official imo API or documented send intent). Supported fallback = **USER_MEDIATED_ONLY** (open the chat, type the draft, hand the Send tap to Yasin and report NEEDS_USER_ACTION).
- **Confirmed root cause:** unknown; the imo UI node surface on the Vivo is not measured.
- **External dependency:** imo app UI + signed-in account; accessibility.
- **Acceptance test:** header equals target before typing; approval card precedes send; bubble/tick proof on a two-account device test; if proof fails, the result says NOT CONFIRMED and offers hand-over; no message typed into the wrong chat.
- **BLOCKED / UNSUPPORTED reason:** no phone; no official API exists to request.

#### K2.10 End-to-end task execution with verification

- **Current status:** IMPLEMENTED; guarded; device and full-pipeline unverified.
- **Reproduction:** ask any multi-step task in chat or live call, e.g. "play X on YouTube and comment Y".
- **Evidence today:** source VERIFIED chain: LLM tool call → `ActionGuard.validate` → `ToolExecutor.execute` (permission/accessibility checks, approval) → executor/`UniversalAutomator` → result string → `Claims.verifiedTags`/`Claims.guard` → `ExcuseGuard.guard` → reply. `liveAgentAnswer` uses up to 5 model steps through the same `runTool`. TEST VERIFIED: guards and helpers (`ExcuseGuardTest1194` 9, `MarkdownAndClaimsTest` 9, `ActionGuardTest` 6, `FlowPolicyTest` 9, `SendProofTest1194`, `YouTubeCheckTest`, `ScreenTextTest1193`, `TikTokWindowTest1193`). No test runs a tool or the orchestrator; DEVICE: no.
- **Confirmed root cause:** per-task root causes unknown; structural gaps confirmed by reading: approval bypass via `autoSendTurn` phrase match (M), missing postconditions for simple actions (D5), proof gap after approval before tap (M), no persisted task state beyond a command string in `TaskForegroundService`.
- **External dependency:** model provider keys; accessibility; network; target app UIs.
- **Acceptance test:** a 10-case device suite (play, comment, subscribe, WhatsApp text, imo text, open settings, alarm, call, read chat, cancel path) where each result is one of VERIFIED / NEEDS_USER_ACTION / FAILED with step evidence; forced failure never produces a success claim; approval-policy tests pass.
- **BLOCKED reason:** no phone; no integration harness.

## L. MISSING CAPABILITIES AGAINST THE 12 TARGET MODULES

Evidence labels are source VERIFIED unless a test is named. "Present" means the function exists and is test-covered at helper level; "partial" means code exists but the module boundary or a required property is missing; "absent" means no code owns that concern.

| # | Target module | State | Evidence | Smallest useful increment |
|---|---|---|---|---|
| 1 | AI Brain and Task Orchestrator | **PARTIAL** | `AppViewModel.runAgent`/`liveAgentAnswer`/`runLiveSingle` tool loop; `LlmClient.kt`, `AiRouter.kt`; `TaskForegroundService`; guards `Claims`/`ExcuseGuard`. No explicit task state machine (no CREATED/PLANNING/WAITING_FOR_APPROVAL/EXECUTING/VERIFYING/COMPLETED/FAILED), no persisted task record beyond the command string. | Define `TaskOrchestrator` with a sealed `TaskState` and a persisted task record; wrap the existing loop; no tool-call protocol change. |
| 2 | Voice and Conversation Runtime | **PARTIAL** | TTS chain (`VoiceEngine`, `EdgeTts`, `VoicePlayer`, `trySpeak*` in `AppViewModel.kt:1875-2160`), STT (`VoiceRecorder`, `AiRouter.transcribe`), live loop (`LiveCallService`, `LiveCallScreen`, `LivePhase` with 4 values). No complete session state machine (only IDLE/LISTENING/THINKING/SPEAKING), no barge-in, no reconnect, no streaming transport. | One `VoiceRuntime` facade exposing `speak(text)`, `listen(timeout)`, `cancel()`, and a session state enum; tests for the state transitions. |
| 3 | Memory and Personalization | **PARTIAL** | Room lessons/agent_tasks (`HistoryDb`), `AgentStore`, memory/fact repos, `Client.kt`; backup omits Room DB (D2) and restore clears chats. No single memory authority with backup/restore. | One `MemoryRepository` interface covering prefs agents/clients, memory facts, lessons and chat history; backup round-trip test. |
| 4 | Android Phone Control | **PARTIAL** | `AssistantAccessibilityService`, `UniversalAutomator`, `NodeFinder`, `ScreenText`, `ChatListMatcher`, `ContactMatch`, `YouTubeSearch`, `YouTubeCheck`, `SendControl`, `TikTokWindow`, `TaskForegroundService`, `WakeService`, `OverlayService`; accessibility allowlist not package-scoped; postcondition missing for simple actions. | Extract an `AndroidActionAdapter` per action (open_app, settings, alarm, call, read_screen) with an explicit postcondition; keep existing implementations behind it. |
| 5 | Typed Tool Registry | **PARTIAL** | Two parallel declarations: OpenAI JSON schemas in `Tools.definitions()` and validation specs in `ActionGuard.specs` (52/52 match, verified in section C); dispatch switch in `ToolExecutor.execute`; approval set `needsConfirm` (`ToolExecutor.kt:65`); per-tool postcondition/risk/approval fields absent or split. | One `ToolRegistry` entry per tool holding schema, risk tier, permissions, approval requirement, timeout, postcondition and idempotency; generate schema and guard from it; parity test. |
| 6 | Policy and Permission Engine | **PARTIAL** | `ActionGuard.kt` (allowlist/schema/risk), runtime permission/accessibility checks in `ToolExecutor.execute`, `blockedError` banking keywords, `needsConfirm` set, `autoSend` keyword bypass (`ToolExecutor.kt:116-120`, `AppViewModel.isExplicitSend`), agent allowlists. Policy is scattered across tool, executor and UI layers; no single decision object. | One deterministic `PolicyEngine.decide(action)` returning `Allow` / `RequireApproval` / `Deny(reason)` before any executor runs; move `needsConfirm`, banking check and auto-send rule into it. |
| 7 | Approval Center | **PARTIAL** | `askConfirm` (`AppViewModel.kt:989-1024`), `ConfirmRequest` (96-101), `ConfirmBubble` overlay, in-app `ConfirmOverlay`; `approve()`/`reject()` complete a `CancellableContinuation<Boolean>`. No token, no expiry, no per-field preview (summary is a plain string truncated to 400 chars in `ConfirmBubble`), no binding to args or to the UI shown, no single-use consumption record. | Replace boolean completion with an `ApprovalRequest(token, actionId, hash, expiresAt)` model; preview fields; token consumed once; keep overlay card UI. |
| 8 | Third-party Integration Adapters | **ABSENT** as a module (code exists inline) | Third-party behaviour is hard-coded in `ToolExecutor`/`UniversalAutomator` (WhatsApp/imo/TikTok/YouTube UI flows) and `LlmClient`/Telegram/Research clients; no YouTube Data API or WhatsApp Cloud API adapter; no adapter interface. | Define adapter interfaces and one adapter first: a YouTube Data API adapter (search/comment/subscribe) behind Policy + Approval. |
| 9 | Action Verification Engine | **PARTIAL** | Inline proofs: `YouTubeCheck` (watch/playing proof), `SendControl.boxCleared`/`boxHasMessage`, bubble/tick proof in `UniversalAutomator.proof()`, `Claims.verifiedTags`, `FlowPolicy.failedLine`; missing for open_app/open_settings/open_url/set_alarm/make_call (D5); no central record of the evidence used. | One `Verifier.verify(action, observation): Verified | NotVerified(reason)`; migrate existing proofs; record evidence in the event log. |
| 10 | Security and Privacy Core | **ABSENT** as a module | `Prefs` uses `EncryptedSharedPreferences`; `network_security_config.xml`; `allowBackup=false`; `PendingIntent.FLAG_IMMUTABLE`; but plaintext chat/memory/logs, exported `IncomingCallReceiver` (D1), no redaction utility, no key rotation, `PRIVACY.md` encryption claim false (D4). | Redaction helper for logs/backups; secure-storage interface; hardening of exported components and manifest permissions; no new crypto dependency. |
| 11 | Observability and Recovery | **PARTIAL** | `ErrorLog`, `ActionLog`, `VoiceLog`, `DailyLog`, device monitor (`DeviceMonitor`), `TaskForegroundService` command resume, `ReminderLog` catch-up, `WorkflowWorker`/`AutomationScheduler`; no event id/correlation, plaintext logs, no boot receiver for reminders, no task-level recovery state. | Structured event record (id, taskId, step, outcome, evidence) written through a redacting logger; persist task state for resume. |
| 12 | Testing and Release Infrastructure | **WEAK / PARTIAL** | 151 JVM tests pass in 46 suites; Gradle wrapper pinned; versionCode/name present; but no CI, no instrumented or UI tests, no approval-policy tests, lint fails with 3 errors, release signed with debug key, source not tracked in git, docs conflict (section F). | A single script `check` running tests + lint + debug/release build, failing on lint errors; record artifact sha256; approval-policy test set as the first new tests. |

Biggest structural gaps in one line: modules 8 and 10 are absent as modules; modules 5, 6, 7 and 9 (tool contracts, policy, approval, verification) exist only as scattered partial code, which is why the approval engine cannot enforce the standard's guarantees.

## M. SECURITY AND RELIABILITY RISKS AND APPROVAL-ENGINE GAP ANALYSIS

### M.1 Threat-model mapping

Labels: code VERIFIED = source reading confirmed the mechanism; LIKELY = mechanism present and plausible, no device exploit test; UNVERIFIED = not tested.

| Threat | Existing control (evidence) | Gap / risk found | Label |
|---|---|---|---|
| **Prompt injection** (web, chat, screen text, notifications, files) | System prompt instructs the model to treat screen/web content as data; `ActionGuard` allowlist; `needsConfirm`; `Claims`/`ExcuseGuard`; `AutoReplyHandler` guard lines; blocked bank keywords. | Untrusted text (incoming WhatsApp/SMS notifications, `read_chat` screen text, web pages, documents, memory/lesson text) enters the same model context that can emit tool calls. Separation is instruction-only, not deterministic. A crafted notification or page could ask the model to call `phone_control`/`open_url`/`send_*`. `AutoReplyHandler` can run the LLM without a user turn (`AutoReplyHandler.kt:44`, `GlobalScope`). No injection test exists. | LIKELY |
| **Spoofed recipient** | Chat header check before typing (`chatHeaderMatches`), fuzzy chat-list match, `ContactMatch`, phone-number normalisation for `wa.me`, approval text includes `app → target`. | Recipient identity is a display-name string match; a lookalike/renamed contact, duplicate name, or profile row with a Message button can pass. Approval preview shows the same unverified string, not a canonical ID (phone/contact id/chat id). No device test of lookalike contacts. | LIKELY |
| **Approval replay** | `askConfirm` uses a per-call `CancellableContinuation<Boolean>` (`AppViewModel.kt:989-1024`); a replaced bubble completes the old one with false; bubble ignores repeat taps. | No token or request id exists at all; approval is a bare boolean. Any code path holding the continuation can complete it. There is nothing to bind, expire or single-use; the real bypass is the next row. | code VERIFIED |
| **Stale approval / edited draft** | Text is typed into the target app and verified (`SendControl.boxHasMessage`) before approval; approval dialog shows app/target/message (`ask("Send WhatsApp message?", "WhatsApp → target\nmessage")`). | After `ask` returns true, the code does **not** re-read the message box before tapping Send (`UniversalAutomator.kt:1104-1152`); it snapshots the thread and calls `tapSendStrategies`. Text edited in the box between approval and tap (by the user, IME, or another accessibility service) would be sent unverified. No approval timestamp or expiry. Overlay `ConfirmBubble` truncates the preview to 400 chars (`summary.take(400)`), so a long message is approved with hidden content. | code VERIFIED |
| **Duplicate send** | Proof is polled for 3.5 s; second round only when no proof seen; a `beforeTexts` snapshot avoids counting the typed text. | If the first tap sent but the proof poll times out (slow network/UI), a second send tap is tried (`UniversalAutomator.kt:1139-1160`), which can send the message twice. No idempotency key or "already sent once" flag. | LIKELY |
| **Secret leakage** | Keys in `EncryptedSharedPreferences` (`Prefs`); `network_security_config` cleartext disabled; API keys not logged in `LlmClient` source check; key display shows only a tail. | Chat text, screen text, notifications, memory facts and message bodies are stored/logged in plaintext (`ActionLog`, `VoiceLog`, `DailyLog`, Room); no redaction helper; `EdgeTtsCodec.kt:19` hardcodes a public Edge token; keys can appear in error strings or crash logs; clipboard typing exposes message text to other apps on Android ≤ 12 (targetSdk 35 limits clipboard read, older OS not). | code VERIFIED (storage), LIKELY (log exposure) |
| **Malicious intents** | `AndroidManifest.xml` `IncomingCallReceiver` is exported with no permission (D1); `MainActivity` exported with SEND filter; `MessageListenerService` bound with notification access; no deep-link handler; `open_url` opens arbitrary http(s). | Any app can broadcast the SMS/call intent to `IncomingCallReceiver` (confirmed High). Exported SEND activity accepts arbitrary content URIs for analysis; no allowlist of MIME/size beyond helpers; no validation of sender for the receiver. | code VERIFIED (receiver), LIKELY (SEND URI) |
| **Overbroad accessibility** | `AssistantAccessibilityService` reads interactive windows, performs gestures, requires user enabling; banking block by package-name keywords (`ToolExecutor.blockedError`, `blockedWords`). | Policy scope is not package-based; every app except name-matching banking apps is readable and clickable, including Chrome-hosted banking, email, password managers. `canRetrieveWindowContent` across all apps is a privacy risk and raises Play Store review risk. No per-app allowlist. | code VERIFIED |
| **Ambiguous voice** | Voice text goes through the same approval path as chat text. | `autoSendTurn = isExplicitSend(t)` (`AppViewModel.kt:595,641,2439`) sets `autoSend=true` for the whole turn when the transcript matches send/comment/send-it-now phrases; then `ToolExecutor.ask` returns true without a card (`ToolExecutor.kt:116-120`). Misheard or ambiguous Bangla/English can therefore send a message/comment with no approval. A spoken "yes" has no UI state to bind to; there is no per-request re-confirmation in live mode. | code VERIFIED |
| **Compromised key / token** | Debug-signing key; encrypted prefs; no token logging found. | Release APK is signed with the Android debug certificate and published; anyone with the debug keystore can sign an update; no release keystore policy; Telegram/LLM keys stored without rotation or revocation flow; Edge TTS endpoint is not an official contract. | code VERIFIED |

Additional reliability risk already in section D: `fallbackToDestructiveMigration` at DB version 1 (`HistoryDb.kt:105,119`) can wipe history on a future version bump (LIKELY data loss at next schema change); backup omits Room DB and restore clears chats (D2, code VERIFIED).

### M.2 Approval-engine gap analysis

**What exists today (all code VERIFIED):**

- Trigger: `askConfirm(name, summary)` (`AppViewModel.kt:989-1024`) shows `ConfirmBubble` overlay if overlay permission is granted, otherwise sets `pendingConfirm` for the in-app `ConfirmOverlay` card. `approve()`/`reject()` complete a `CancellableContinuation<Boolean>`; `stop()` cancels it.
- What gets approved: only a **title and a text summary** built by `ToolExecutor.summary()` (`ToolExecutor.kt:81-88`), a string such as `WhatsApp → target\nmessage`. No structured fields (app package, account, canonical recipient, body, attachments, mode, expiry). Overlay truncates the summary to 400 chars (`ConfirmBubble.kt`).
- Who asks: `ToolExecutor.needsConfirm` for 8 named tools; for WhatsApp/imo/YouTube flows the `ask` runs inside `UniversalAutomator` after the text is typed and before the send tap.
- Who can skip: `approve()` is callable from app code only (no exported approval component or broadcast found); but `ask()` returns true when `autoSend=true`, and `autoSend` is set by the phrase regex `isExplicitSend(t)` on the user turn. The in-app confirm card and overlay card have no token, nonce, request id or timestamp.

**What would let a foreign approval token or an edited draft slip through:**

1. **Edited draft:** text is verified in the box before `ask()`, then not re-verified after approval; the send tap uses whatever is in the box. A user edit, IME autocorrect, or another accessibility service modifying the box between approval and tap is sent without re-approval. Nothing binds the approval to the content hash.
2. **Overlay tampering:** `ConfirmBubble` is a `TYPE_APPLICATION_OVERLAY` window (`FLAG_NOT_FOCUSABLE`) with ordinary clickable buttons and no obscured-touch filtering (`setFilterTouchesWhenObscured`/`HIDE_OVERLAY_WINDOWS`). Another app with `SYSTEM_ALERT_WINDOW` can draw over the card to spoof or redirect the Approve tap (tapjacking). Android 12+ blocks touch *pass-through*, not an overlay drawn on top of the card. An installed accessibility service can also click the Approve button. The in-app card is safer but shares the same missing binding.
3. **Phrase bypass:** a turn containing "send it now"/"এটা পাঠাও" skips the card for messages, comments and posts, including in live voice; there is no way for the card to distinguish an explicit-approval phrase from an ambiguous transcript.
4. **No foreign token exists to steal** because no token exists: there is no signed/opaque approval artifact an external component could present, and no `consumed` state. Stale completions are avoided only by the single in-memory `CompletableDeferred` and by rejecting on replacement; a second `approve()` tap after `answered=true` is ignored by the bubble.
5. **Truncated preview:** long bodies (over 400 chars in the overlay) can hide the essential part of the message being approved.
6. **Wrong recipient:** approval displays the fuzzy target name, not the canonical chat id; a header that matched by name still passes.

**What an exact-action single-use approval token must bind:**

| Field | Content |
|---|---|
| `token` | Cryptographically random ≥128-bit value generated per approval request (SecureRandom), never reused, stored only in memory |
| `requestId` | Unique id of the displayed approval card; the UI approve action submits this id and the token |
| `taskId` / `turnId` | The orchestrator task and model turn that requested the action |
| `actionId` | Tool/action name + contract version (e.g. `send_message@1`) |
| `channel` / `platform` | Target app package + adapter (whatsapp/imo/sms/youtube) and whether API or accessibility route |
| `account` | Sending account identity on that platform (phone number / signed-in account), not just app name |
| `recipient` | Canonical recipient id (normalised phone number, contact id or resolved chat id) plus display name; must equal the id the executor will use |
| `destination` | Existing thread id vs new conversation; for comments the video id/channel id |
| `contentHash` | SHA-256 of the exact UTF-8 body/comment text, full length, not truncated in the preview |
| `attachmentHash` | List of (URI/content hash, MIME type, size, filename), empty if none |
| `mode` | Operation type (send message, post comment, subscribe, call, etc.) and risk tier |
| `issuedAt` / `expiresAt` | Issue time and short expiry (e.g. 60–120 s, configurable per risk tier) |
| `state` | `ISSUED → APPROVED → CONSUMED` (or `REJECTED` / `EXPIRED`); `CONSUMED` is written atomically before the irreversible step; reuse is rejected |
| `approvalMethod` | Explicit UI tap on the card bound to `requestId`; a voice "yes" is accepted only if it references that `requestId` and the app re-speaks or re-shows the exact binding; phrase matching alone never approves |
| `binding check` | Immediately before the irreversible step the executor re-reads the actual target (message box/thread header/comment text), recomputes `contentHash` and `recipient`, and aborts if either differs from the token; after the tap, verification runs once and a failed proof does not trigger a second blind tap |

Token rules that close the gaps above: the model and LLM output never see or handle the token; the executor accepts only an `ApprovedAction` object created by the Approval Center after `state=APPROVED`; any edit to content, recipient, attachment or channel invalidates the token and requires a new card; the overlay card sets obscured-touch filtering and hides the token in memory only; expiry and task cancellation invalidate the token; replaying the same token is rejected with a logged event.

## N. PERFORMANCE BOTTLENECKS (MEASURED WHERE POSSIBLE)

No optimisation claim is made anywhere in this section. All numbers below are static or build-host measurements on this x86_64 Linux build machine; **none is a Vivo Y03t runtime measurement**, because no device is attached.

### N.1 Measured on this machine

| Metric | Measured value | Method / label |
|---|---|---|
| Published release APK size | **2,130,679 bytes** (1.19.4, sha256 `f3f70868…`) | file size, section G. Measured (artifact). |
| Release `classes.dex` (uncompressed) | **3,762,700 bytes** | `unzip -l aether-1.19.4-release.apk`. Dominant entry; next entries: `resources.arsc` 92,812 B; largest `res/*.webp` 36,480 B; `AndroidManifest.xml` 21,720 B; `kotlin/kotlin.kotlin_builtins` 18,661 B; native `libandroidx.graphics.path.so` 10,096–10,760 B. Measured. |
| Debug APK size | 11,709,980 bytes | section G. Measured. |
| Source size | 95 `.kt` files, 28,733 lines under `app/src/main/java` | section A. Measured. |
| Four largest classes — source lines | AppViewModel.kt 3,656; ToolExecutor.kt 2,939; UniversalAutomator.kt 2,693; SettingsScreen.kt 1,772 | section A. Measured. |
| Four largest classes — compiled class files (debug) | `ToolExecutor.class` **359,315 B**; `UniversalAutomator.class` **334,641 B**; `AppViewModel.class` **310,879 B**; `SettingsScreenKt.class` **146,652 B** (note: `ui/CentersKt.class` is 177,497 B and `LiveCallScreenKt.class` 121,922 B; the largest single class in the debug tree is ToolExecutor). | `find app/build/tmp/kotlin-classes/debug -name '*.class' -printf '%s %p\n'`. Measured (host build output). Class-file size is **not** runtime heap; ART heap/PSS is BLOCKED. |
| Fixed waits, whole main source | **248** `delay(` call sites (`AppViewModel` 1, `ToolExecutor` 153, `UniversalAutomator` 84, `SettingsScreen` 1; remainder in other files); `Thread.sleep` 10 files/uses in main; `runBlocking` 18 (`AppViewModel` 17, `TikTokManager` 1) | ripgrep counts, measured. `delay(n)` are fixed sleeps inside automation flows; polling helpers (`pollUntil`, `pollValue`, `pollSendNode`) exist alongside them. |
| Cold-start static blocker count | `AppViewModel.init` (lines 379-422) runs **14** synchronous setup calls checked in lines 379-405 (encrypted prefs creation/reads, `loadChat()` with `runBlocking` over Room, voice-log read, agents/clients file reads, alarm scheduling, WorkManager reschedule, follow-up scheduling, TTS init, router self-check) plus delayed work | source reading, measured statically. |

### N.2 Blocking Room work on cold start

- **What blocks:** `loadChat()` calls `runBlocking { … }` over Room (`AppViewModel.kt:392`; Room blocks `AppViewModel.kt:3523-3643`; UI calls at `ChatScreen.kt:233,270,273` and `AgentsScreen.kt:220,226` run Room queries with `runBlocking`). On first open this includes the Room database file creation at version 1 (with `fallbackToDestructiveMigration` at `HistoryDb.kt:105,119`).
- **Cold-start cost in ms:** **BLOCKED — not measured.** A JVM build host cannot measure ART database open, encrypted-prefs Keystore work, or PackageManager scanning on the Vivo Y03t.
- **Measurement plan tied to the Vivo Y03t (Android 14) — to run before any optimisation claim:**
  1. `adb shell am force-stop com.yasin.assistant` then `adb shell am start -W -n com.yasin.assistant/.MainActivity` three times; record `TotalTime`, `WaitTime`, `Status`. Compare 1.19.4 with the next candidate build on the same device.
  2. Enable `StrictMode` disk read/write in a debug build and capture `adb logcat -s StrictMode` to list the blocked main-thread call sites; fix each, then re-run step 1.
  3. `adb shell dumpsys meminfo com.yasin.assistant` right after cold start and after opening chat, to record PSS/heap for AppViewModel/ToolExecutor/UniversalAutomator live objects (class-file bytes do not give this).
  4. `adb shell dumpsys gfxinfo com.yasin.assistant framestats` on chat open and scroll to detect dropped frames while Room queries run.
  5. Optional automated baseline: AndroidX Macrobenchmark with `StartupTimingMetric` (a new dependency; not present today; requires owner approval).
- **Known static risk:** a 4 GB phone with a large chat history may show a long blank frame or ANR at launch because multiple Room queries plus file reads run before the first frame. This is LIKELY, not measured.

### N.3 Fixed waits

- 248 `delay(` sites, concentrated in `ToolExecutor` (153) and `UniversalAutomator` (84). The earlier audit (section D8) lists fixed waits after taps (`delay(600)`, `delay(800)`, `delay(900)`, `delay(1000)`, `delay(3000)`) mixed with polling, bounded loops (scrolls ≤ 16, attempts ≤ 2–3, step limit 12).
- **Consequence (LIKELY, unmeasured):** on a slow or loaded Vivo each fixed wait is either too short (flaky failure) or too long (slow task); total task latency grows by seconds. The measurement plan is the same device run in N.2 plus per-step timestamps from the action log; no latency figure is claimed today.

### N.4 APK size

- 2.13 MB published release APK, 3.76 MB uncompressed dex: small by Play standards. Size is **not** identified as a current problem; the debug 11.7 MB is only a development artifact. If Play delivery (AAB) is added later, split/App Bundle is the standard route; not needed for sideload.

## O. RECOMMENDED ARCHITECTURE (CURRENT CODE → 12 MODULES)

The app is one Gradle module (`app`) with packages `core`, `data`, `net`, `service`, `tools`, `ui`, `util`. The mapping below keeps the existing package structure first and extracts boundaries as classes/packages inside the same module; splitting into separate Gradle modules is a later optional step (it adds build risk and is not required for the guarantees).

### O.1 File-to-module map

| Target module | Files today that become the module |
|---|---|
| 1 AI Brain and Task Orchestrator | `AppViewModel.kt` (`runAgent`, `liveAgentAnswer`, `runLiveSingle`, `runGroupTurn`, tool loop), `net/LlmClient.kt`, `net/AiRouter.kt` (routing part), `core/Claims.kt`, `core/ExcuseGuard.kt`, `service/TaskForegroundService.kt` |
| 2 Voice and Conversation Runtime | `net/VoiceEngine.kt`, `net/VoicePlayer.kt`, `net/EdgeTts.kt`, `net/EdgeTtsCodec.kt`, `net/TtsCodec.kt`, `util/VoiceRecorder.kt`, `util/VoiceDesign.kt`, `service/LiveCallService.kt`, `ui/LiveCallScreen.kt`, `AppViewModel` speak/listen functions (`1875-2160`, `2363-2552`), `AiRouter.transcribe` |
| 3 Memory and Personalization | `data/AgentStore`/`Agent.kt`, memory repos/entities under `data/memory`, `data/Client.kt`, `data/HistoryDb.kt` + DAO, `util/Prefs.kt` personal fields, lesson rules, `data/Backup.kt` |
| 4 Android Phone Control | `service/AssistantAccessibilityService.kt`, `tools/UniversalAutomator.kt`, `tools/ToolExecutor.kt` (device/direct-intent actions), `util/NodeFinder.kt`, `ScreenText.kt`, `ChatListMatcher.kt`, `ContactMatch.kt`, `YouTubeSearch.kt`, `YouTubeCheck.kt`, `SendControl.kt`, `TikTokWindow.kt`, `TikTokManager.kt`, `service/OverlayService.kt`, `WakeService.kt`, `TaskForegroundService.kt`, `service/ConfirmBubble.kt` |
| 5 Typed Tool Registry | `core/ActionGuard.kt` + `tools/Tools.kt` + `tools/ToolExecutor.kt` dispatch switch → single `ToolRegistry` entry per tool |
| 6 Policy and Permission Engine | New `PolicyEngine` built from: `ActionGuard.kt` risk/allowlist, `ToolExecutor.blockedError`/`blockedWords`, permission/accessibility checks in `ToolExecutor.execute`, `needsConfirm` set, `isExplicitSend` auto-send rule, agent allowlists |
| 7 Approval Center | `AppViewModel.askConfirm`/`ConfirmRequest`/`approve`/`reject` (`96-101`, `989-1024`, `1063-1069`), `service/ConfirmBubble.kt`, `ui/ConfirmOverlay.kt` → rebuilt around `ApprovalRequest`/token |
| 8 Third-party Integration Adapters | New interfaces; adapters wrap `LlmClient.kt`, Telegram client, `net/Research.kt`, image gen, and the existing UI flows in `UniversalAutomator.kt` (YouTube/WhatsApp/imo/TikTok/social) + `ToolExecutor` `send_*`/`youtube*` functions; new YouTube Data API adapter |
| 9 Action Verification Engine | New `Verifier`; moves `YouTubeCheck`, `SendControl` proofs, bubble/tick proof, `Claims.verifiedTags`, `FlowPolicy.failedLine`; adds postconditions for open_app/settings/url/alarm/call |
| 10 Security and Privacy Core | `util/Prefs.kt`, `AndroidManifest.xml`, `res/xml/network_security_config.xml`, `data/Backup.kt`, `core/ErrorLog.kt`/`ActionLog.kt`/`VoiceLog.kt` redaction, exported components |
| 11 Observability and Recovery | `core/ErrorLog.kt`, `ActionLog.kt`, `VoiceLog.kt`, `DailyLog.kt`, `core/DeviceMonitor.kt`, `data/Workflow*`/`WorkflowWorker`, `AutomationScheduler`, `ReminderReceiver`/`ReminderLog`, `TaskForegroundService` resume state, `ui/SettingsScreen.kt` diagnostics |
| 12 Testing and Release Infrastructure | `app/src/test/**` (46 suites), `app/build.gradle.kts`, `settings.gradle.kts`, `gradle/wrapper/*`, `install-guide.md`, new CI/check script and release checklist |

### O.2 Layering: where Policy, Approval and Verification must sit

Allowed call direction (top depends on bottom, never reverse):

```
UI / Voice surface
      │  user text / audio
      ▼
[1] Orchestrator (LLM proposes tool calls as data only)
      │
      ▼
[5] Typed Tool Registry  ── schema/validation only, no execution
      │
      ▼
[6] PolicyEngine.decide(action, context) → Allow | RequireApproval | Deny(reason)
      │
      ├── RequireApproval ──► [7] Approval Center: builds exact ActionEnvelope,
      │                          issues single-use token, shows card, validates expiry/hash,
      │                          returns ApprovedAction (opaque) or REJECTED/EXPIRED
      ▼
Executor gateway: accepts ONLY an ApprovedAction (or an Allow decision for read-only/low-risk)
      │
      ▼
[8] Integration Adapter (YouTube API / wa.me / accessibility flow / device intent)
      │
      ▼
[9] Verification Engine: authoritative postcondition + evidence record
      │
      ▼
[11] Observability (redacted event) → result object → Orchestrator → UI
```

How bypass is prevented structurally:

1. The model exchanges text/JSON only with the Orchestrator. It has no reference to adapters, `ToolExecutor`, `UniversalAutomator` or the AccessibilityService; tool calls are parsed and passed through the registry.
2. The executor gateway's public entry point takes an `ApprovedAction` type that only the Approval Center can construct (opaque wrapper, private constructor, `internal` factory). A raw model JSON call cannot reach an adapter.
3. Policy is deterministic code, not a prompt instruction: `autoSend` phrase skipping is removed from the approval path; a voice "yes" can only resolve the pending `requestId` after the card displays the exact binding (or the app re-reads the binding aloud and matches the next utterance to that id).
4. Verification is part of the execution result: an adapter cannot return "sent" itself; only the Verifier produces `VERIFIED` with its evidence; the model receives the verified outcome and cannot upgrade a `NOT_VERIFIED` to success (`Claims`/`ExcuseGuard` stay as the last output filter).
5. Security core wraps logging/storage so adapters cannot write raw bodies/keys to logs.
6. Module 8 adapters are replaceable: accessibility flow and official API adapter implement the same interface, so switching YouTube comment/subscribe from accessibility to Data API changes no policy, approval or verification code.

### O.3 Migration order that keeps the app building and installable at every step

Each step is a separate version bump and release; every step ends with `test` + `assembleRelease` + install/launch/device smoke test on the Vivo.

1. **Baseline and P0 safety/data fixes** (section P phase 0). No architectural move yet.
2. **Extract `ActionEnvelope` + typed fields** from existing call sites while keeping the old `ToolExecutor` API as a thin wrapper. Build + all existing tests must pass unchanged.
3. **Single `ToolRegistry`** generated from the 52 existing tools; parity test against old `Tools.definitions()` and `ActionGuard.specs` (no behaviour change).
4. **`PolicyEngine`** returning `Allow/RequireApproval/Deny`, initially reproducing today's exact rules (including current confirm set) — test table locks current behaviour, then the autoSend rule is changed in phase 5 with approval-policy tests.
5. **Approval Center with token** and executor gateway accepting only `ApprovedAction`; migrate WhatsApp/imo/SMS/YouTube flows to the gateway; delete the phrase bypass here.
6. **Verification Engine** extracting existing proofs first, then adding missing postconditions.
7. **Adapters**: YouTube Data API adapter (optional OAuth) and WhatsApp `wa.me` user-mediated adapter behind the same interface.
8. **Voice runtime** facade and session state machine (TTS/STT unchanged internally).
9. **Orchestrator state machine** and persisted task state; observability fields.
10. Optional: split packages into Gradle modules only if a concrete benefit appears; not needed for the guarantees above.

## P. PRIORITIZED ROADMAP IN PHASES

Risk tiers follow the standard's ladder: **R0** read-only/no side effect, **R1** user-visible local change recoverable by undo, **R2** external data/purchases/irreversible external effect or outbound message, **R3** account/security/safety critical. Order: P0 safety and data-loss items first (owner audit), then the recovery order from the standard: build/install/startup → TTS → STT → live session → action framework → Android device actions → YouTube supported API actions → WhatsApp supported path → imo → end-to-end regression/release. No phase starts before the previous phase's release gate passes.

| Phase | Goal | Capability | Files (primary) | Risk | Acceptance test (automated) | Device test (Vivo Y03t) | Must stay working |
|---|---|---|---|---|---|---|---|
| **0. P0 safety and data loss** | Close confirmed High/Medium defects | Security core part 1, backup, DB, manifest | `AndroidManifest.xml`, `IncomingCallReceiver.kt`, `data/Backup.kt`, `AppViewModel.kt` backup/restore + Room `runBlocking` paths, `HistoryDb.kt`, `res/xml`/strings, `PRIVACY.md`, `STORE_LISTING.md` | R3 receiver, R2 backup, R1/R2 others | Unit tests for receiver rejection (permission/action allowlist), backup round-trip includes chats/memory, DB migration test, existing 151 tests pass, `lint` 0 errors | Spoof SMS from adb/another app is ignored; backup → clear → restore keeps chats; upgrade 1.19.4 → new version keeps data; cold start no ANR | All existing features and settings |
| **1. Build, install, startup stability** | Reproducible baseline and startup | Build/startup capability | git baseline commit, `app/build.gradle.kts`, `install-guide.md`, new `scripts/check.sh`, `AppViewModel.init` (move blocking work off main thread), `ChatScreen.kt`/`AgentsScreen.kt` Room calls | R1 | `test` + `lint` + debug/release build all exit 0 in one script; startup instrumented test added if feasible | Install over 1.19.4 (same signature); `am start -W` recorded 3×; StrictMode log clean; no crash in `logcat -b crash`; large-history chat opens | Data after upgrade, all features |
| **2. TTS output** | Audible, truthful speech | TTS output | `net/VoiceEngine.kt`, `VoicePlayer.kt`, `EdgeTts.kt`, `AppViewModel` `trySpeak*`/self-test, `VoiceLog` | R1 + external provider R2 | Codec/voice/key tests expanded: provider error status surfaced, fallback order, no silent skip | Standalone self-test audible on speaker + Bluetooth for each configured provider; Voice log names engine + `play=yes`; wrong key shows exact HTTP status; falling back to local TTS works | STT, chat, saved voices/settings |
| **3. STT input** | Reliable Bangla/English transcript | STT input | `util/VoiceRecorder.kt`, `AppViewModel.transcribeAudio`/`onChatAudio`, `AiRouter.transcribe` | R2 (audio leaves device) | Script-lock unit tests (extract `goodBangla`/`hasArabic` predicates); no key → honest error | Hold-to-talk Bangla + English transcribe correctly; mic permission denied shows honest error; no key shows honest error | TTS, chat text input |
| **4. Live voice session** | Stable hands-free session | Live voice session | `service/LiveCallService.kt`, `ui/LiveCallScreen.kt`, `AppViewModel` live functions, session state enum | R2 (mic, hands-free side effects go through approval) | Session state-machine unit tests (listen→think→speak→cancel; barge-in; end cleanup) | 3+ turns; tap-to-interrupt stops speech; end call releases mic; FGS survives app switch; no leaked recorder | TTS, STT, chat |
| **5. Action execution framework** | Deterministic policy + approval + verification gateway | Modules 5, 6, 7, 9 | New `core/ToolRegistry`, `PolicyEngine`, `ApprovalCenter`/`ApprovalRequest`, executor gateway; `ActionGuard.kt`, `ToolExecutor.kt`, `UniversalAutomator.kt` `ask`, `AppViewModel.askConfirm`/`ConfirmRequest`/`isExplicitSend`, `ConfirmBubble.kt`, `ConfirmOverlay.kt` | R2/R3 | **Approval-policy tests (mandatory):** no send without approval; DB edit/autocorrect after approve → rejected; expiry → rejected; token reuse → rejected; changed recipient/content/attachment → new card; phrase "send it now"/Bangla equivalent does not bypass; double-tap Approve → one execution; stale approval after cancel → rejected; preview shows full body; voice yes bound to requestId only; registry parity test | Card shows channel/account/recipient/full body/attachments; edit in box after approve is not sent; cancel leaves nothing sent; one tap sends once | All existing tools and flows (wrapped, same outputs) |
| **6. Android device actions** | Verified phone control | Phone control actions | `AssistantAccessibilityService.kt`, `ToolExecutor.kt` open_app/open_settings/open_url/set_alarm/make_call, `UniversalAutomator.kt`, `PolicyEngine` banking/package rules, new `Verifier` postconditions | R1/R2 | Unit tests for postcondition evaluators (`Claims` + new verifiers); package-allowlist policy tests | Each action verified (foreground package/expected settings page/alarm in clock app/call screen); Chrome bank URL refused; honest error when service off | Phases 2–5 capabilities |
| **7. YouTube supported API actions** | Comment/subscribe through official API with fallback | YouTube comment, subscribe, search+play | New `net/YouTubeDataApi.kt` adapter + OAuth flow (owner Cloud project, scope `youtube.force-ssl`), registry entries, policy quota guard, existing `UniversalAutomator.youtubeFlow*` as approved fallback | R2 | Adapter tests with fake HTTP (request shape, 401/403/quota error surfacing, quota counter); approval required before call | Owner signs in once; comment posted and visible from second account; subscribe appears; search.list → videoId → `ACTION_VIEW` watch URL plays; quota error shown honestly | YouTube accessibility search+play, phases 2–6 |
| **8. WhatsApp supported messaging path** | Reliable, verified, approved WhatsApp send | WhatsApp send | `UniversalAutomator.sendMessage`/`sendMessageLegacy`, `ToolExecutor.sendWhatsapp`/`whatsappFlow`, new `WhatsAppWaMeAdapter` (user-mediated) behind adapter interface; document Cloud API as unavailable for personal number | R2 | Adapter tests for `wa.me` URL building/number normalisation; send proof tests for bubble/tick only (box-empty not success); approval-policy tests for WhatsApp path | Approval card bound to recipient + body; exactly one message on receiver phone; no bubble → NOT CONFIRMED; `wa.me` draft stays unsent until user taps; mode without accessibility offers hand-over | Phases 2–7 |
| **9. imo supported messaging path** | Honest supervised imo send | imo send | `UniversalAutomator.sendMessage` imo branch, contact matching/hand-over result, docs stating no official imo API | R2 | Hand-over result tests; proof tests; approval-policy tests for imo path | Two-account test: bubble/double-tick proof or NOT CONFIRMED with hand-over; no wrong-chat typing | Phases 2–8 |
| **10. End-to-end regression and release qualification** | Release-candidate proof | All ten capabilities | New `app/src/test` suites for approval/policy/registry/verifiers; `scripts/check.sh`; `install-guide.md` known-issues/device-evidence section; CI config if owner wants | R2 | All gates in section R pass or are explicitly waived in writing | Full 10-case device suite on Vivo Y03t with logs captured; upgrade test; boot/reminder test | Everything |

First three capability fixes (owner-visible order from the brief, after P0): TTS output (phase 2), WhatsApp send with exact approval + verified proof (phases 5+8), YouTube play (phase 7/6). Note: phase 5 (approval gateway) is a prerequisite for calling the WhatsApp fix "fixed" safely, because without token binding + post-approval re-check the send is neither safe nor verifiable.

## Q. BREAK-THE-LIMITS ANALYSIS FOR THE SEVEN OWNER-REPORTED FAILURES

The seven failures below are the repeated owner-reported symptoms recorded in this repository's release notes and owner brief for 1.19.3/1.19.4: (1) fake-excuse replies instead of honest errors, (2) voice/TTS not audible, (3) YouTube song not playing, (4) WhatsApp send not completing/verified, (5) imo send not completing/verified, (6) TikTok comment reading from the wrong screen, (7) Settings navigation and screen reading incomplete/wrong. No new phone logs exist; each root cause is stated at its evidence level. Nothing below proposes bypassing authentication, security controls, private APIs or platform policy.

For each: (a) actual restriction and layer, (b) legitimate alternatives found in current official Android / app documentation, (c) strongest supported route, (d) evidence needed on the Vivo Y03t.

### Q.1 Fake-excuse replies instead of real errors

- **Restriction / layer:** not a platform limit. It is a response-generation layer issue: the model wrote success/friendly text instead of repeating a tool failure. Fixed in 1.19.4 with deterministic guards `ExcuseGuard` (Bangla/English failure lines) and `Claims` (only claims verified tags), applied after tool results. Tests pass (`ExcuseGuardTest1194` 9, `MarkdownAndClaimsTest` 9). Device behaviour of the fixed build is UNVERIFIED.
- **Legitimate alternatives:** deterministic post-filter on model output (implemented); structured tool-result protocol so the orchestrator returns the tool's `Error:`/not-confirmed line verbatim when the guard fires; live mode uses the same `runTool` + guards.
- **Strongest route:** keep the deterministic guards as the final gate before any text reaches UI/TTS, and make the tool result the single source of truth for success/failure (verification engine evidence). The model never phrases a result as success without `VERIFIED`.
- **Evidence on Vivo:** force each failure (accessibility off, no network, YouTube search miss, send not confirmed) and capture the exact English and Bangla reply; `logcat` and action log show the tool error line and the guard line; no reply claims success.

### Q.2 Voice / TTS not audible

- **Restriction / layer:** multi-layer and not a platform limit. Candidate layers: (i) provider layer — ElevenLabs key/plan/credit returns an HTTP error and earlier builds discarded the response body; (ii) audio route/focus layer — `AudioManager` focus or Bluetooth/wired route; (iii) local layer — Android `TextToSpeech` engine not initialised or Bangla voice data missing; (iv) settings layer — saved voice id not present on the account. Root cause on the owner's phone: **unknown** (no device logs; keys live on the phone).
- **Legitimate alternatives (official):** surface and classify provider HTTP status (401/403/402/429) instead of silent skipping; keep the fallback chain ElevenLabs/Gemini → Edge read-aloud → Android `TextToSpeech` (official Android API; `isLanguageAvailable`/`setLanguage` and `onInit` status are official checks); audio focus with `AudioAttributes` USAGE_MEDIA/CONTENT_TYPE_SPEECH (already used); on Android 14 check `AudioManager.getDevices(GET_DEVICES_OUTPUTS)` for speaker/Bluetooth/wired. Edge read-aloud is an undocumented consumer endpoint, not an official third-party API — keep it only as a clearly labelled fallback and do not make it the primary promise.
- **Strongest supported route:** Android `TextToSpeech` as the guaranteed local floor, provider chain above it, with a Settings self-test that names the engine that actually produced audio and shows the real provider error. No claim "voice fixed" until the self-test is audible on the phone.
- **Evidence on Vivo:** Settings self-test for each configured provider; Voice log lines with provider, HTTP status, engine, `play=yes`; audible Bangla and English on speaker and Bluetooth; `adb logcat` shows no `AudioTrack`/`MediaPlayer`/`TextToSpeech` error; airplane-mode test shows exact network error.

### Q.3 YouTube song does not play

- **Restriction / layer:** two layers. (i) The YouTube app is controlled only through accessibility (no official API plays media inside the YouTube app), so result layout, ads, mini-player/shorts, surveys and slow network change node trees; path A uses heuristic title matching and coordinate fallback. (ii) Playback proof relies on UI nodes (Pause label) or on-screen elapsed time, which are also heuristic. Root cause on the Vivo: **unknown**.
- **Legitimate alternatives (official):** (1) YouTube Data API v3 `search.list` (official; default allocation 100 `search.list` calls/day plus 10,000 units/day for other endpoints) to get a `videoId`; (2) Android documented intent `Intent.ACTION_VIEW` with `https://www.youtube.com/watch?v=<videoId>` (HTTPS watch URL handled by the installed YouTube app through app links) to start playback without tapping a search result; (3) `MediaSessionManager.getActiveSessions(ComponentName)` — official Android API, requires notification-listener permission, which this app already holds via `MessageListenerService` — to read the active `MediaController.playbackState` (`PlaybackState.STATE_PLAYING`) as authoritative playback proof; (4) `AudioManager.isMusicActive()` as a coarse secondary signal. Existing `ToolExecutor.youtubeSearchAndPlay` (`https://www.youtube.com/results?search_query=`) is already a documented web URL + `ACTION_VIEW`.
- **Strongest supported route:** Data API `search.list` (one call per request, well inside default quota) → `ACTION_VIEW` the watch URL → verify with MediaSession `STATE_PLAYING` (and position advancing) instead of reading the Pause button; keep the current accessibility flow as fallback on the same verified state. This replaces both the fragile result tap and the fragile proof.
- **Evidence on Vivo:** after `ACTION_VIEW`, the YouTube app plays the intended video audibly; MediaController reports `STATE_PLAYING`; position advances; action log records videoId + playback state; an offline run fails with an honest line; no double playback on retry.

### Q.4 WhatsApp send not completing / not verified

- **Restriction / layer:** (i) WhatsApp has no public Android intent or personal API that sends a message to a chosen contact; (ii) accessibility send depends on the compose box, the send arrow node/id and the thread bubble/tick node tree, which vary by version; (iii) proof can time out and trigger a second blind tap; (iv) approval happens after typing without re-check. Root cause on the Vivo: **unknown**.
- **Legitimate alternatives (official):** (1) WhatsApp click-to-chat `https://wa.me/<number>?text=<urlencoded>` (official WhatsApp Help Center) — opens the chat with text prefilled; works only for phone-number targets and the user taps send (**USER_MEDIATED_ONLY**); (2) Android `ACTION_SEND` share sheet (`Intent.ACTION_SEND`, type `text/plain`) — documented intent, opens chooser, user picks chat and sends (user-mediated, not contact-bound); (3) WhatsApp Business Cloud API (official Meta API; requires business portfolio, registered business phone number, Messaging account, access token; messages free-form only inside the 24-hour customer-service window or as approved templates) — not applicable to Yasin's personal number, so **BLOCKED_PENDING_ACCESS** for that use; (4) supervised accessibility automation (current primary) under the approval token and exact proof.
- **Strongest supported route:** keep accessibility as the only route that can *send* from the personal account, but make it safe and truthful: an exact-action approval token bound to app + account + resolved recipient + full body, post-approval box re-check, one send tap only (no blind second tap; instead re-check proof and report not-confirmed), and the `wa.me` user-mediated hand-over as the guaranteed fallback when proof or accessibility is unavailable.
- **Evidence on Vivo:** approval card fields match the chat; one message arrives on the receiver phone; bubble/tick proof recorded; box-empty with no bubble returns NOT CONFIRMED; `wa.me` opens prefilled and waits for user; no duplicate on slow reply; works with WhatsApp in both English and Bangla UI.

### Q.5 imo send not completing / not verified

- **Restriction / layer:** no official public imo API or documented imo send intent was found; operations are accessibility-only. Extra layers: profile-first layout (Message button), contact-name matching, double-tick delivery marks that may be exposed differently in the accessible tree. Root cause on Vivo: **unknown**.
- **Legitimate alternatives:** (1) accessibility automation (current) with header match and bubble/tick proof; (2) Android `ACTION_SEND` share to imo (documented Android intent; whether imo registers a share target and whether it lets the user pick the chat is unverified on the Vivo) — user-mediated; (3) open the chat, type the verified draft, and hand the final Send tap to the user (**USER_MEDIATED_ONLY**, NEEDS_USER_ACTION). No official imo API route exists to request, so the supported outcome is supervised send plus honest hand-over.
- **Strongest supported route:** supervised accessibility send with exact approval binding and bubble/tick proof; when proof or layout fails, stop and offer the typed-draft hand-over instead of retrying blindly.
- **Evidence on Vivo:** two accounts; header matches before typing; approval card bound; double tick (✓✓ per imo FAQ) or new bubble proves delivery; text never typed into a wrong chat; hand-over result shows the typed draft unsent.

### Q.6 TikTok comment reading from the wrong screen

- **Restriction / layer:** accessibility window selection. `rootInActiveWindow`/first window can be the notification shade or quick settings while TikTok is foreground; TikTok comments also require scrolling and live in a bottom sheet. 1.19.3 added `TikTokWindow.canReadTikTok` (foreground package check) and app-window-only selection; tests pass (`TikTokWindowTest1193`). Device result UNVERIFIED.
- **Legitimate alternatives:** (1) foreground-package gate + choose only the window whose package is TikTok (implemented); (2) refuse with honest error when the foreground is the shade/launcher/other app or when TikTok is not installed/signed in; (3) NotificationListenerService — already held — can read TikTok *notifications* only, not in-app comments, so it is not a substitute; (4) TikTok Research API is official only for qualifying academic/non-profit researchers and does not expose a user's personal comment feed; not a route for this feature. Reading in-app comments therefore remains accessibility screen reading, with the window selection being the actual fixable layer.
- **Strongest supported route:** keep the package + app-window gate, add the same gate to every screen read (not only TikTok), and require the TikTok window to be the active/foreground window before scrolling the comments sheet; return the honest "wrong screen" error otherwise.
- **Evidence on Vivo:** open shade/quick settings over TikTok → honest refusal, no random text; open TikTok comments → correct comment text read; `uiautomator dump`/window dump confirms the chosen window package is `com.zhiliaoapp.musically`/TikTok variant; works after closing and reopening TikTok with the bottom sheet expanded.

### Q.7 Settings navigation and screen reading incomplete / wrong

- **Restriction / layer:** Settings rows are in scrolling lists; many rows/labels are not in the first visible window, and OEM Vivo/Funtouch pages differ from AOSP names; screen reading was truncated and could pick a system window (fixed in 1.19.3 by searching Settings, walking the app window with a larger node budget and waiting for results; `ScreenTextTest1193` passes). Root cause on Vivo: **unknown**; device result UNVERIFIED.
- **Legitimate alternatives (official):** (1) Android Settings intents from `android.provider.Settings` for known pages — for example `ACTION_WIFI_SETTINGS`, `ACTION_BLUETOOTH_SETTINGS`, `ACTION_DEVICE_INFO_SETTINGS`, `ACTION_ACCESSIBILITY_SETTINGS`, `ACTION_APPLICATION_DETAILS_SETTINGS` with `package:` URI, `ACTION_BATTERY_SAVER_SETTINGS`, `ACTION_MANAGE_WRITE_SETTINGS` (the app's `openSettings` already uses several of these); these open the exact page without searching; (2) Settings search + app-window node walk for OEM pages that have no public intent (e.g. some Funtouch battery/background pages); (3) full-screen read by concatenating the current app window's visible nodes and continuing with bounded scrolls, with an explicit truncation marker when the budget is reached (no silent cut).
- **Strongest supported route:** intent first for every Settings page that has a public constant, accessibility search only as fallback; screen reads always restricted to the foreground app window, with a reported truncation flag and scroll continuation.
- **Evidence on Vivo:** for each named Settings page, the intent opens the correct page (screenshot/dump); for an OEM page without intent, search opens it; full-screen read includes top and bottom content or says "truncated after N nodes"; shade open returns honest error.

## R. RELEASE GATES — EXACT LIST AND CURRENT STATE

State is judged only from evidence recorded in this audit. No gate is marked PASS because code "looks right".

| # | Gate | Required evidence | Current state | Evidence / reason |
|---|---|---|---|---|
| G1 | Clean source baseline | All source under version control; build from a clean checkout | **FAIL** | git has 0 tracked files and 2 commits in this workspace; the build was verified from the untracked working tree, not from a clean clone |
| G2 | Compiles (debug + release) | `./gradlew assembleDebug` and `assembleRelease` exit 0 | **PASS** | Debug exit 0 (11,709,980 B); release exit 0 with lintVital tasks excluded (2,130,679 B), section G |
| G3 | Unit tests pass | `./gradlew test` exit 0, 0 failures | **PASS** | 46 suites, 151 tests, 302 executions, 0 failures (3m53s), section G |
| G4 | Approval-policy tests pass (mandatory per standard) | Automated tests for: no send without approval; editing draft after approval rejected; expiry; replay/token reuse; changed recipient/content/attachment; ambiguous voice not approving; phrase bypass absent; double Approve → one execution; stale approval after cancel rejected; preview shows full body | **FAIL** | No such tests exist; the features they test (token, expiry, hash binding, post-approval re-check, preview fields) do not exist yet. Current code has the opposite behaviour (`autoSend` phrase bypass, no post-approval box re-check) — sections M.1/M.2 |
| G5 | Integration / UI tests pass | Instrumented or end-to-end tests of tool execution and UI | **FAIL** | None exist (JVM junit only) |
| G6 | Lint has no unresolved critical finding | `./gradlew lint` exit 0 or all errors triaged and fixed | **FAIL** | lint exit 1: 3 errors `PermissionImpliesUnsupportedChromeOsHardware` (`AndroidManifest.xml:14,15,17`), 42 warnings |
| G7 | Critical security defects closed | No open High finding from section D | **FAIL** | D1 exported `IncomingCallReceiver` spoofable SMS (`AndroidManifest.xml:174-179`, `IncomingCallReceiver.kt:39-88`) is open; D4 privacy encryption claim inaccurate; D2 backup/restore data loss open |
| G8 | Data-safety defects closed | Backup round-trip test and DB migration check pass | **FAIL** | Backup omits Room DB; restore clears chats (`Backup.kt:22`, `AppViewModel.kt:3049-3051, 3501-3513`); `fallbackToDestructiveMigration` at DB v1 (`HistoryDb.kt:105,119`); no tests |
| G9 | Device tests on target phone (Vivo Y03t, Android 14) | Install, launch, upgrade, voice, device actions, YouTube, WhatsApp, imo, TikTok, Settings, reboot behaviour | **BLOCKED** | No phone/emulator/ADB attached; every device result in this audit is UNVERIFIED/BLOCKED |
| G10 | Startup / crash / ANR smoke | 3× cold start recorded, no crash in `logcat -b crash`, no ANR | **BLOCKED** | No device; main-thread Room work is still present (section N) |
| G11 | Unsupported capabilities documented | Public known-limitations list (e.g. YouTube API OAuth prerequisites, no official imo API, WhatsApp personal send limits) | **FAIL** | Not in the repository; this audit is the first draft |
| G12 | Known-issues list present | `install-guide.md` / release notes list known issues | **FAIL** | Release notes describe fixes only; 1.19.4 notes admit "phone not tested" |
| G13 | Independent code review | Review record by someone other than the author | **FAIL** | No review recorded |
| G14 | Reproducible artifact + checksum | Release APK sha256 matches published value from same source | **FAIL (partial evidence)** | Published `aether-1.19.4-release.apk` sha256 `f3f70868…` matches in root, dist/, site; a fresh build produced a different sha256 (`437c540b…`, same size) because signing/build is not byte-reproducible; artifact metadata (package, versionCode 27, minSdk 26, targetSdk 35, debug cert) matches |
| G15 | Cryptographic honesty | `PRIVACY.md` and store listing match actual encryption and data behaviour | **FAIL** | D4: only `Prefs` is encrypted; chat, memory, logs and backups are plaintext |

**Release decision today:**

- As a **fully functional / production-qualified release**: **FAIL** (G1, G4, G5, G6, G7, G8, G11–G15 failing; G9/G10 blocked; only G2, G3 pass). Calling 1.19.4 complete would violate the no-overclaim rule.
- As the **existing sideload artifact**: **CONDITIONAL PASS** only for what was verified here — builds from source, 151 unit tests pass, APK metadata/sha256 match the published file, and the 1.19.3/1.19.4 changes are backed by unit tests and install-guide notes. Conditions: no device verification, P0 defects open, approval gateway not compliant with the new standard.
- Mandatory before any next release: G1, G4, G6, G7, G8 must pass; G9/G10 must be run on the Vivo Y03t and their logs captured; G11/G12 written; G15 fixed.

## S. UPDATED PROJECT STATE REGISTER

All rows from section I are kept unchanged. New rows cover capability statuses, the approval gateway, the 12-module gap analysis, performance measurements, break-the-limits findings and the release-gate state. Labels: VERIFIED (source + passing test or measurement; or command evidence), source VERIFIED (source reading only), TEST VERIFIED (unit tests only), BLOCKED, UNVERIFIED, CONFIRMED DEFECT, CONFIRMED GAP.

### S.1 Existing rows (preserved from section I)

| Field | Current value | Evidence | Label |
|---|---|---|---|
| Project | AETHER, personal Android assistant, `com.yasin.assistant` | Gradle, manifest | VERIFIED |
| versionName / versionCode (source & published APK) | 1.19.4 / 27 | `app/build.gradle`; aapt on APK | VERIFIED |
| compileSdk / minSdk / targetSdk | 35 / 26 / 35 | Gradle; aapt | VERIFIED |
| Toolchain | AGP 8.7.3, Kotlin 2.0.21, Compose plugin 2.0.21, KSP 2.0.21-1.0.28, Gradle 8.9, JDK 17 | Gradle files | VERIFIED |
| Build type / signing | debug = no minify; release = minify + shrink, signed with Android Debug cert `b62c9c50…` (no upload key) | Gradle, apksigner | VERIFIED |
| Source size | 95 main `.kt` / 28,733 lines; 23 test `.kt` / 151 tests | file count | VERIFIED |
| Git | branch `freebuff/c1aba8c198eee1dbd2403d79`; 0 tracked files; all work untracked | git | VERIFIED |
| Unit tests | `./gradlew test` exit 0, 302 executions (151×2), 0 failures | test XML | VERIFIED |
| Lint | `./gradlew lint` exit 1, 3 errors, 42 warnings | lint report | VERIFIED |
| Debug APK | builds, 11,709,980 B, versionCode 27 | assembleDebug, aapt | VERIFIED |
| Release APK 1.19.4 | published, 2,130,679 B, sha256 `f3f70868…f75b1`, same as dist/site copy | sha256sum | VERIFIED |
| Install / launch / Vivo workflows | not tested in this audit | no device | BLOCKED |
| Voice (ElevenLabs/Gemini/Edge/phone TTS) on device | code + JVM tests only | no device | UNVERIFIED |
| YouTube chain on device | code + JVM tests only | no device | UNVERIFIED |
| WhatsApp/imo send on device | code + JVM tests only | no device | UNVERIFIED |
| TikTok foreground check on device | code + JVM tests only | no device | UNVERIFIED |
| Backup/restore completeness | confirmed gap (Room tables not backed up; restore clears chats) | `Backup.kt`, `AppViewModel.kt` | VERIFIED defect |
| Storage encryption | only Prefs encrypted; PRIVACY.md overstates | `Prefs.kt`, `HistoryDb.kt`, `PRIVACY.md` | VERIFIED mismatch |
| IncomingCallReceiver exposure | exported with no permission; SMS path reachable from other apps | manifest + receiver | VERIFIED defect |
| Device baseline | Vivo Y03t, Android 14, 4 GB RAM, 720×1497 (from brief; not measured) | brief only | UNVERIFIED |

Note: the `Source size` row is preserved as recorded in section I; the test file count was not re-counted for this extension.

### S.2 New capability rows

| Capability | State | Build | Test | Device | External API | Completion | Evidence |
|---|---|---|---|---|---|---|---|
| TTS output | PARTIAL | VERIFIED | TEST VERIFIED (helpers only) | BLOCKED | BLOCKED | NO | K2.1 |
| STT input | IMPLEMENTED | VERIFIED | NOT VERIFIED | BLOCKED | BLOCKED | NO | K2.2 |
| Live voice session | PARTIAL (3 phases, turn-based) | VERIFIED | NOT VERIFIED | BLOCKED | BLOCKED | NO | K2.3 |
| Phone control actions | IMPLEMENTED (guarded) | VERIFIED | TEST VERIFIED (helpers) | BLOCKED | n/a | NO | K2.4 |
| YouTube search + play | IMPLEMENTED (2 paths) | VERIFIED | TEST VERIFIED (helpers) | BLOCKED | n/a | NO | K2.5 |
| YouTube comment | IMPLEMENTED (accessibility) / API route BLOCKED_PENDING_ACCESS | VERIFIED | TEST VERIFIED (helper) | BLOCKED | NOT VERIFIED | NO | K2.6 |
| YouTube subscribe | IMPLEMENTED (accessibility) / API route BLOCKED_PENDING_ACCESS | VERIFIED | TEST VERIFIED (helper) | BLOCKED | NOT VERIFIED | NO | K2.7 |
| WhatsApp send | IMPLEMENTED (accessibility; `wa.me` user-mediated fallback) | VERIFIED | TEST VERIFIED (helpers) | BLOCKED | NOT VERIFIED | NO | K2.8 |
| imo send | IMPLEMENTED (accessibility; no official API exists) | VERIFIED | TEST VERIFIED (helpers) | BLOCKED | n/a | NO | K2.9 |
| End-to-end task with verification | IMPLEMENTED (guarded) | VERIFIED | TEST VERIFIED (guards/helpers, no tool test) | BLOCKED | BLOCKED | NO | K2.10 |

### S.3 New audit findings and module states

| Field | Value | Evidence | Label |
|---|---|---|---|
| Approval engine | Boolean-only continuation; title+summary string; overlay preview truncated to 400 chars; no token, expiry, hash binding, recipient ID, single-use state | `AppViewModel.kt:96-101, 989-1024, 1063-1069`; `ConfirmBubble.kt`; `ToolExecutor.kt:81-88` | CONFIRMED GAP |
| Approval bypass via phrase | `autoSendTurn = isExplicitSend(t)` skips `ask()` for message/comment/post/dm when `autoSend=true`, including live call | `AppViewModel.kt:595,641,2439`; `ToolExecutor.kt:116-120` | CONFIRMED DEFECT (policy) |
| Post-approval draft tamper | Box verified before approval; not re-read after approval before send tap | `UniversalAutomator.kt:1104-1152` | CONFIRMED GAP |
| Duplicate-send risk | Second send tap after 3.5 s proof timeout when first tap may have sent | `UniversalAutomator.kt:1139-1160` | LIKELY RISK |
| Send success signal | Only new bubble containing first 12 chars, or tick count increase; box-empty alone is not success | `UniversalAutomator.kt:1117-1137` | source VERIFIED |
| Banking block scope | Keyword check on foreground package name only; Chrome-hosted banking not blocked | `ToolExecutor.blockedError`/`blockedWords` | source VERIFIED RISK |
| YouTube official API | Absent: no OAuth/Data API code or dependency; comment/subscribe are accessibility only | repo search; `build.gradle` | CONFIRMED GAP |
| YouTube comment/subscribe API prerequisites (research) | `commentThreads.insert` needs `youtube.force-ssl`, 50 units; `subscriptions.insert` needs `youtube`/`youtubepartner`/`youtube.force-ssl`, 50 units; default quota 100 `search.list` calls/day + 10,000 units/day; Cloud project + OAuth consent + policy compliance | official Google docs (2026-12) | VERIFIED (docs) |
| WhatsApp official API (research) | Cloud API needs business portfolio, business number, Messaging account, token, template/24 h window; `wa.me` click-to-chat documented but user taps send | official Meta/WhatsApp docs | VERIFIED (docs) |
| imo official API (research) | No official public API or documented send intent found; imo FAQ only documents delivery marks; old imo.im developer page reported dead | research | VERIFIED (no official route found) |
| Approval-policy tests | Absent | test tree | CONFIRMED GAP |
| Module 8 (Integration Adapters) | Absent as module; inline code only | section L | CONFIRMED GAP |
| Module 10 (Security & Privacy Core) | Absent as module | section L | CONFIRMED GAP |
| Modules 5, 6, 7, 9 | Partial and scattered | section L | CONFIRMED GAP |
| Release APK `classes.dex` (uncompressed) | 3,762,700 B | `unzip -l` on published APK | VERIFIED |
| Four largest compiled classes (debug) | ToolExecutor 359,315 B; UniversalAutomator 334,641 B; AppViewModel 310,879 B; SettingsScreenKt 146,652 B | class file sizes | VERIFIED (class bytes, not heap) |
| Fixed waits | 248 `delay(` sites (ToolExecutor 153, UniversalAutomator 84, AppViewModel 1, SettingsScreen 1, rest elsewhere); 10 `Thread.sleep` uses; 18 `runBlocking` | ripgrep counts | VERIFIED |
| Cold-start cost | Not measured; 14 synchronous setup calls in `AppViewModel.init` incl. blocking Room; measurement plan in section N | source reading; no device | BLOCKED |
| Runtime heap/PSS of large classes | Not measured | no device | BLOCKED |
| Release gates | 2 PASS (G2, G3), 12 FAIL (G1, G4–G8, G11–G15), 1 BLOCKED (G9), 1 BLOCKED (G10) — G1, G4–G8, G11–G15 listed in section R; overall: FAIL as production-qualified, CONDITIONAL PASS as existing sideload artifact | section R | VERIFIED (assessment) |
| Break-the-limits strongest routes | YouTube play: Data API `search.list` + `ACTION_VIEW` watch URL + `MediaSessionManager` playback state; YouTube comment/subscribe: Data API v3 with OAuth; WhatsApp: supervised accessibility + exact approval token + `wa.me` hand-over; imo: supervised accessibility + hand-over; TikTok/Settings: foreground app-window gate + official Settings intents | section Q | source/docs analysis (device UNVERIFIED) |

Waiting for Yasin's approval before any code change.
