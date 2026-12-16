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
            )
        }
    }
}
