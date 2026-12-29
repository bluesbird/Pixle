package org.bluesbird.pixle.ui.account

import android.Manifest
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch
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

/** The Account tab: signing in or the signed-in player's account, the daily reminder, the theme, and "About Pixle". */
@Composable
fun AccountScreen(
    viewModel: AccountViewModel,
    session: Session,
    settings: Settings,
    dailyReminder: DailyReminder,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val error = state.error
    var showAbout by rememberSaveable { mutableStateOf(false) }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 550.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (error != null && state.dialog != AccountDialog.RENAME) ErrorBox(error)
            if (session.username == null) AnonymousPlayer(viewModel, state.isBusy)
            else SignedInPlayer(viewModel, session.username, state.isBusy)
            Card {
                DailyReminderSetting(settings, dailyReminder)
                HorizontalDivider()
                ThemeSetting(settings)
            }
            OutlinedButton(
                onClick = { showAbout = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = ControlShape,
            ) { Text("About Pixle") }
        }
    }
    if (session.username != null) AccountDialogs(viewModel, state, session.username)
    if (showAbout) AboutDialog(onClose = { showAbout = false })
}

@Composable
private fun AnonymousPlayer(viewModel: AccountViewModel, isBusy: Boolean) {
    val context = LocalContext.current
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Signing in keeps your progress across devices and puts you on the leaderboard.")
            Button(
                onClick = { viewModel.signIn { nonce -> googleIdToken(context, nonce) } },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                enabled = !isBusy,
                shape = ControlShape,
            ) { Text("Sign in with Google") }
        }
    }
}

@Composable
private fun SignedInPlayer(viewModel: AccountViewModel, username: String, isBusy: Boolean) {
    Card {
        Column(Modifier.padding(16.dp)) {
            Text(
                "Signed in as",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(username, style = MaterialTheme.typography.headlineSmall)
        }
        HorizontalDivider()
        ActionRow("Change username", isBusy, onClick = { viewModel.openDialog(AccountDialog.RENAME) })
        HorizontalDivider()
        ActionRow("Sign out", isBusy, onClick = viewModel::signOut)
        HorizontalDivider()
        ActionRow(
            "Delete account", isBusy,
            onClick = { viewModel.openDialog(AccountDialog.DELETE) },
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun ActionRow(text: String, isBusy: Boolean, onClick: () -> Unit, color: Color = Color.Unspecified) {
    CardRow(Modifier.clickable(enabled = !isBusy, role = Role.Button, onClick = onClick)) {
        Text(text, Modifier.alpha(if (isBusy) 0.38f else 1f), color)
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

    CardRow(
        Modifier.toggleable(isOn, role = Role.Switch) { turnOn ->
            when {
                !turnOn -> change(setting.copy(isOn = false))
                !dailyReminder.isAllowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else -> turnOnIfAllowed()
            }
        },
    ) {
        Text("Daily reminder", Modifier.weight(1f))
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
    if (isOn) {
        HorizontalDivider()
        ReminderTime(setting.time, onChange = { change(setting.copy(time = it)) })
    }
    if (wasRefused && !isAllowed) {
        Text(
            "Pixle is not allowed to send notifications. You can change that in the system settings.",
            Modifier
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** Shows the time as the phone does, with 12 or 24 hours. Tapping it opens the time picker. */
@Composable
private fun ReminderTime(time: LocalTime, onChange: (LocalTime) -> Unit) {
    var isPicking by rememberSaveable { mutableStateOf(false) }
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    CardRow(Modifier.clickable(role = Role.Button) { isPicking = true }) {
        Text("Reminder time", Modifier.weight(1f))
        Text(
            time.format(DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm a")),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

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
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Theme")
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

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) { Column(content = content) }
}

/** A row across the whole card. `modifier` makes it react to taps. */
@Composable
private fun CardRow(modifier: Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}
