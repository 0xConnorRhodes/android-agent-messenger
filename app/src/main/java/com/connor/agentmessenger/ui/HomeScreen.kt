package com.connor.agentmessenger.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.launch

/** The three bottom tabs on the app's home. Mirrors the notes app's tab bar. */
private enum class HomeTab(val label: String, val icon: ImageVector) {
    Chats("Chats", Icons.AutoMirrored.Filled.Chat),
    Channels("Channels", Icons.Filled.Tag),
    Agents("Agents", Icons.Filled.SmartToy),
}

/**
 * The app home: a Chats tab (every saved conversation across all agents, newest
 * first — the default, left tab), a Channels tab (multi-agent group chats) and
 * an Agents tab (the contact list — pick an agent to open its active thread).
 * The tabs live in a [HorizontalPager] so you can **swipe** between them as
 * well as tap the bottom bar; the pager and the [NavigationBar] are bound both
 * ways (tapping a tab animates the pager, swiping updates the selected tab).
 *
 * `beyondViewportPageCount = 1` keeps neighbouring pages composed so each
 * tab's state (search query on Agents, scroll on Chats) is preserved when you
 * swipe away and back.
 *
 * The bottom tab bar lives ONLY here — it disappears the moment a thread or
 * channel is opened (opening one pushes a full-screen route outside this
 * composable).
 */
@Composable
fun HomeScreen(
    vm: MessengerViewModel,
    onOpenAgent: (String) -> Unit,
    onOpenChat: (agent: String, threadId: String) -> Unit,
    onOpenChannel: (String) -> Unit = {},
    onOpenSettings: () -> Unit = {},
) {
    val pagerState = rememberPagerState(initialPage = HomeTab.Chats.ordinal) { HomeTab.entries.size }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { page ->
            when (HomeTab.entries[page]) {
                HomeTab.Chats -> ChatsScreen(
                    vm = vm,
                    onOpenChat = onOpenChat,
                    onOpenSettings = onOpenSettings,
                )
                HomeTab.Channels -> ChannelsScreen(
                    vm = vm,
                    onOpenChannel = onOpenChannel,
                )
                HomeTab.Agents -> ContactListScreen(
                    vm = vm,
                    onOpenAgent = onOpenAgent,
                    onOpenSettings = onOpenSettings,
                )
            }
        }
        NavigationBar {
            HomeTab.entries.forEachIndexed { index, t ->
                NavigationBarItem(
                    selected = pagerState.currentPage == index,
                    onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                    icon = { Icon(t.icon, contentDescription = t.label) },
                    label = { Text(t.label) },
                )
            }
        }
    }
}
