# AETHER 1.20.6 (versionCode 46)

Base: 1.20.5 (versionCode 45). All 1.20.5 work stays (phone_task, app_playbook, scheduled_tasks,
new permissions, premium design, side animation, 244 tests).

## 1. Eyes (screen read)
- `util/ScreenEye.kt`: top bar / tab / button labels (WhatsApp, Chats, Search, Updates, Calls ...)
  are chrome and never count as a chat row name. Row names are read whole from text, content-desc
  and hint. Matching: exact, same letters (case/spacing), first token, prefix, then fuzzy; Bangla
  and English spellings compare through the Latin skeleton ("বাদশাহ এম" ~ "Badsha M").
- `UniversalAutomator.findContactAndSend`: reads every chat row while scrolling DOWN to the end,
  then scrolls back UP to the top and reads again. Never stops at the first screen. If the name
  is still not found, the honest error lists the names the eyes really saw. Search fallback only
  after the whole list was read.
- `visibleChatRows` skips the status bar / title bar area and chrome labels.

## 2. Stop / Cancel (`util/RunControl.kt`)
- One stop switch for every task. `AppViewModel.stop()` sets it, cancels the job, closes the
  approval card/bubble, stops speech, hides the side overlay, stops the task service and clears
  the queue. Nothing restarts by itself; only a new user request clears the flag.
- Every loop/step checks it: pollUntil/pollValue, findContactAndSend scroll scans, sendMessage,
  YouTube flow, callInApp, universalAction, readChat, searchInApp, control, PhoneTaskRunner.
  Label-independent: it never depends on an English button text.

## 3. Offline command engine (`core/OfflineCommands.kt`, `tools/OfflineExecutor.kt`)
Runs BEFORE the model, no internet and no API key:
flashlight on/off, volume up/down/mute/unmute/percent, brightness percent/up/down,
DND on/off, Wi-Fi / Bluetooth settings, screen lock (asks first), open installed app by name,
camera, back/home/recents, scroll up/down, notifications shade, quick settings,
alarm and timer (Bangla digits supported), time, date, battery,
call (asks first; asks who when missing), SMS draft (asks first; honest "draft, not sent"),
message in WhatsApp/imo/Telegram/Instagram/Messenger (Asks when app/target/text is missing;
sends only through the verified flow with the approval card), note and task (workspace).
Bangla, Banglish and English. Ambiguous -> ASK question, never guesses a recipient/number/message.

## 4. Saved real bugs fixed
- YouTube ads: `util/YouTubeAd.kt` + `skipAdsAndPanels` taps Skip/Skip Ad/Skip 2 ads as soon as
  it is visible, closes Sponsored/feedback panels with the nearest real X, and re-checks while
  the ad plays.
- YouTube comment: the box is cleared and the fresh comment is typed and verified in the box
  before Send; Send is tapped with all paths; the comment counts as posted only when the fresh
  text appears in the list; otherwise "comment: failed (comment was NOT posted: ...)".
- Search box missing: back/home -> reopen YouTube -> tap the search icon again (2 rounds);
  if still no box, open the YouTube search results URL directly and pick the video there.
  It no longer stops with "search box not found" on the first miss.
- "jekono kichu" / "যেকোনো কিছু লেখো": IntentRouter writes a suitable message itself
  (composeAnyMessage), the approval card shows the exact text before send, and routedSend now
  asks on the approval card first. "Sent (verified)" only with real bubble/tick proof.

## Not tested on a real phone
No device/ADB here. Real Vivo behavior of the scroll-back chat search, Bangla name matching,
Stop during a live task, YouTube ad skip/comment/search fallback, and every offline command
(including the confirmation cards) are NOT TESTED.
