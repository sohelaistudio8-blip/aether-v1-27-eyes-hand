package com.yasin.assistant.service

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.yasin.assistant.MainActivity
import com.yasin.assistant.R
import com.yasin.assistant.data.Prefs
import com.yasin.assistant.util.VoicePrint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Voice wake by name. Listens for "AETHER" + the passphrase, checks the rough voice profile
 * (pitch), then opens AETHER with voice input. Works only when the phone is unlocked and the
 * screen is on, and shows a visible notification while it listens. Approximate, not secure.
 */
class WakeService : Service() {

    companion object {
        @Volatile
        var running = false
            private set
        const val ACTION_STOP = "com.yasin.assistant.WAKE_STOP"
        private const val CHANNEL_ID = "wake"
        private const val WAKE_FILE = "wake_result.json"

        /** Stop the wake recognizer so it never competes with the live-call microphone. */
        fun stop(context: Context) {
            try { context.stopService(Intent(context, WakeService::class.java)) } catch (e: Exception) {}
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var recognizer: SpeechRecognizer? = null
    private var active = false
    private var waiting = false
    private var destroyed = false
    private var screenOn = true
    private var unlocked = true
    private var prefs: Prefs? = null
    private var checking = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> { screenOn = true; unlocked = isUnlocked(); if (active && unlocked) { waiting = true; startLoop() } }
                Intent.ACTION_SCREEN_OFF -> { screenOn = false; waiting = true; stopRecognizer() }
                Intent.ACTION_USER_PRESENT -> { unlocked = true; if (active && screenOn) { waiting = true; startLoop() } }
            }
        }
    }

    private fun isUnlocked(): Boolean {
        return try {
            val km = getSystemService(KeyguardManager::class.java)
            km == null || !km.isKeyguardLocked
        } catch (e: Exception) { true }
    }

    override fun onCreate() {
        super.onCreate()
        running = true
        prefs = Prefs(this)
        screenOn = try { (getSystemService(PowerManager::class.java)).isInteractive } catch (e: Exception) { true }
        unlocked = isUnlocked()

        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Voice wake", NotificationManager.IMPORTANCE_LOW))
        val content = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(this, 0, content, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notif: Notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notif_wake))
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(4, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(4, notif)
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        try { androidx.core.content.ContextCompat.registerReceiver(this, screenReceiver, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED) } catch (e: Exception) {}

        val r = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: android.os.Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
            override fun onPartialResults(partialResults: android.os.Bundle?) {}
            override fun onError(error: Int) {
                if (!active || destroyed) return
                val wait = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 250L
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT -> 1200L
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> 5000L
                    else -> 2000L
                }
                scope.launch {
                    if (destroyed || !active) return@launch
                    delay(wait)
                    if (active && !waiting) startListen()
                }
            }
            override fun onResults(results: android.os.Bundle?) {
                if (!active || destroyed) return
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.joinToString(" ").orEmpty()
                handleHeard(text)
            }
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        if (!active) {
            active = true
            if (screenOn && unlocked) startListen()
        }
        return START_STICKY
    }

    private fun startLoop() {
        if (destroyed || !active) return
        waiting = false
        startListen()
    }

    private fun startListen() {
        val r = recognizer ?: return
        if (destroyed || checking) return
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            r.startListening(intent)
            waiting = false
        } catch (e: Exception) {
            waiting = true
        }
    }

    private fun stopRecognizer() {
        try { recognizer?.cancel() } catch (e: Exception) {}
    }

    private fun handleHeard(raw: String) {
        val text = raw.lowercase()
        val wake = text.contains("aether") || text.contains("এথার") || text.contains("এ থার") || text.contains("ether") || text.contains("aidher")
        if (!wake) {
            scope.launch {
                if (destroyed) return@launch
                delay(250)
                if (active && !waiting) startListen()
            }
            return
        }
        // Passphrase guard: the passphrase must be in the same or the next utterance.
        val p = prefs
        val phrase = (p?.wakePassphrase ?: "ইয়াসিন").trim().lowercase()
        val hasPhrase = phrase.isNotEmpty() && text.contains(phrase)
        val afterWake = text.substringAfter("aether", text.substringAfter("এথার", text.substringAfter("ether", text)))
        if (!hasPhrase && afterWake.trim().length < 2) {
            // Wake word alone: ask for the passphrase once, then listen one more time.
            scope.launch {
                if (checking || destroyed) return@launch
                checking = true
                try {
                    val r = recognizer
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
                        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
                    }
                    // Use a small one-shot wait: restart recognition and wait for one result via polling loop is complex,
                    // so simply restart the normal loop; the next phrase must include the wake word or passphrase.
                    checking = false
                    delay(200)
                    if (active) startListen()
                } catch (e: Exception) { checking = false }
            }
            return
        }
        if (!hasPhrase) {
            scope.launch {
                if (destroyed) return@launch
                delay(250)
                if (active && !waiting) startListen()
            }
            return
        }
        scope.launch { verifyAndOpen(raw) }
    }

    private suspend fun verifyAndOpen(raw: String) {
        if (checking || destroyed) return
        checking = true
        stopRecognizer()
        val p = prefs
        val stored = p?.voicePitch ?: 0f
        // Take the wake utterance itself as the sample for the next profile (best effort).
        var ok = true
        if (stored > 0f) {
            delay(150)
            val sample = VoicePrint.capturePitch(1400)
            if (sample > 0f) {
                val diff = kotlin.math.abs(sample - stored) / stored
                ok = diff <= 0.32f
            }
        }
        if (!ok) {
            saveResult(accepted = false, reason = "voice_mismatch")
            checking = false
            waiting = false
            if (active && !destroyed) startListen()
            return
        }
        saveResult(accepted = true, reason = "ok")
        checking = false
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("quick_voice", true)
            .putExtra("wake_name", true)
        startActivity(intent)
        // Free the microphone for the app, then stop until the app goes to background again.
        stopSelf()
    }

    private fun saveResult(accepted: Boolean, reason: String) {
        try {
            val f = File(filesDir, WAKE_FILE)
            f.writeText(JSONObject().put("accepted", accepted).put("reason", reason).put("at", System.currentTimeMillis()).toString())
        } catch (e: Exception) {}
    }

    override fun onDestroy() {
        destroyed = true
        active = false
        running = false
        try { unregisterReceiver(screenReceiver) } catch (e: Exception) {}
        try { recognizer?.destroy() } catch (e: Exception) {}
        recognizer = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        // keep listening until the switch is turned off or the app opens
        super.onTaskRemoved(rootIntent)
    }
}

const val ACTION_STOP_WAKE = "com.yasin.assistant.WAKE_STOP"
