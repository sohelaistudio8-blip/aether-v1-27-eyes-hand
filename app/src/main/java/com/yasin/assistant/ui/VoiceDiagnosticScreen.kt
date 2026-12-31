package com.yasin.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yasin.assistant.AppViewModel
import com.yasin.assistant.util.VoiceDiagCheck
import com.yasin.assistant.util.VoiceDiagnostics
import com.yasin.assistant.util.VoicePolicy

/**
 * 1.19.6: Voice Diagnostic Screen.
 * - Every label and status is ALWAYS Bangla first, English second (owner rule), whatever the app
 *   language setting is.
 * - On-device rows start as NOT TESTED and only change when the owner runs them on the phone.
 * - Code-test rows use mock data and say so. A mock PASS is never shown as a device PASS.
 * - Shows the real Voice log with timestamp, session id, step, code, buffer bytes, RMS and callback.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceDiagnosticScreen(vm: AppViewModel, onClose: () -> Unit) {
    val mock = remember { VoiceDiagnostics.mockChecks() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "ভয়েস ডায়াগনস্টিক\nVoice diagnostics",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onClose) { Text("বন্ধ\nClose") }
                }
                Text(
                    "ফোনে চালানোর আগে অন-ডিভাইস পরীক্ষা NOT TESTED / পরীক্ষা হয়নি থাকে। কোড-টেস্ট মক ডেটা ব্যবহার করে, সেটা কখনো ডিভাইস PASS নয়। মাইক সত্যিই কাজ করছে তখনই প্রমাণ হয় যখন লগে আসল PCM bytes per second আর RMS আসে।\n" +
                        "On-device tests stay NOT TESTED until you run them on this phone. Code tests use mock data and are never a device PASS. The microphone is proven only when the log shows real PCM bytes per second and RMS.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(enabled = !vm.voiceDiagRunning, onClick = { vm.runVoiceDiagnostics() }) {
                        Text(
                            if (vm.voiceDiagRunning) "ফোনে চলছে…\nRunning on this phone…"
                            else "ফোনে পরীক্ষা চালান\nRun on-device checks"
                        )
                    }
                    TextButton(enabled = vm.ttsTestResult != "running", onClick = { vm.runTtsSelfTest() }) {
                        Text("গলার ভয়েস পরীক্ষা\nVoice self-test")
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "শেষ সমস্যা / Last error: " + vm.voiceLastStep.ifBlank { "-" } +
                        " | code=" + vm.voiceLastErrorCode.ifBlank { "NONE" } +
                        " | rms=" + String.format(java.util.Locale.US, "%.1f", vm.voiceLastRms) +
                        (if (vm.voiceLastError.isNotBlank()) "\n" + vm.voiceLastError.take(220) else ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (vm.voiceLastError.isNotBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
                // 1.26.0 section 9: live voice engine diagnostics (never shows keys or raw audio).
                Spacer(Modifier.height(6.dp))
                val d = vm.liveVoiceDiag
                Text(
                    "ভয়েস ইঞ্জিন ডায়াগনস্টিক (১.২৬.০) / Voice engine diagnostics (1.26.0)\n" +
                        "state=" + vm.liveEngineState.name + (if (vm.liveEngineLabel.isNotBlank()) " · " + vm.liveEngineLabel else "") + "\n" +
                        "provider=" + d.activeProvider.ifBlank { "-" } + " · model=" + d.activeModel.ifBlank { "-" } + "\n" +
                        "connection=" + d.connection + " · mic=" + d.microphone + " · playback=" + d.playback + "\n" +
                        "last OK=" + d.lastSuccessfulResponse.ifBlank { "-" } + "\n" +
                        "error=" + d.errorCode.ifBlank { "-" } + " · failover=" + d.failover.ifBlank { "-" } +
                        " · reconnect tries=" + d.reconnectAttempts + "\n" +
                        "quota=" + d.quotaError.ifBlank { "-" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "অন-ডিভাইস পরীক্ষা (এই ফোন)\nOn-device checks (this phone)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    val deviceChecks = vm.voiceDiagChecks.ifEmpty { VoiceDiagnostics.initialDeviceChecks() }
                    deviceChecks.forEach { c -> DiagRow(c) }

                    Spacer(Modifier.height(6.dp))
                    Text(
                        "কোড-টেস্ট (JVM, মক অডিও — ডিভাইস প্রমাণ নয়)\nCode tests (JVM, mock audio — NOT device proof)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    mock.forEach { c -> DiagRow(c) }

                    Spacer(Modifier.height(6.dp))
                    Text(
                        "গলার নমুনা (নতুন ন্যাচারাল বাংলা নারী ভয়েস যোগ করার আগে)\nVoice audition (before adding a natural Bengali female voice)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { vm.auditionVoice("elevenlabs") }) { Text("ElevenLabs Swati S") }
                        TextButton(onClick = { vm.auditionVoice("gemini") }) { Text("Gemini TTS") }
                    }
                    if (vm.voiceAuditionResult.isNotBlank()) {
                        Text(
                            vm.voiceAuditionResult,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        VoicePolicy.auditionChecklist().joinToString("\n• ", prefix = "• ") + "\n" +
                            VoicePolicy.FUTURE_NATURAL_BN_FEMALE.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(Modifier.height(6.dp))
                    Text(
                        "ভয়েস লগ (নিচে নতুন; সময়, সেশন আইডি, ধাপ, কোড, বাফার বাইট, RMS, কলব্যাক সহ)\n" +
                            "Voice log (newest at bottom; timestamp, session id, step, code, buffer bytes, RMS, callback)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        if (vm.voiceLogText.isBlank()) "এখনো ভয়েস লগ নেই।\nNo voice log lines yet."
                        else vm.voiceLogText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun DiagRow(c: VoiceDiagCheck) {
    val color = when (c.status) {
        VoiceDiagnostics.PASS -> Color(0xFF2E7D32)
        VoiceDiagnostics.FAIL -> MaterialTheme.colorScheme.error
        VoiceDiagnostics.RUNNING -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val bn = VoiceDiagnostics.banglaTitle(c.id)
    Column(Modifier.fillMaxWidth()) {
        Text(
            bn + "\n" + c.title + "  [" + VoiceDiagnostics.statusText(c.status) + "]  (" + c.source + ")",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = color
        )
        if (c.detail.isNotBlank()) {
            Text(
                (if (c.errorCode.isNotBlank()) "code=" + c.errorCode + " · " else "") + c.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
