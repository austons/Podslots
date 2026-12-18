package com.austonstewart.podslots.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.ViewWeek
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.austonstewart.podslots.PodslotsApplication
import com.austonstewart.podslots.ui.player.PlayerScreen
import com.austonstewart.podslots.ui.settings.SettingsScreen
import com.austonstewart.podslots.ui.slots.SlotEditorScreen
import com.austonstewart.podslots.ui.slots.SlotsScreen
import com.austonstewart.podslots.ui.subs.AddPodcastScreen
import com.austonstewart.podslots.ui.subs.PodcastDetailScreen
import com.austonstewart.podslots.ui.subs.SubscriptionsScreen
import com.austonstewart.podslots.ui.theme.PodslotsTheme

/**
 * Single-activity app with a bottom navigation bar of three tabs (PRD §4).
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Dark status bar icons over the app's light background (targetSdk 37 draws
        // edge-to-edge; without this the light icons are invisible on the light surface).
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
        )
        setContent {
            PodslotsTheme {
                PodslotsApp()
            }
        }
    }
}

private object Routes {
    const val SLOTS = "slots"
    const val SUBSCRIPTIONS = "subscriptions"
    const val SETTINGS = "settings"
    const val SLOT_EDITOR = "slot-editor?slotId={slotId}"
    const val ADD_PODCAST = "add-podcast"
    const val PODCAST_DETAIL = "podcast/{subscriptionId}"
    const val PLAYER = "player?slotId={slotId}&episodeId={episodeId}"
}

private data class Tab(val route: String, val label: String, val icon: @Composable () -> Unit)

@Composable
fun PodslotsApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val tabs = listOf(
        Tab(Routes.SLOTS, "Slots") { Icon(Icons.Filled.ViewWeek, contentDescription = "Slots tab") },
        Tab(Routes.SUBSCRIPTIONS, "Subscriptions") {
            Icon(Icons.Filled.Subscriptions, contentDescription = "Subscriptions tab")
        },
        Tab(Routes.SETTINGS, "Settings") { Icon(Icons.Filled.Settings, contentDescription = "Settings tab") },
    )

    // Hide the bottom bar on modal/full-screen destinations.
    val showBottomBar = currentRoute in listOf(Routes.SLOTS, Routes.SUBSCRIPTIONS, Routes.SETTINGS)

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = tab.icon,
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Routes.SLOTS,
            modifier = Modifier.padding(padding),
        ) {
            composable(Routes.SLOTS) {
                SlotsScreen(
                    onOpenSlotPlayer = { slotId -> navController.navigate("player?slotId=$slotId&episodeId=-1") },
                    onEditSlot = { slotId -> navController.navigate("slot-editor?slotId=$slotId") },
                    onCreateSlot = { navController.navigate("slot-editor?slotId=-1") },
                )
            }
            composable(Routes.SUBSCRIPTIONS) {
                SubscriptionsScreen(
                    onOpenPodcast = { id -> navController.navigate("podcast/$id") },
                    onManage = { navController.navigate(Routes.ADD_PODCAST) },
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen()
            }
            composable(
                Routes.SLOT_EDITOR,
                arguments = listOf(
                    navArgument("slotId") { type = NavType.LongType; defaultValue = -1L },
                ),
            ) { entry ->
                val slotId = entry.arguments?.getLong("slotId")?.takeIf { it > 0 }
                SlotEditorScreen(slotId = slotId, onDone = { navController.popBackStack() })
            }
            composable(Routes.ADD_PODCAST) {
                AddPodcastScreen(onDone = { navController.popBackStack() })
            }
            composable(
                Routes.PODCAST_DETAIL,
                arguments = listOf(
                    navArgument("subscriptionId") { type = NavType.LongType },
                ),
            ) { entry ->
                val subscriptionId = entry.arguments?.getLong("subscriptionId") ?: return@composable
                PodcastDetailScreen(
                    subscriptionId = subscriptionId,
                    onBack = { navController.popBackStack() },
                    onPlayEpisode = { episodeId ->
                        navController.navigate("player?slotId=-1&episodeId=$episodeId")
                    },
                )
            }
            composable(
                Routes.PLAYER,
                arguments = listOf(
                    navArgument("slotId") { type = NavType.LongType; defaultValue = -1L },
                    navArgument("episodeId") { type = NavType.LongType; defaultValue = -1L },
                ),
            ) { entry ->
                val slotId = entry.arguments?.getLong("slotId")?.takeIf { it > 0 }
                val episodeId = entry.arguments?.getLong("episodeId")?.takeIf { it > 0 }
                PlayerScreen(
                    slotId = slotId,
                    singleEpisodeId = episodeId,
                    onClose = { navController.popBackStack() },
                )
            }
        }
    }
}
