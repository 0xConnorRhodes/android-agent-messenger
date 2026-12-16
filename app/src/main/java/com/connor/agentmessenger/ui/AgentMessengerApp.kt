package com.connor.agentmessenger.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import java.net.URLDecoder

object Routes {
    const val HOME = "home"
    const val THREAD = "thread/{agent}?tid={tid}"
    const val CHANNEL = "channel/{id}"
    const val LOCAL_COMMANDS = "local-commands"

    /** Open an agent's active thread. */
    fun thread(agent: String): String =
        "thread/${java.net.URLEncoder.encode(agent, "UTF-8")}"

    /** Open a specific historical conversation (activates it server-side). */
    fun thread(agent: String, threadId: String): String =
        "thread/${java.net.URLEncoder.encode(agent, "UTF-8")}?tid=" +
            java.net.URLEncoder.encode(threadId, "UTF-8")

    /** Open a channel (multi-agent group chat). */
    fun channel(id: String): String =
        "channel/${java.net.URLEncoder.encode(id, "UTF-8")}"
}

@Composable
fun AgentMessengerApp(
    initialAgent: String? = null,
    initialChannel: String? = null,
    onConsumeDeepLink: () -> Unit = {},
) {
    val nav = rememberNavController()
    // Single ViewModel scoped to the app so thread state survives navigation.
    val vm: MessengerViewModel = viewModel()

    // A reply-notification deep link (agent-messenger://agent/<name> or
    // agent-messenger://channel/<id>) asks us to open that conversation
    // directly. Navigate once, then consume the value so a later recomposition
    // (e.g. rotation) doesn't re-navigate.
    LaunchedEffect(initialAgent, initialChannel) {
        val a = initialAgent
        val c = initialChannel
        when {
            !a.isNullOrBlank() -> nav.navigate(Routes.thread(a)) { popUpTo(Routes.HOME) }
            !c.isNullOrBlank() -> nav.navigate(Routes.channel(c)) { popUpTo(Routes.HOME) }
            else -> return@LaunchedEffect
        }
        onConsumeDeepLink()
    }

    NavHost(navController = nav, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeScreen(
                vm = vm,
                onOpenAgent = { name -> nav.navigate(Routes.thread(name)) },
                onOpenChat = { agent, tid -> nav.navigate(Routes.thread(agent, tid)) },
                onOpenChannel = { id -> nav.navigate(Routes.channel(id)) },
                onOpenSettings = { nav.navigate(Routes.LOCAL_COMMANDS) },
            )
        }
        composable(Routes.LOCAL_COMMANDS) {
            LocalCommandsScreen(onBack = { nav.popBackStack() })
        }
        composable(
            route = Routes.CHANNEL,
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { entry ->
            val id = URLDecoder.decode(entry.arguments?.getString("id").orEmpty(), "UTF-8")
            ChannelScreen(
                channelId = id,
                vm = vm,
                onBack = { nav.popBackStack() },
            )
        }
        composable(
            route = Routes.THREAD,
            arguments = listOf(
                navArgument("agent") { type = NavType.StringType },
                navArgument("tid") {
                    type = NavType.StringType
                    defaultValue = ""
                    nullable = true
                },
            ),
        ) { entry ->
            val encoded = entry.arguments?.getString("agent").orEmpty()
            val agent = URLDecoder.decode(encoded, "UTF-8")
            val tid = entry.arguments?.getString("tid")?.takeIf { it.isNotBlank() }
            ThreadScreen(
                agent = agent,
                threadId = tid,
                vm = vm,
                onBack = { nav.popBackStack() },
            )
        }
    }
}
