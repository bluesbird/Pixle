package org.bluesbird.pixle.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import org.bluesbird.pixle.BuildConfig
import org.bluesbird.pixle.api.Game
import org.bluesbird.pixle.api.GameStatus
import org.bluesbird.pixle.api.Level
import org.bluesbird.pixle.ui.theme.LocalPixleColors

/** The card around the puzzle image. It shows `level`, or the original portrait of a finished game if that is null. */
@Composable
fun MosaicCard(game: Game, level: Level?, showCaption: Boolean, modifier: Modifier = Modifier) {
    PreloadImages(game)
    Surface(
        modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            1.dp,
            when (game.status) {
                GameStatus.PLAYING -> MaterialTheme.colorScheme.outlineVariant
                GameStatus.WON -> LocalPixleColors.current.correct
                GameStatus.LOST -> MaterialTheme.colorScheme.error
            },
        ),
    ) {
        Column {
            MosaicImage(
                path = level?.url ?: game.portraitUrl.orEmpty(),
                description = if (level == null) "Original portrait revealed after finishing the game."
                else "Detail level ${level.level} of ${game.maxGuesses}. Identify the person.",
            )
            if (showCaption) {
                Caption(
                    if (level == null) "Original portrait" else "Detail ${level.level} / ${game.maxGuesses}",
                    game.creditsUrl,
                )
            }
        }
    }
}

@Composable
private fun MosaicImage(path: String, description: String) {
    val painter = rememberAsyncImagePainter(absoluteUrl(path))
    val state by painter.state.collectAsState()
    Box(
        Modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        Image(painter, description, Modifier.fillMaxSize())
        when (state) {
            is AsyncImagePainter.State.Success -> Unit
            is AsyncImagePainter.State.Error -> Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("The image could not load.")
                Button(onClick = painter::restart) { Text("Retry image") }
            }
            else -> Text("Loading image...")
        }
    }
}

@Composable
private fun Caption(text: String, creditsPath: String) {
    val uriHandler = LocalUriHandler.current
    Row(
        Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { uriHandler.openUri(absoluteUrl(creditsPath)) }) {
            Text(
                "Photo credits",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** Loads all images of the game, so that the next detail level appears without a delay. */
@Composable
private fun PreloadImages(game: Game) {
    val context = LocalPlatformContext.current
    LaunchedEffect(game.levels, game.portraitUrl) {
        val imageLoader = SingletonImageLoader.get(context)
        for (path in game.levels.map { it.url } + listOfNotNull(game.portraitUrl)) {
            imageLoader.enqueue(ImageRequest.Builder(context).data(absoluteUrl(path)).build())
        }
    }
}

private fun absoluteUrl(path: String) = BuildConfig.BASE_URL + path
