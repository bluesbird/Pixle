package org.bluesbird.pixle.ui.account

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.withStyle
import kotlinx.coroutines.delay
import org.bluesbird.pixle.ui.components.ControlShape

/** How long Delete stays disabled once the question is open, so that a hurried tap cannot delete the account. */
private const val DELETE_DELAY_SECONDS = 5

@Composable
fun AccountDialogs(viewModel: AccountViewModel, state: AccountState, username: String) {
    when (state.dialog) {
        AccountDialog.WELCOME -> WelcomeDialog(
            username,
            onRename = { viewModel.openDialog(AccountDialog.RENAME) },
            onClose = viewModel::closeDialog,
        )
        AccountDialog.RENAME -> RenameDialog(
            username, state.error, state.isBusy,
            onSave = viewModel::changeUsername,
            onClose = viewModel::closeDialog,
        )
        AccountDialog.DELETE -> DeleteDialog(
            username,
            onDelete = viewModel::deleteAccount,
            onClose = viewModel::closeDialog,
        )
        null -> Unit
    }
}

@Composable
private fun WelcomeDialog(username: String, onRename: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("You're $username.") },
        confirmButton = { Button(onClick = onClose) { Text("Keep it") } },
        dismissButton = { DismissButton("Change it", onRename) },
    )
}

/** The username in a field to edit. A refused name keeps the dialog open and says why. */
@Composable
private fun RenameDialog(
    username: String,
    error: String?,
    isBusy: Boolean,
    onSave: (String) -> Unit,
    onClose: () -> Unit,
) {
    val draft = rememberTextFieldState(username)
    val save = { onSave(draft.text.toString()) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Change username") },
        text = {
            val field = remember { FocusRequester() }
            LaunchedEffect(Unit) { field.requestFocus() }
            OutlinedTextField(
                state = draft,
                modifier = Modifier.fillMaxWidth().focusRequester(field),
                label = { Text("Username") },
                supportingText = if (error == null) null else {
                    { Text(error, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                },
                isError = error != null,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done,
                ),
                onKeyboardAction = { save() },
                lineLimits = TextFieldLineLimits.SingleLine,
                shape = ControlShape,
            )
        },
        confirmButton = { Button(onClick = save, enabled = !isBusy) { Text("Save") } },
        dismissButton = { DismissButton("Cancel", onClose) },
    )
}

/** Asks whether to delete the account. Delete counts down from DELETE_DELAY_SECONDS before it can be tapped. */
@Composable
private fun DeleteDialog(username: String, onDelete: () -> Unit, onClose: () -> Unit) {
    var secondsLeft by remember { mutableIntStateOf(DELETE_DELAY_SECONDS) }

    LaunchedEffect(Unit) {
        while (secondsLeft > 0) {
            delay(1000)
            secondsLeft--
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Delete account") },
        text = {
            Text(buildAnnotatedString {
                append("Delete ")
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(username) }
                append(" with all its games and daily record? This cannot be undone.")
            })
        },
        confirmButton = {
            Button(
                onClick = onDelete,
                enabled = secondsLeft == 0,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) { Text(if (secondsLeft > 0) "Delete ($secondsLeft)" else "Delete") }
        },
        dismissButton = { DismissButton("Cancel", onClose) },
    )
}

@Composable
private fun DismissButton(text: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
    ) { Text(text) }
}
