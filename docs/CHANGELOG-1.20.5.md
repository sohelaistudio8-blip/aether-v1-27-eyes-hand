# AETHER 1.20.5 (versionCode 45)

Base: 1.20.1 (versionCode 39). All 1.20.1 fixes and earlier features stay (voice call, barge-in,
accessibility, device_control, workspace, 4 agents, UniversalAutomator robustType/clearField,
SendControl, YouTubeSearch, IntentRouter, VoicePolicy localTtsBackup=false).

## Permissions (real gap in 1.20.1 APK)
Added to AndroidManifest: FLASHLIGHT, SCHEDULE_EXACT_ALARM, ACCESS_WIFI_STATE, CHANGE_WIFI_STATE,
BLUETOOTH_CONNECT, PACKAGE_USAGE_STATS, WRITE_CONTACTS, READ_SMS, READ_MEDIA_IMAGES,
READ_MEDIA_VIDEO, READ_MEDIA_AUDIO, READ_EXTERNAL_STORAGE (maxSdk 32), MANAGE_EXTERNAL_STORAGE,
WRITE_EXTERNAL_STORAGE (maxSdk 29), and the PlaybookAlarmReceiver receiver.
(ACCESS_NOTIFICATION_POLICY was already present in 1.20.1.)

## New tools
- `phone_task`: steps separated by `;` or newline (max 30). Actions: open, wait, tap, field
  (`field:Label=value`), type, scroll, back, home, recents, read, tap_xy, long_press, search,
  swipe_left, swipe_right, enter. A `;` inside typed text is kept. Sensitive taps ask Yasin
  first. Password/PIN/OTP/card fields are refused. Banking/payment apps stay blocked.
- `app_playbook`: kinds message, call, youtube_upload, youtube_schedule, youtube_comment,
  youtube_reply. message and call use the verified 1.20.1 flows (contact header check, exact
  text, SendControl send button, bubble/tick check, honest NOT CONFIRMED). Comment and reply use
  the verified YouTube comment flow. Upload/schedule are step plans that stop at the real file
  picker: Yasin picks the video himself. The schedule plan has exactly ONE `tap:Schedule`, and
  the confirmation card is tied to that single final sensitive step. Optional `delay_minutes`
  schedules the same playbook.
- `scheduled_tasks`: action schedule / list / cancel. WorkManager one-time work (initial delay)
  + AlarmManager (setExactAndAllowWhileIdle when allowed, else setAndAllowWhileIdle) both end
  in the same unique work. claim() runs when work starts; done is written only after the real
  result. cancel() cancels BOTH the WorkManager work and the AlarmManager PendingIntent.
  Start notification "AETHER scheduled কাজ শুরু", final sensitive step ConfirmBubble with a
  2-minute limit (no answer = not done, never auto-approve), final notification "কাজ শেষ ✅"
  only for a verified result, else "কাজ আটকেছে". Work is pruned after 24 hours.

## 1.20.5 premium design (ui/Theme.kt, no blur)
AetherShapes (8–36dp), AetherTypography (bold headline, clear body/label), glass tokens,
PremiumCard (glass gradient + hairline border), GradientButton (press-scale feedback),
aetherEntrance (fade + rise). AppTheme wires shapes and typography; home uses entrance and
glass quick cards. No blur, one short tween per element: light on Vivo Y03t (4GB RAM).

## Phone-control side animation (EdgeGlowService)
Rotating glowing right edge, breathing side orb, pulse ring, orbiting dot, tap ripple, bouncing
working dots, and a bottom step pill with the live status text (AppViewModel.statusLine).
The orb is a small touchable window: a tap stops ONLY the animation; the task keeps running.
All other windows are not touchable. Runs only while a task runs, ~30 fps, reused paints/shaders.

## Fixes against the other AI's source file (checked in this build)
1. youtube_schedule: single Schedule tap; confirmation only at the final sensitive step.
2. youtube_comment: uses the verified 1.20.1 comment/Send flow (not a generic label plan).
3. claim(): done is set only after the result; stale running work can retry (up to 3 attempts).
4. cancel(): cancels the AlarmManager PendingIntent too.
5. ClientFollowupReceiver stays its own top-level class in DailyReportReceiver.kt (manifest matches).
6. User text is never run through a separator cleaner: playbook steps are structured objects,
   so `;` in a message stays unchanged.

## Not tested on a real phone
See the build report. No device/ADB here: real Vivo behavior of phone_task, playbooks, scheduled
tasks, ConfirmBubble 2-minute timeout, side animation and orb tap, and the new permissions being
granted on the phone are NOT TESTED.
