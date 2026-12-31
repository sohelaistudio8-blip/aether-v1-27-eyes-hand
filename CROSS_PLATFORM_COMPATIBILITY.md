# Cross-Platform Compatibility (honest)
| Feature | Android | iOS | Web/PWA |
|---|---|---|---|
| Native app | SUPPORTED (Kotlin, minSdk26 target35, UNVERIFIED build here) | NOT IMPLEMENTED (needs Swift/SwiftUI + macOS/Xcode, BLOCKED) | NOT IMPLEMENTED |
| Phone control (Accessibility) | PARTIALLY SUPPORTED (Android-only API) | UNSUPPORTED (Apple prohibits) | UNSUPPORTED |
| Live voice | PARTIALLY SUPPORTED (Gemini Live relay) | NOT IMPLEMENTED (AVAudioSession design needed) | PARTIALLY (WebRTC/mic permission, not built) |
| Backend token/relay | SUPPORTED | SUPPORTED via same Worker API | SUPPORTED via same Worker API |
| Voice TTS server | NOT WIRED into app | API usable | API usable |
Shared core recommendation: keep Worker API + voice-server API as platform-neutral boundary; Android native stays; iOS = SwiftUI client of same APIs with App Intents/Shortcuts (no phone control); Web = PWA client of same APIs. No iOS/Web code claimed.
