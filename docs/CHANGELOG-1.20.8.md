# AETHER 1.20.8 (versionCode 48) — audit fixes on top of 1.20.7

Base: 1.20.7 (versionCode 47). No feature removed, no refactor. Audit found three real bugs in
the 1.20.7 changes; all are fixed here.

## Bugs fixed
1. **Approval wait counted as tool timeout (1.20.7 regression)**
   Every tool call has a deadline (phone_control 45 s, default 60 s ...). Many tools ask the
   user on the approval card INSIDE the tool (send_message, phone_task, app_playbook, post,
   call, ...). The card can wait up to 120 s, so the deadline fired while the card was open and
   the action was cancelled with a false "timed out".
   Fix: `AppViewModel.askConfirm` now measures approval wait time in `approvalWaitMs`; the tool
   deadline counts only active work time (`now - start - (approvalWaitMs - base)`), polling the
   work every 200 ms. Stop still cancels at once. Approval time no longer eats the deadline.

2. **Old Stop blocked scheduled tasks and background agent runs (1.20.6/1.20.7)**
   `RunControl` is a global switch. After Yasin pressed Stop, `stopped` stayed true until the
   next chat message. A scheduled task (`PlaybookWorker`) or a scheduled/background agent
   (`AppViewModel.runAgentNow`) did not call `RunControl.begin()`, so its steps aborted at once
   with "Stopped by Yasin" and screen reads returned empty.
   Fix: `PlaybookWorker.execute` and `AppViewModel.runAgentNow` call `RunControl.begin()`.
   A stopped interactive run still never resumes by itself.

3. **Stop cancellation swallowed / play flow continued after Stop (1.20.7)**
   `ToolExecutor.execute` and `OfflineExecutor.run` caught every `Exception`, which includes
   coroutine `CancellationException`, so Stop/timeout cancellation was turned into a normal
   error string. And in the watch/play flow `pollPlayProof` returning null on Stop let the flow
   continue to the next tap and wait.
   Fix: both catch blocks rethrow `CancellationException`; the watch/play flow checks
   `RunControl.isStopped()` after every proof poll, before any further tap and after the wait.

## Verified in this audit
- Manifest of 1.20.7 APK vs 1.20.6 APK: identical except versionCode/versionName (services,
  receivers, providers, permissions, queries, FGS types all unchanged).
- Permissions of 1.20.7 APK: same list as 1.20.6 (hash match).
- 1.20.5 phone_task / app_playbook / scheduled_tasks, 1.20.6 ScreenEye / RunControl / offline
  engine / YouTube / comment / "jekono kichu", old edge glow: all present, 265 tests passed.

## Not tested on a real phone
No ADB/device here. Everything phone-side is NOT TESTED: old edge glow view, ad skip taps,
blank page timeout and Stop, approval card flow with deadline, scheduled task after an old Stop,
real voice calls with the Yasin keys, offline commands, approval card name casing, and all
earlier 1.20.5/1.20.6 flows.
