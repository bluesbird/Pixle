package org.bluesbird.pixle.ui.account

import android.Manifest
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TimePickerDialogDefaults
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch
import org.bluesbird.pixle.BuildConfig
import org.bluesbird.pixle.ReminderSetting
import org.bluesbird.pixle.Settings
import org.bluesbird.pixle.ThemeChoice
import org.bluesbird.pixle.api.Session
import org.bluesbird.pixle.reminder.DailyReminder
import org.bluesbird.pixle.ui.components.ControlShape
import org.bluesbird.pixle.ui.components.ErrorBox

private val ThemeChoice.label
    get() = when (this) {
        ThemeChoice.SYSTEM -> "System"
        ThemeChoice.LIGHT -> "Light"
        ThemeChoice.DARK -> "Dark"
    }

/** The Account tab: signing in or the signed-in player's account, the daily reminder, the theme, and what Pixle is. */
@Composable
fun AccountScreen(
    viewModel: AccountViewModel,
    session: Session,
    settings: Settings,
    dailyReminder: DailyReminder,
) {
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
            DailyReminderSetting(settings, dailyReminder)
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

/** Turns the daily reminder on and off and sets its time. While Pixle may not send notifications, it counts as off. */
@Composable
private fun DailyReminderSetting(settings: Settings, dailyReminder: DailyReminder) {
    val setting = settings.reminder.collectAsStateWithLifecycle(null).value ?: return
    val scope = rememberCoroutineScope()
    var isAllowed by remember { mutableStateOf(dailyReminder.isAllowed) }
    var wasRefused by remember { mutableStateOf(false) }
    val isOn = setting.isOn && isAllowed

    fun change(changed: ReminderSetting) {
        scope.launch { dailyReminder.change(changed) }
    }

    fun turnOnIfAllowed() {
        isAllowed = dailyReminder.isAllowed
        wasRefused = !isAllowed
        if (isAllowed) change(setting.copy(isOn = true))
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        turnOnIfAllowed()
    }

    // The player can change it in the system settings and come back.
    LifecycleStartEffect(dailyReminder) {
        isAllowed = dailyReminder.isAllowed
        onStopOrDispose {}
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Daily reminder")
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(isOn, role = Role.Switch) { turnOn ->
                    when {
                        !turnOn -> change(setting.copy(isOn = false))
                        !dailyReminder.isAllowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else -> turnOnIfAllowed()
                    }
                }
                .heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Remind me of the daily puzzle", Modifier.weight(1f))
            Switch(
                isOn,
                onCheckedChange = null,
                // The theme's outline is too pale for the thumb.
                colors = SwitchDefaults.colors(
                    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    uncheckedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
        if (isOn) ReminderTime(setting.time, onChange = { change(setting.copy(time = it)) })
        if (wasRefused && !isAllowed) {
            Text(
                "Pixle is not allowed to send notifications. You can change that in the system settings.",
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** Shows the time as the phone does, with 12 or 24 hours. Tapping it opens the time picker. */
@Composable
private fun ReminderTime(time: LocalTime, onChange: (LocalTime) -> Unit) {
    var isPicking by rememberSaveable { mutableStateOf(false) }
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    OutlinedButton(
        onClick = { isPicking = true },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = ControlShape,
    ) { Text("Time: ${time.format(DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm a"))}") }

    if (isPicking) {
        val picker = rememberTimePickerState(time.hour, time.minute, is24Hour)
        TimePickerDialog(
            onDismissRequest = { isPicking = false },
            confirmButton = {
                Button(onClick = {
                    onChange(LocalTime.of(picker.hour, picker.minute))
                    isPicking = false
                }) { Text("Save") }
            },
            title = { TimePickerDialogDefaults.Title(TimePickerDisplayMode.Picker) },
            dismissButton = { DismissButton("Cancel", onClick = { isPicking = false }) },
        ) { TimePicker(picker) }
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
