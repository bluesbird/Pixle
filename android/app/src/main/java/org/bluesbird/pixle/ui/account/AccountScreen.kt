package org.bluesbird.pixle.ui.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.bluesbird.pixle.BuildConfig
import org.bluesbird.pixle.Settings
import org.bluesbird.pixle.ThemeChoice
import org.bluesbird.pixle.api.Session
import org.bluesbird.pixle.ui.components.ControlShape
import org.bluesbird.pixle.ui.components.ErrorBox

private val ThemeChoice.label
    get() = when (this) {
        ThemeChoice.SYSTEM -> "System"
        ThemeChoice.LIGHT -> "Light"
        ThemeChoice.DARK -> "Dark"
    }

/** The Account tab: signing in or the signed-in player's account, the theme, and what Pixle is. */
@Composable
fun AccountScreen(viewModel: AccountViewModel, session: Session, settings: Settings) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val error = state.error

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 550.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            if (error != null && state.dialog != AccountDialog.RENAME) ErrorBox(error)
            if (session.username == null) AnonymousPlayer(viewModel, state.isBusy)
            else SignedInPlayer(viewModel, session.username, state.isBusy)
            ThemeSetting(settings)
            About()
        }
    }
    if (session.username != null) AccountDialogs(viewModel, state, session.username)
}

@Composable
private fun AnonymousPlayer(viewModel: AccountViewModel, isBusy: Boolean) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Signing in keeps your progress across devices and puts you on the leaderboard.")
        Button(
            onClick = { viewModel.signIn { nonce -> googleIdToken(context, nonce) } },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            enabled = !isBusy,
            shape = ControlShape,
        ) { Text("Sign in with Google") }
    }
}

@Composable
private fun SignedInPlayer(viewModel: AccountViewModel, username: String, isBusy: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionTitle("Signed in as")
        Text(username, style = MaterialTheme.typography.headlineSmall)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = { viewModel.openDialog(AccountDialog.RENAME) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                enabled = !isBusy,
                shape = ControlShape,
            ) { Text("Change username") }
            OutlinedButton(
                onClick = viewModel::signOut,
                modifier = Modifier.heightIn(min = 48.dp),
                enabled = !isBusy,
                shape = ControlShape,
            ) { Text("Sign out") }
        }
        TextButton(
            onClick = { viewModel.openDialog(AccountDialog.DELETE) },
            enabled = !isBusy,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) { Text("Delete account") }
    }
}

@Composable
private fun ThemeSetting(settings: Settings) {
    val theme by settings.theme.collectAsStateWithLifecycle(null)
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Theme")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            ThemeChoice.entries.forEachIndexed { index, choice ->
                SegmentedButton(
                    selected = choice == theme,
                    onClick = { scope.launch { settings.setTheme(choice) } },
                    shape = SegmentedButtonDefaults.itemShape(index, ThemeChoice.entries.size, ControlShape),
                ) { Text(choice.label) }
            }
        }
    }
}

/** The texts of `frontend/src/AboutPage.tsx`, with a link instead of the long privacy text. */
@Composable
private fun About() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("About Pixle")
        Text("Pixle is a daily guessing game: recognise the famous face hidden in a photo mosaic.")
        Link("Privacy", "${BuildConfig.BASE_URL}/about#privacy")
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Imprint")
        Text("Operator and privacy contact: Lorenz Moser")
        Link("lorenz.moser.bw@gmail.com", "mailto:lorenz.moser.bw@gmail.com")
        Text("Hosting is provided by Contabo. Photo credits are listed with each puzzle.")
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleSmall)
}

/** Opens a page or an email in another app. If there is no such app, tapping it does nothing. */
@Composable
private fun Link(text: String, url: String) {
    val underlined = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))
    Text(buildAnnotatedString { withLink(LinkAnnotation.Url(url, underlined)) { append(text) } })
}
