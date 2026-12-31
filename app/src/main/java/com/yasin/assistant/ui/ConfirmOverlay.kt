package com.yasin.assistant.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.yasin.assistant.AppViewModel
import com.yasin.assistant.ConfirmRequest

/** The confirmation card, shown above every tab so any action asks Yasin first. */
@Composable
fun ConfirmOverlay(vm: AppViewModel) {
    val lang = Texts.resolve(vm.language)
    val t = Texts.get(lang)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible = vm.pendingConfirm != null,
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { it }
        ) {
            vm.pendingConfirm?.let { pc ->
                ConfirmCard(pc, t, onYes = { vm.approve(pc.token) }, onNo = { vm.reject() })
            }
        }
    }
}

@Composable
private fun ConfirmCard(pc: ConfirmRequest, t: Texts, onYes: () -> Unit, onNo: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Surface(
        color = Color(0xFF2A0F2A),
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        shape = shape,
        border = BorderStroke(1.5.dp, Brush.linearGradient(listOf(AetherPink, AetherViolet))),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 12.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(t.confirmTitle, style = MaterialTheme.typography.titleMedium, color = AetherPink)
            Spacer(Modifier.size(6.dp))
            Text(pc.summary, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.size(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onNo) { Text(t.confirmNo) }
                Spacer(Modifier.width(8.dp))
                Button(onClick = onYes) { Text(t.confirmYes) }
            }
        }
    }
}
