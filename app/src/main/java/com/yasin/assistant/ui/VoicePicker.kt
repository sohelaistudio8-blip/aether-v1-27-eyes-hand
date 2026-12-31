package com.yasin.assistant.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.yasin.assistant.AppViewModel

/** One-line summary of a stored voice profile, for the Settings and Agents lists. */
fun voiceSummary(vm: AppViewModel, lang: String, key: String): String {
    val p = vm.voiceProfile(key)
    val parts = ArrayList<String>()
    p.voiceName?.let { parts.add(it) }
    if (p.gender == "female") parts.add(tr(lang, "Female", "মেয়ের গলা"))
    if (p.gender == "male") parts.add(tr(lang, "Male", "ছেলের গলা"))
    p.extId?.let { parts.add(tr(lang, "External", "বাইরের") + ": " + it) }
    return if (parts.isEmpty()) tr(lang, "App default", "অ্যাপ ডিফল্ট") else parts.joinToString(" · ")
}

/**
 * Pick the voice for one speaker: phone TTS gender, an installed phone voice, and an optional
 * external voice id (used only when an external voice engine key is saved in Settings).
 */
@Composable
fun VoicePickerDialog(vm: AppViewModel, lang: String, title: String, profileKey: String, onDismiss: () -> Unit) {
    val ver = vm.voiceProfilesVersion
    val profile = remember(profileKey, ver) { vm.voiceProfile(profileKey) }
    var gender by remember(profileKey) { mutableStateOf(profile.gender) }
    var voiceName by remember(profileKey) { mutableStateOf(profile.voiceName ?: "") }
    var extId by remember(profileKey) { mutableStateOf(profile.extId ?: "") }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(22.dp), color = Color(0xFF0A1020), modifier = Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                Text(
                    tr(
                        lang,
                        "Online voice for this speaker, used in chat, live call and team call. \"App default\" uses the voice chosen in Settings.",
                        "চ্যাট, লাইভ কল আর টিম কলে এই বক্তার অনলাইন ভয়েস। \"অ্যাপ ডিফল্ট\" সেটিংসে বেছে নেওয়া ভয়েস ব্যবহার করে।"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(tr(lang, "Gemini voice gender", "Gemini ভয়েসের গলার ধরন"), style = MaterialTheme.typography.titleSmall)
                VoiceOpt(tr(lang, "App default", "অ্যাপ ডিফল্ট"), gender == "default") { gender = "default"; voiceName = "" }
                VoiceOpt(tr(lang, "Female", "মেয়ের গলা"), gender == "female") { gender = "female"; voiceName = "" }
                VoiceOpt(tr(lang, "Male", "ছেলের গলা"), gender == "male") { gender = "male"; voiceName = "" }
                OutlinedTextField(
                    value = extId,
                    onValueChange = { extId = it },
                    label = { Text(tr(lang, "ElevenLabs voice ID (optional)", "ElevenLabs ভয়েস আইডি (ইচ্ছা হলে)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    tr(
                        lang,
                        "An ElevenLabs voice id for this speaker. Empty = the default Laura voice.",
                        "এই বক্তার জন্য একটি ElevenLabs ভয়েস আইডি। খালি = ডিফল্ট Laura ভয়েস।"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { vm.setVoiceProfile(profileKey, "", "default", ""); onDismiss() }) {
                        Text(tr(lang, "Clear", "মুছুন"))
                    }
                    TextButton(onClick = onDismiss) { Text(tr(lang, "Cancel", "বাতিল")) }
                    Button(onClick = { vm.setVoiceProfile(profileKey, voiceName, gender, extId); onDismiss() }) {
                        Text(tr(lang, "Save", "সেভ"))
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceOpt(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, modifier = Modifier.padding(start = 4.dp))
    }
}
