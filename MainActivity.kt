package com.nexus.coach

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nexus.coach.data.Db
import com.nexus.coach.data.Prefs
import com.nexus.coach.ui.AimScreen
import com.nexus.coach.ui.HistoryScreen
import com.nexus.coach.ui.HomeScreen
import com.nexus.coach.ui.HudScreen
import com.nexus.coach.ui.LiveScreen
import com.nexus.coach.ui.MistakeScreen
import com.nexus.coach.ui.NexusTheme
import com.nexus.coach.ui.ReportScreen
import com.nexus.coach.ui.SensScreen
import com.nexus.coach.ui.SettingsScreen
import com.nexus.coach.ui.TouchScreen
import com.nexus.coach.ui.TrainScreen

/**
 * Single-activity app. Screens are chosen from a route string:
 *   home, live, aim, touch, hud, sens, mistakes, train, history, settings, report/<sessionId>
 * The floating overlay opens "sens" and "hud" by sending an Intent with the extra "route".
 */
class MainActivity : ComponentActivity() {

    private val routeState = mutableStateOf("home")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()          // Android 15 draws edge-to-edge; screens pad with safeDrawingPadding
        readRoute(intent)
        val db = Db.get(this)
        val prefs = Prefs(this)
        setContent { NexusTheme { Root(routeState, db, prefs) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readRoute(intent)
    }

    private fun readRoute(i: Intent?) {
        i?.getStringExtra("route")?.let { routeState.value = it }
    }
}

@Composable
private fun Root(routeState: MutableState<String>, db: Db, prefs: Prefs) {
    var route by routeState
    val go: (String) -> Unit = { route = it }
    val back: () -> Unit = { route = "home" }

    // Hardware back returns to the dashboard from any sub-screen.
    BackHandler(enabled = route != "home") { back() }

    when {
        route == "home" -> HomeScreen(db, prefs, go)
        route == "live" -> LiveScreen(prefs, back) { go("report/$it") }
        route == "aim" -> AimScreen(db, back)
        route == "touch" -> TouchScreen(db, back)
        route == "hud" -> HudScreen(prefs, back)
        route == "sens" -> SensScreen(db, prefs, back)
        route == "mistakes" -> MistakeScreen(db, prefs, back)
        route == "train" -> TrainScreen(db, back)
        route == "history" -> HistoryScreen(db, back) { go("report/$it") }
        route == "settings" -> SettingsScreen(prefs, back)
        route.startsWith("report/") ->
            ReportScreen(db, prefs, route.removePrefix("report/").toLongOrNull() ?: -1L, back)
        else -> HomeScreen(db, prefs, go)
    }
}
