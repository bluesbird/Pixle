package org.bluesbird.pixle

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import org.bluesbird.pixle.ui.HowToPlayDialog
import org.bluesbird.pixle.ui.OutdatedScreen
import org.bluesbird.pixle.ui.SessionState
import org.bluesbird.pixle.ui.SessionViewModel
import org.bluesbird.pixle.ui.theme.PixleTheme

private enum class Tab(val route: String, val label: String, @param:DrawableRes val icon: Int) {
    DAILY("daily", "Daily", R.drawable.ic_daily),
    PRACTICE("practice", "Practice", R.drawable.ic_practice),
    LEADERBOARD("leaderboard", "Leaderboard", R.drawable.ic_leaderboard),
    ACCOUNT("account", "Account", R.drawable.ic_account),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val api = (application as PixleApp).api
        setContent {
            PixleTheme {
                val isOutdated by api.isOutdated.collectAsStateWithLifecycle()
                if (isOutdated) OutdatedScreen() else Tabs(viewModel { SessionViewModel(api) })
            }
        }
    }
}

@Composable
private fun Tabs(sessionViewModel: SessionViewModel) {
    val sessionState by sessionViewModel.state.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route
    var showHowTo by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = { TopBar(onShowHowTo = { showHowTo = true }) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = currentRoute == tab.route,
                        onClick = {
                            navController.navigate(tab.route) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                        label = { Text(tab.label, maxLines = 1) },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(navController, startDestination = Tab.DAILY.route, Modifier.padding(padding)) {
            Tab.entries.forEach { tab ->
                composable(tab.route) {
                    when (val state = sessionState) {
                        SessionState.Loading -> Centered { CircularProgressIndicator() }
                        is SessionState.Failed -> Centered {
                            Text(state.message, textAlign = TextAlign.Center)
                            Button(onClick = sessionViewModel::start) { Text("Try again") }
                        }
                        is SessionState.Ready -> Placeholder(tab)
                    }
                }
            }
        }
    }
    if (showHowTo) HowToPlayDialog(onClose = { showHowTo = false })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(onShowHowTo: () -> Unit) {
    TopAppBar(
        title = { Image(painterResource(R.drawable.pixle_logo), contentDescription = "Pixle", Modifier.width(100.dp)) },
        actions = {
            OutlinedIconButton(
                onClick = onShowHowTo,
                modifier = Modifier.padding(end = 8.dp),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Text("?", Modifier.clearAndSetSemantics { contentDescription = "How to play" }, fontWeight = FontWeight.Bold)
            }
        },
    )
}

/** Stands in for a tab's screen until that screen is built. */
@Composable
private fun Placeholder(tab: Tab) {
    Centered {
        Text(tab.label, style = MaterialTheme.typography.headlineSmall)
        Text("Coming soon.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 550.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { content() }
    }
}
