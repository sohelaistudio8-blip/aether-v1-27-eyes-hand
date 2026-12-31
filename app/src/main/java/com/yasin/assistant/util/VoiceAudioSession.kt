package com.yasin.assistant.util

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.util.Log

/**
 * 1.19.5: audio session for the live call (communication mode, speaker route, restore on stop)
 * and a one-shot audio focus probe for the voice diagnostic screen.
 *
 * 1.19.7: exposes [isCallActive] so [com.yasin.assistant.net.VoicePlayer] never resets the audio
 * mode to MODE_NORMAL while a live call owns MODE_IN_COMMUNICATION. The phone log showed
 * live_stop audio=mode=NORMAL because TTS playback stole call mode.
 */
object VoiceAudioSession {
    private const val TAG = "AETHER_AUDIO"

    @Volatile
    var isCallActive: Boolean = false
        private set

    data class Snapshot(
        val active: Boolean = false,
        val previousMode: Int = -1,
        val previousSpeaker: Boolean = false,
        val previousMicMute: Boolean = false
    )

    private fun am(context: Context): AudioManager? = try {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    } catch (e: Exception) { null }

    fun hasHeadset(m: AudioManager): Boolean = try {
        m.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }
    } catch (e: Exception) { false }

    /** Enter call mode: MODE_IN_COMMUNICATION + speaker route when no headset is connected. */
    fun beginCall(context: Context): Snapshot {
        val m = am(context) ?: return Snapshot()
        return try {
            val prevMode = m.mode
            val prevSpeaker = m.isSpeakerphoneOn
            val prevMute = m.isMicrophoneMute
            m.mode = AudioManager.MODE_IN_COMMUNICATION
            if (!hasHeadset(m)) m.isSpeakerphoneOn = true
            try { m.isMicrophoneMute = false } catch (e: Exception) {}
            isCallActive = true
            Snapshot(true, prevMode, prevSpeaker, prevMute)
        } catch (e: Exception) {
            Log.w(TAG, "beginCall failed: ${e.javaClass.simpleName}: ${e.message}")
            Snapshot()
        }
    }

    /** Restore the audio state captured by [beginCall]. Safe to call twice. */
    fun endCall(context: Context, snap: Snapshot) {
        isCallActive = false
        if (!snap.active) return
        val m = am(context) ?: return
        try { m.mode = if (snap.previousMode >= 0) snap.previousMode else AudioManager.MODE_NORMAL } catch (e: Exception) {
            Log.w(TAG, "endCall mode restore failed: ${e.javaClass.simpleName}")
        }
        try { m.isSpeakerphoneOn = snap.previousSpeaker } catch (e: Exception) {}
        try { m.isMicrophoneMute = snap.previousMicMute } catch (e: Exception) {}
    }

    /** 1.24.0: call-screen speaker button. Returns the real speakerphone state afterwards. */
    fun setSpeaker(context: Context, on: Boolean): Boolean {
        val m = am(context) ?: return false
        return try {
            if (isCallActive) m.isSpeakerphoneOn = on
            m.isSpeakerphoneOn
        } catch (e: Exception) {
            Log.w(TAG, "setSpeaker failed: ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }

    /** 1.24.0: call-screen mute button (system mic mute during the call; restored by [endCall]). */
    fun setMicMute(context: Context, mute: Boolean): Boolean {
        val m = am(context) ?: return false
        return try {
            if (isCallActive) m.isMicrophoneMute = mute
            m.isMicrophoneMute
        } catch (e: Exception) {
            Log.w(TAG, "setMicMute failed: ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }

    /**
     * 1.19.7: keep / restore call audio mode after TTS playback. Called by VoicePlayer when its
     * playback finishes or is stopped while a live call is active.
     */
    fun restoreCallMode(context: Context) {
        if (!isCallActive) return
        val m = am(context) ?: return
        try {
            if (m.mode != AudioManager.MODE_IN_COMMUNICATION) m.mode = AudioManager.MODE_IN_COMMUNICATION
        } catch (e: Exception) {
            Log.w(TAG, "restoreCallMode failed: ${e.javaClass.simpleName}")
        }
    }

    fun statusLine(context: Context): String {
        val m = am(context) ?: return "AudioManager unavailable"
        return try {
            val mode = when (m.mode) {
                AudioManager.MODE_NORMAL -> "NORMAL"
                AudioManager.MODE_IN_COMMUNICATION -> "IN_COMMUNICATION"
                AudioManager.MODE_IN_CALL -> "IN_CALL"
                AudioManager.MODE_RINGTONE -> "RINGTONE"
                else -> "MODE_${m.mode}"
            }
            "mode=$mode speaker=${m.isSpeakerphoneOn} headset=${hasHeadset(m)} micMute=${m.isMicrophoneMute} callActive=$isCallActive"
        } catch (e: Exception) {
            "status error: ${e.javaClass.simpleName}"
        }
    }

    /** Diagnostic only: request and abandon transient speech focus once and return the real result. */
    fun probeFocus(context: Context): Pair<Int, String> {
        val m = am(context) ?: return 0 to "no AudioManager"
        return try {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener { }
                .build()
            val r = m.requestAudioFocus(req)
            try { m.abandonAudioFocusRequest(req) } catch (e: Exception) {}
            val name = when (r) {
                AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> "AUDIOFOCUS_REQUEST_GRANTED"
                AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> "AUDIOFOCUS_REQUEST_DELAYED"
                AudioManager.AUDIOFOCUS_REQUEST_FAILED -> "AUDIOFOCUS_REQUEST_FAILED"
                else -> "FOCUS_$r"
            }
            r to name
        } catch (e: Exception) {
            0 to "error: ${e.javaClass.simpleName}: ${(e.message ?: "").take(80)}"
        }
    }
}
