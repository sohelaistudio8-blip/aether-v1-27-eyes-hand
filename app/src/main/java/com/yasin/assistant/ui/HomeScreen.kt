package com.yasin.assistant.ui

import androidx.compose.runtime.Composable
import com.yasin.assistant.AppViewModel

/**
 * 1.21.0 home: the dark blue/gold sun orbit design from Design Studio.
 * Every color, font, section order/hide and label comes from the saved design.
 */
@Composable
fun HomeScreen(
    vm: AppViewModel,
    onOpenLive: () -> Unit,
    onOpenChat: () -> Unit,
    onOpenAgents: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenWalkie: () -> Unit = onOpenLive,
    onOpenDesign: () -> Unit = {}
) {
    DesignHome(vm, vm.design, onOpenLive, onOpenChat, onOpenAgents, onOpenSettings, onOpenDesign, onOpenWalkie)
}
