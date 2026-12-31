package com.yasin.assistant.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.yasin.assistant.AppViewModel
import com.yasin.assistant.data.Provider
import com.yasin.assistant.data.Providers
import kotlinx.coroutines.launch

/** Provider picker, endpoint, model, API key and "Test connection". */
@Composable
fun ApiKeyDialog(vm: AppViewModel, t: Texts, lang: String, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var providerId by remember { mutableStateOf(vm.providerId) }
    var baseUrl by remember { mutableStateOf(vm.baseUrl) }
    var model by remember { mutableStateOf(vm.model) }
    var apiKey by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf(false) }

    val selected = Providers.byId(providerId)

    Dialog(onDismissRequest = onClose) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFF0A1020),
            border = BorderStroke(
                1.dp,
                Brush.linearGradient(listOf(AetherCyan.copy(alpha = 0.6f), AetherViolet.copy(alpha = 0.5f), AetherPink.copy(alpha = 0.4f)))
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    t.setApiKey,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                Text(t.providerLabel, style = MaterialTheme.typography.titleSmall)
                for (p in Providers.all) {
                    ProviderRow(p, p.id == providerId, t) {
                        providerId = p.id
                        result = ""
                        if (p.id != "custom") {
                            baseUrl = p.baseUrl
                            model = p.defaultModel
                        }
                    }
                }
                if (selected.noteEn.isNotEmpty()) {
                    Text(
                        if (lang == "bn") selected.noteBn else selected.noteEn,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text(t.baseUrl) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text(t.modelLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text(t.apiKeyLabel) },
                    placeholder = { Text(if (vm.hasKey) "••••••••" else t.apiKeyKeep) },
                    supportingText = { Text(t.apiKeyKeep) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )

                if (result.isNotEmpty()) {
                    Text(
                        result,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (result == testResultText(lang, "ok")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }
                if (saved) {
                    Text(
                        t.keySaved,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            testing = true
                            result = ""
                            scope.launch {
                                val res = vm.testConnection(baseUrl, apiKey, model)
                                val code = res.fold({ "ok" }, { it.message ?: "network" })
                                result = testResultText(lang, code)
                                testing = false
                            }
                        },
                        enabled = !testing
                    ) { Text(if (testing) t.testing else t.test) }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onClose) { Text(t.close) }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val code = vm.saveApi(providerId, baseUrl, model, apiKey)
                            if (code == "") {
                                apiKey = ""
                                saved = true
                                result = ""
                            } else {
                                result = testResultText(lang, code)
                                saved = false
                            }
                        }
                    ) { Text(t.save) }
                }
            }
        }
    }
}

@Composable
private fun ProviderRow(p: Provider, selected: Boolean, t: Texts, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(p.name, modifier = Modifier.weight(1f))
        if (p.free) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    t.free,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
    }
}
