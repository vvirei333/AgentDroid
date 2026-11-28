package app.agentdroid

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.agentdroid.ui.ActivityScreen
import app.agentdroid.ui.ChatScreen
import app.agentdroid.ui.SettingsScreen
import app.agentdroid.ui.i18n.AppLocale
import app.agentdroid.ui.i18n.LocalStrings
import app.agentdroid.ui.theme.AgentDroidTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AppLocale.init(applicationContext)
        setContent {
            // Reading AppLocale.current here makes the whole tree follow the
            // language picker without recreating the Activity.
            CompositionLocalProvider(LocalStrings provides AppLocale.current.strings) {
                AgentDroidTheme {
                    AppScaffold()
                }
            }
        }
    }
}

private data class TopDestination(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

@Composable
fun AppScaffold() {
    val navController = rememberNavController()
    val s = LocalStrings.current
    val destinations = listOf(
        TopDestination("chat", s.tabChat, Icons.AutoMirrored.Filled.Chat),
        TopDestination("activity", s.tabActivity, Icons.Filled.History),
        TopDestination("settings", s.tabSettings, Icons.Filled.Settings),
    )
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    Scaffold(
        bottomBar = {
            NavigationBar {
                destinations.forEach { dest ->
                    val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            navController.navigate(dest.route) {
                                popUpTo(navController.graph.startDestinationId) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(dest.icon, contentDescription = dest.label) },
                        label = { Text(dest.label) },
                    )
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = "chat",
            modifier = Modifier.padding(padding),
        ) {
            composable("chat") { ChatScreen(onOpenSettings = { navController.navigate("settings") }) }
            composable("activity") { ActivityScreen() }
            composable("settings") { SettingsScreen() }
        }
    }
}
