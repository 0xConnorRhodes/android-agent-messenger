package com.connor.agentmessenger.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController

object Routes {
    const val CHAT = "chat"
    const val SETTINGS = "settings"
}

@Composable
fun AgentMessengerApp(
    openSettingsOnStart: Boolean = false,
    onConsumeStartFlag: () -> Unit = {},
) {
    val nav = rememberNavController()
    // Single ViewModel scoped to the app so state survives navigation.
    val vm: ChatViewModel = viewModel()

    LaunchedEffect(openSettingsOnStart) {
        if (openSettingsOnStart) {
            nav.navigate(Routes.SETTINGS)
            onConsumeStartFlag()
        }
    }

    // A settings bundle opened from outside lands on the settings form
    // with the file preloaded for the one approval tap.
    val pendingImportUri = com.connor.agentmessenger.AgentMessengerApplication.pendingImportUri.value
    LaunchedEffect(pendingImportUri) {
        if (pendingImportUri != null) {
            nav.navigate(Routes.SETTINGS)
        }
    }

    NavHost(navController = nav, startDestination = Routes.CHAT) {
        composable(Routes.CHAT) {
            ChatScreen(
                vm = vm,
                onOpenSettings = { nav.navigate(Routes.SETTINGS) },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                vm = vm,
                onBack = { nav.popBackStack() },
                pendingImportUri = pendingImportUri,
                settingsStore = vm.settings,
                onImportConsumed = {
                    com.connor.agentmessenger.AgentMessengerApplication.pendingImportUri.value = null
                },
            )
        }
    }
}
