package org.bluesbird.pixle

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch
import org.bluesbird.pixle.ui.HowToPlayDialog
import org.bluesbird.pixle.ui.OutdatedScreen
import org.bluesbird.pixle.ui.SessionState
import org.bluesbird.pixle.ui.SessionViewModel
import org.bluesbird.pixle.ui.account.AccountScreen
import org.bluesbird.pixle.ui.account.AccountViewModel
import org.bluesbird.pixle.ui.components.Centered
import org.bluesbird.pixle.ui.components.LoadFailure
import org.bluesbird.pixle.ui.daily.DailyScreen
import org.bluesbird.pixle.ui.daily.DailyViewModel
import org.bluesbird.pixle.ui.leaderboard.LeaderboardScreen
import org.bluesbird.pixle.ui.leaderboard.LeaderboardViewModel
import org.bluesbird.pixle.ui.practice.PictureStyleToggle
import org.bluesbird.pixle.ui.practice.PracticeScreen
import org.bluesbird.pixle.ui.practice.PracticeViewModel
import org.bluesbird.pixle.ui.theme.PixleTheme

/** The intent action that opens the Daily tab in a running app. A fresh start opens it anyway. */
const val ACTION_OPEN_DAILY = "org.bluesbird.pixle.OPEN_DAILY"

private enum class Tab(val route: String, val label: String, @param:DrawableRes val icon: Int) {
    DAILY("daily", "Daily", R.drawable.ic_daily),
    PRACTICE("practice", "Practice", R.drawable.ic_practice),
    LEADERBOARD("leaderboard", "Leaderboard", R.drawable.ic_leaderboard),
    ACCOUNT("account", "Account", R.drawable.ic_account),
}

class MainActivity : ComponentActivity() {
    // Buffered, because an activity that is created again gets the intent before `Tabs` can receive it.
    private val openDaily = Channel<Unit>(Channel.CONFLATED)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as PixleApp
        setContent {
            val theme by app.settings.theme.collectAsStateWithLifecycle(null)
            val isDark = when (theme) {
                null -> return@setContent // Not read yet. Drawing now could show the wrong theme first.
                ThemeChoice.SYSTEM -> isSystemInDarkTheme()
                ThemeChoice.LIGHT -> false
                ThemeChoice.DARK -> true
            }
            // Keeps the icons in the system bars readable when the app's theme is not the system's.
            LaunchedEffect(isDark) {
                val barStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { isDark }
                enableEdgeToEdge(barStyle, barStyle)
            }
            PixleTheme(isDark) {
                val isOutdated by app.api.isOutdated.collectAsStateWithLifecycle()
                if (isOutdated) OutdatedScreen() else Tabs(app, openDaily, viewModel {
                    SessionViewModel(app.api, app.pendingDailyGuess, app.pendingPracticeGuess, app.practiceGame)
                })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_OPEN_DAILY) openDaily.trySend(Unit)
    }
}

@Composable
private fun Tabs(app: PixleApp, openDaily: ReceiveChannel<Unit>, sessionViewModel: SessionViewModel) {
    val sessionState by sessionViewModel.state.collectAsStateWithLifecycle()
    // Lives as long as the activity, not as the tab. Otherwise Back would cancel a sign-in or sign-out halfway.
    val accountViewModel = viewModel { AccountViewModel(app.api, sessionViewModel) }
    val navController = rememberNavController()
    val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route
    val pictureStyle by app.settings.pictureStyle.collectAsStateWithLifecycle(null)
    val scope = rememberCoroutineScope()
    var showHowTo by rememberSaveable { mutableStateOf(false) }
    var isTyping by remember { mutableStateOf(false) }

    fun openTab(tab: Tab) = navController.navigate(tab.route) {
        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    LaunchedEffect(Unit) {
        if (app.settings.markHowToSeen()) showHowTo = true
    }
    // A phone restored from a backup has the setting, but nothing scheduled.
    LaunchedEffect(Unit) { app.dailyReminder.schedule() }

    Scaffold(
        topBar = {
            if (!isTyping) TopBar {
                when (currentRoute) {
                    Tab.DAILY.route -> HowToPlayButton(onClick = { showHowTo = true })
                    Tab.PRACTICE.route -> PictureStyleToggle(
                        pictureStyle,
                        onChange = { scope.launch { app.settings.setPictureStyle(it) } },
                        Modifier.padding(end = 8.dp),
                    )
                }
            }
        },
        bottomBar = {
            if (!isTyping) NavigationBar {
                Tab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = currentRoute == tab.route,
                        onClick = { openTab(tab) },
                        icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                        label = { Text(tab.label, maxLines = 1) },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(
            navController,
            startDestination = Tab.DAILY.route,
            Modifier.padding(padding).consumeWindowInsets(padding).imePadding(),
        ) {
            Tab.entries.forEach { tab ->
                composable(tab.route) {
                    when (val state = sessionState) {
                        SessionState.Loading -> Centered { CircularProgressIndicator() }
                        is SessionState.Failed -> LoadFailure(state.message, onRetry = sessionViewModel::start)
                        is SessionState.Ready -> {
                            val dailyViewModel = viewModel(state.tabs) {
                                DailyViewModel(app.api, app.pendingDailyGuess, app.finishedDailyGame)
                            }
                            // In every tab: after a sign-in or a restart elsewhere, the daily reminder must still learn
                            // whether today's daily game is finished.
                            LifecycleStartEffect(dailyViewModel) {
                                dailyViewModel.loadIfNewDay()
                                onStopOrDispose {}
                            }
                            when (tab) {
                                Tab.DAILY -> DailyScreen(
                                    dailyViewModel,
                                    isTyping,
                                    onTypingChange = { isTyping = it },
                                )
                                Tab.PRACTICE -> PracticeScreen(
                                    viewModel(state.tabs) {
                                        PracticeViewModel(app.api, app.pendingPracticeGuess, app.practiceGame)
                                    },
                                    pictureStyle,
                                    isTyping,
                                    onTypingChange = { isTyping = it },
                                )
                                Tab.LEADERBOARD -> LeaderboardScreen(
                                    viewModel(state.tabs) { LeaderboardViewModel(app.api) },
                                    state.session.signedIn,
                                )
                                Tab.ACCOUNT -> AccountScreen(
                                    accountViewModel, state.session, app.settings, app.dailyReminder,
                                )
                            }
                        }
                    }
                }
            }
        }
        // Placed after the NavHost, because navigating needs the graph that it sets.
        LaunchedEffect(openDaily) {
            while (true) {
                openDaily.receive()
                openTab(Tab.DAILY)
            }
        }
    }
    if (showHowTo) HowToPlayDialog(onClose = { showHowTo = false })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(actions: @Composable RowScope.() -> Unit) {
    TopAppBar(
        title = { Image(painterResource(R.drawable.pixle_logo), contentDescription = "Pixle", Modifier.width(100.dp)) },
        actions = actions,
    )
}

@Composable
private fun HowToPlayButton(onClick: () -> Unit) {
    OutlinedIconButton(
        onClick,
        modifier = Modifier.padding(end = 8.dp),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Text("?", Modifier.clearAndSetSemantics { contentDescription = "How to play" }, fontWeight = FontWeight.Bold)
    }
}
