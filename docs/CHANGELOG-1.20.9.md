# AETHER 1.20.9 (versionCode 49)

ভিত্তি: 1.20.8 (vc48)। 1.20.8-এর সব কিছু অটুট; animation-এ হাত দেওয়া হয়নি, কোনো ফিচার মুছা হয়নি।

## YouTube কমেন্ট/লাইক ফিক্স
- **ওয়াচ পেজে স্ক্রল নিষিদ্ধ**: কমেন্ট খুঁজতে আর `swipe(true)` করা হয় না; কমেন্ট প্রিভিউ বার/বাটন সরাসরি চোখে খুঁজে tap করা হয়, শিট না খুললে অল্প অপেক্ষা করে আবার দেখা হয়, কয়েকবার না হলে সৎ এরর। ব্লাইন্ড coordinate tap (0.5, 0.78) বাদ।
- **টার্গেট যাচাই**: প্রতিটি tap/type/like/comment/play-এর আগে `ensureTarget(step)` — watch পেজের শিরোনাম Bangla/Banglish মিলিয়ে (`YouTubeGuard`) যাচাই; সংখ্যা অবশ্যই মিলতে হবে। না মিললে বা Shorts প্লেয়ারে থাকলে কিছুই tap করা হয় না; Back দিয়ে ফিরে আসে, দরকারে search URL দিয়ে আবার ঠিক ভিডিও খোলে, বারবার না মিললে সৎ ব্যর্থতা।
- **Shorts/Reels গার্ড**: উপরের `Shorts`/`শর্টস` লেবেল বা reel/shorts player id দেখলে কোনো কমেন্ট/লাইক নয়; Back করে টার্গেট ভিডিওতে ফেরে।
- **ভুল শিরোনাম নয়**: `YouTubeGuard.parseAsk` সরাসরি ইউজারের কথা থেকে হুবহু শিরোনাম নেয় (e.g. "Duniya Takar Golam 62"), মডেলকে ঘুরিয়ে না; search results-এ শুধু সবচেয়ে ভালো মিল (`bestTitleIndex`, Bangla↔Banglish) খোলে; প্রথম/random result বা blind tap বাদ। `queryCandidates` আর "song" suffix/২-শব্দের কাটছাঁট বানায় না।
- **কমেন্টের লেখা**: "খুব সুন্দর পর্ব"/generic বাক্য বদলে ভিডিওর শিরোনাম ধরে স্বাভাবিক বাংলা কমেন্ট (`YouTubeGuard.resolveComment`); ইউজার/মডেলের আসল বাক্য থাকলে সেটাই থাকে। প্রম্পটেও 1.20.9 নিয়ম যোগ।
- **Send ও যাচাই**: শুধু visible+enabled Send/Post বাটন (disabled/invisible নয়), keyboard ঢেকে দিলে IME send; তারপর বক্স খালি + কমেন্ট লিস্টে লেখা (বা "Just now") যাচাই; না হলে "comment: failed (comment was NOT posted: ...)"।
- **লাইক**: শুধু এই ভিডিওর আসল Like বাটন (Shorts/coordinate নয়), তারপর Liked অবস্থা যাচাই; না হলে সৎ failed লাইন।
- **সময়**: `phone_control` deadline 45s → 90s; per-step `FlowPolicy` timeout ও `ensureTarget` bounded; 1.20.8-এর approval-time বাদ হিসাব অটুট; Stop আগের মতোই সঙ্গে সঙ্গে কাজ করে, প্রতিটি loop-এ Stop চেক।

## অ্যাক্সেসিবিলিটি
- enabled list=false হলে (enabledByManager=false) আর অপেক্ষা করে না (`Checks.ensureAccessibility`); stale secure setting ১৫ সেকেন্ড ব্লক করে না।
- সেবা বন্ধ থাকলে সোজা বাংলা: "অ্যাক্সেসিবিলিটি বন্ধ আছে। সেটিংস > অ্যাক্সেসিবিলিটি > AETHER চালু করো, তারপর আবার বলো।" + `ACTION_ACCESSIBILITY_SETTINGS` ইনটেন্ট ও blocker card-এর "চালু করুন" বাটন আগের মতোই।
- একটাই `AssistantAccessibilityService` (রিনেম/আলাদা সার্ভিস নয়); manifest/config অপরিবর্তিত।
