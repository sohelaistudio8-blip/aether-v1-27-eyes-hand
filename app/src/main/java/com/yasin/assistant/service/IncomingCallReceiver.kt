package com.yasin.assistant.service

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.speech.tts.TextToSpeech
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import com.yasin.assistant.data.CallStore
import com.yasin.assistant.data.Prefs
import com.yasin.assistant.ui.Languages
import com.yasin.assistant.ui.Texts
import java.util.Locale

/**
 * Honest incoming-call helper. Android does not let any app speak into the call audio,
 * so AETHER can never answer or talk for Yasin inside a call. It can only:
 *  - read out who is calling (phone state + call log permissions, and Contacts for the name),
 *  - send an automatic "I'll call you back" SMS after a missed call (off by default),
 *  - save a short call note (missed call / call ended).
 * This depends on the phone delivering PHONE_STATE broadcasts to the app; some OEM
 * battery savers delay or block background receivers.
 */
class IncomingCallReceiver : BroadcastReceiver() {

    companion object {
        @Volatile private var lastState: String = ""
        @Volatile private var sawOffhook: Boolean = false
        @Volatile private var lastNumber: String = ""
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != TelephonyManager.ACTION_PHONE_STATE_CHANGED && action != "android.intent.action.PHONE_STATE") return
        val prefs = try { Prefs(context) } catch (e: Exception) { return }
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        @Suppress("DEPRECATION")
        val num = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER).orEmpty()
        if (num.isNotBlank()) lastNumber = num
        when (state) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                sawOffhook = false
                lastState = "RINGING"
                if (!prefs.announceCaller) return
                if (context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return
                val who = resolveName(context, lastNumber)
                val bn = Texts.resolve(prefs.language) == "bn"
                val line = if (who.isNotBlank()) {
                    if (bn) "$who থেকে কল আসছে" else "Incoming call from $who"
                } else {
                    if (bn) "অজানা নম্বর থেকে কল আসছে" else "Incoming call from an unknown number"
                }
                CallAnnouncer.speak(context, line, prefs.language)
            }
            TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                sawOffhook = true
                lastState = "OFFHOOK"
            }
            TelephonyManager.EXTRA_STATE_IDLE -> {
                val missed = lastState == "RINGING" && !sawOffhook
                val wasCall = lastState == "RINGING" || lastState == "OFFHOOK"
                val number = lastNumber
                if (wasCall && number.isNotBlank()) {
                    val who = resolveName(context, number)
                    try {
                        CallStore(context).add(who.ifBlank { number }, number, if (missed) "Missed call" else "Call ended")
                    } catch (e: Exception) {
                        // ignore storage errors
                    }
                    if (missed && prefs.missedCallSms) {
                        val text = prefs.missedCallSmsText.ifBlank { "I'll call you back." }
                        try {
                            if (context.checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
                                val sms: SmsManager? = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java) else @Suppress("DEPRECATION") SmsManager.getDefault()
                                sms?.sendTextMessage(number, null, text, null, null)
                            }
                        } catch (e: Exception) {
                            // ignore SMS errors
                        }
                    }
                }
                lastState = "IDLE"
                sawOffhook = false
                lastNumber = ""
            }
            else -> {}
        }
    }

    private fun resolveName(context: Context, number: String): String {
        if (number.isBlank()) return ""
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return ""
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0).orEmpty() else ""
            } ?: ""
        } catch (e: Exception) {
            ""
        }
    }
}

/**
 * Speaks a short line once with AETHER's online voice (ElevenLabs or Gemini TTS).
 * The phone's built-in TTS is never used in 1.10.
 */
object CallAnnouncer {
    fun speak(context: Context, text: String, lang: String) {
        try {
            stop()
            val app = context.applicationContext
            val prefs = Prefs(app)
            val resolved = Texts.resolve(lang)
            // 1.15: same key rules and same fallback chain as chat and the live call.
            val elevenKey = com.yasin.assistant.util.VoiceKeys.pickEleven(prefs.voiceKey, prefs.keyFor("elevenlabs"))
            val geminiKey = com.yasin.assistant.util.VoiceKeys.pickGemini(prefs.keyFor("gemini"), prefs.voiceKey)
            if (elevenKey.isBlank() && geminiKey.isBlank()) return
            Thread {
                try {
                    val out = com.yasin.assistant.net.VoiceEngine.synthChain(
                        prefs.voiceProvider == "gemini", elevenKey, geminiKey, prefs.voiceId, text, resolved,
                        prefs.voiceGender, prefs.voiceSpeed, prefs.geminiVoice
                    )
                    val bytes = out.bytes ?: return@Thread
                    if (out.engine.isBlank()) return@Thread
                    // One shared player for the whole app (chat, call, self-test, caller announce).
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        try { com.yasin.assistant.net.VoicePlayer.play(app, bytes, out.engine) { } } catch (e: Exception) {}
                    }
                } catch (e: Exception) {
                    stop()
                }
            }.start()
        } catch (e: Exception) {
            stop()
        }
    }

    fun stop() {
        try { com.yasin.assistant.net.VoicePlayer.stop() } catch (e: Exception) {}
    }
}
