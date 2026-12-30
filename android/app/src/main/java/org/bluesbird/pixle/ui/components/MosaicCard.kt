package org.bluesbird.pixle.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import kotlinx.coroutines.withTimeoutOrNull
import org.bluesbird.pixle.BuildConfig
import org.bluesbird.pixle.api.Game
import org.bluesbird.pixle.api.GameStatus
import org.bluesbird.pixle.api.Level
import org.bluesbird.pixle.game.key
import org.bluesbird.pixle.ui.theme.LocalPixleColors

/** How long a picture takes to fade in after a guess or skip, and otherwise, such as for another picture style. */
private const val GUESS_FADE_MS = 500
private const val FADE_MS = 250

/** How long the old picture stays while the next one loads. After that, the card says that it is loading. */
private const val MAX_WAIT_MS = 1_000L

/** The card around the puzzle image. It shows `level`, or the original portrait of a finished game if that is null. */
@Composable
fun MosaicCard(game: Game, level: Level?, showCaption: Boolean, modifier: Modifier = Modifier) {
    // So that the next detail level appears without a delay.
    PreloadImages(game.levels.map { it.url } + listOfNotNull(game.portraitUrl))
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
            // Another game starts without a fade, because its picture shows another person.
            key(game.key) {
                FadingPicture(
                    Picture(
                        path = level?.url ?: game.portraitUrl.orEmpty(),
                        description = if (level == null) "Original portrait revealed after finishing the game."
                        else "Detail level ${level.level} of ${game.maxGuesses}. Identify the person.",
                        guessesUsed = game.guessesUsed,
                    ),
                )
            }
            if (showCaption) {
                Caption(
                    if (level == null) "Original portrait" else "Detail ${level.level} / ${game.maxGuesses}",
                    game.creditsUrl,
                )
            }
        }
    }
}

private data class Picture(val path: String, val description: String, val guessesUsed: Int)

/** Fades from one picture of a game to the next. The old one stays until the new one is loaded, but not for long. */
@Composable
private fun FadingPicture(picture: Picture) {
    val context = LocalPlatformContext.current
    var shown by remember { mutableStateOf(picture) }
    LaunchedEffect(picture) {
        withTimeoutOrNull(MAX_WAIT_MS) {
            SingletonImageLoader.get(context).execute(imageRequest(context, picture.path))
        }
        shown = picture
    }
    AnimatedContent(
        shown,
        transitionSpec = {
            val isAfterGuess = initialState.guessesUsed != targetState.guessesUsed
            // The old picture stays opaque below the new one, so that the background does not shine through.
            ContentTransform(
                fadeIn(tween(if (isAfterGuess) GUESS_FADE_MS else FADE_MS)),
                ExitTransition.KeepUntilTransitionsFinished,
                sizeTransform = null,
            )
        },
    ) { MosaicImage(it.path, it.description) }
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

/** Loads images before they are shown. */
@Composable
fun PreloadImages(paths: List<String>) {
    val context = LocalPlatformContext.current
    LaunchedEffect(paths) {
        val imageLoader = SingletonImageLoader.get(context)
        for (path in paths) {
            imageLoader.enqueue(imageRequest(context, path))
        }
    }
}

private fun imageRequest(context: PlatformContext, path: String) =
    ImageRequest.Builder(context).data(absoluteUrl(path)).build()

fun absoluteUrl(path: String) = BuildConfig.BASE_URL + path
