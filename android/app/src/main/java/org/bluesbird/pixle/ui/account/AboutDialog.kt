package org.bluesbird.pixle.ui.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import org.bluesbird.pixle.BuildConfig

/** The texts of `frontend/src/AboutPage.tsx`, with a link instead of the long privacy text. */
@Composable
fun AboutDialog(onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("About Pixle") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Pixle is a daily guessing game: recognise the famous face hidden in a photo mosaic.")
                Link("Privacy", "${BuildConfig.BASE_URL}/about#privacy")
                Text("Imprint", style = MaterialTheme.typography.titleSmall)
                Text("Operator and privacy contact: Lorenz Moser")
                Link("lorenz.moser.bw@gmail.com", "mailto:lorenz.moser.bw@gmail.com")
                Text("Hosting is provided by Contabo. Photo credits are listed with each puzzle.")
            }
        },
        confirmButton = { Button(onClick = onClose) { Text("Close") } },
    )
}

/** Opens a page or an email in another app. If there is no such app, tapping it does nothing. */
@Composable
private fun Link(text: String, url: String) {
    val underlined = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))
    Text(buildAnnotatedString { withLink(LinkAnnotation.Url(url, underlined)) { append(text) } })
}
