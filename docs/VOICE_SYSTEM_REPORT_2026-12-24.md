# AETHER 1.19.7 (versionCode 30) — voice repair report (2026-12-24)

Ground truth: real Vivo Y03t (Android 14) live-call log from v1.19.6, 2026-12-24 10:20.
Everything below is code + JVM/mock unit tests + build. **No phone test was possible here.**

## P1 voice / live call
1. Silence never detected (`VoiceVad.kt` fixed threshold 700 vs phone ambient floor 893-1481):
   adaptive noise floor `max(base, floor*1.8+250)`, hysteresis hold factor 0.65, floor frozen during
   speech, initial seed capped at 1200. Recorder logs `level`, `noiseFloor`, `speechThreshold`,
   `inSpeech` on every 500 ms buffer line and in `recorder_stop`. MAX_RECORD_MS with speech returns
   OK and delivers the WAV.
2. Audio mode ownership (`VoicePlayer.kt`): during `VoiceAudioSession.isCallActive` playback uses
   USAGE_VOICE_COMMUNICATION and keeps/restores MODE_IN_COMMUNICATION. Focus is per generation;
   stale `finish()` cannot release a newer playback's focus; `stop()` abandons focus and restores
   call mode; cache files are unique per playback (`aether_tts_<gen>_<nanos>.mp3/wav`);
   `isPlaying`/generation/focus are guarded by one lock.
3. Live round restart: `onLiveAudio(null)` now has a retry limit (2) then ERROR with Bangla retry
   UI; repeated NO_SPEECH/CANCELLED rounds stop after 3 and show ERROR. `pauseForSpeech` timeout
   600 -> 2500 ms. `ensureLiveAudio()` checks snapshot + `isCallActive` before every round.
   `VoicePolicy.sourceOrder(callMode)` returns MIC>VOICE_COMMUNICATION in call mode and MIC only
   outside call mode. `VoicePipeline.mustRestartListening` is now used by `advanceSpeech`.
4. `VoiceRecorder` creates a new session id on every `start()`.
5. Expected cancel/silence (`CANCELLED`, `NO_SPEECH`, `MIC_BUSY`, ...) no longer updates
   `voiceLastError` or `voiceLastErrorCode`.

## P2 accessibility / manifest
6. Removed `startForeground()` from `AssistantAccessibilityService.onCreate` and the manifest
   `foregroundServiceType="specialUse"` for that service; lifecycle and failures log to `AETHER_ACC`;
   readiness retries through `AccessibilityReadiness` (5 bounded probes, logged).
7. `accessibility_service_config.xml` has `android:canTakeScreenshot="true"`.
8. Manifest: BOOT_COMPLETED receiver (`BootReceiver`) re-arms reminders, daily report, client
   follow-ups and workflows; WakeService foreground type `microphone`; `<queries>` for DIAL,
   SENDTO (sms/smsto/mailto), IMAGE_CAPTURE; `MessageListenerService` uses its own label;
   microphone/camera `<uses-feature>`; IncomingCallReceiver `exported=false`. No
   SCHEDULE_EXACT_ALARM was present.
9. `proguard-rules.pro` keeps SourceFile/LineNumberTable/Signature/InnerClasses/EnclosingMethod and
   Room classes. `app/build.gradle` has a lint block; full release build ran lintVitalRelease and
   passed.

## P3 security / threading / code (done)
10. Approval bypass removed (`isExplicitSend` no longer used, ToolExecutor `ask()` never skips).
    Approval is one-time, SHA-256 bound to tool+args+summary, expires after 120 s, re-checked and
    consumed in `runTool`; ConfirmBubble shows the full preview (no 400-char cut); ToolExecutor
    summary now includes recipient, app, account, full message and attachments.
11. `runBlocking` removed from `AppViewModel`; Room chat/lesson work now runs on
    `Dispatchers.IO` with UI updates on Main. `apiMessages` accesses go through synchronized
    helpers; `recentHistory` is synchronized. AutoReplyHandler uses an owned IO scope and logs
    failures without swallowing `CancellationException`. `findEditable()` no longer falls back to
    the first editable field; `submitTyped()` recognises common Bangla/English labels.
    `lastEventAt` removed; `allNodes()` cache is a single volatile holder.
    `fallbackToDestructiveMigration()` removed from HistoryDb and MemoryEntity.
    `install-guide.md`, `STORE_LISTING.md` updated; WRITE_SETTINGS documented.

## P3 not fixed / limitations
- Backup/restore still does not export the Room history tables (`chats`, `chat_msgs`,
  `agent_tasks`, `lessons`); only JSON files/preferences are backed up.
- Most of the ~228 empty/silent catch blocks were not changed (only AutoReplyHandler and the
  modified voice/accessibility paths log real errors). CancellationException swallowing is still
  possible in other legacy catch blocks.
- `open/call/alarm` "verified" claim heuristics in `Claims.kt` were not rewritten beyond existing
  Guards; `verifiedTags` still treats `(verified` as send verification.
- `VoiceRecognition` path was not changed.
- Thread.sleep remains in accessibility `readScreen/waitFor/click` helpers (they are called from
  IO/tool threads and main in some UI flows).
- Room `openHelper` still uses default callbacks; no destructive migration now, so a future schema
  change needs a real Migration.

## Tests / build (JVM only)
- `./gradlew testDebugUnitTest --max-workers=1 --no-daemon`: exit 0, 204 tests, 0 failed/errors/skipped
  (before: 192 tests; new `VoiceFixes1197Test.kt` adds 12 focused tests).
- `./gradlew assembleDebug --max-workers=1 --no-daemon`: exit 0.
- `./gradlew assembleRelease --max-workers=1 --no-daemon`: exit 0 (no lint tasks skipped).
- All tests are JVM/mock; none prove on-device behaviour. On-device items remain NOT TESTED.
