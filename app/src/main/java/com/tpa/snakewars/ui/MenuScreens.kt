package com.tpa.snakewars.ui

import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.tpa.snakewars.FoundGame
import com.tpa.snakewars.R
import com.tpa.snakewars.gameUrl

@Composable
fun MenuScreen(name: String, onRename: (String) -> Unit, @StringRes problem: Int?, onHost: () -> Unit, onJoin: () -> Unit) {
    val focus = LocalFocusManager.current
    SideBySide {
        Wordmark(Modifier.weight(1.15f))
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = onRename,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.your_name)) },
                singleLine = true,
                shape = CircleShape,
                textStyle = MaterialTheme.typography.titleMedium,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            )
            Button(onHost, Modifier.fillMaxWidth().height(56.dp)) {
                Text(stringResource(R.string.host), style = MaterialTheme.typography.titleMedium)
            }
            OutlinedButton(onJoin, Modifier.fillMaxWidth().height(56.dp), border = BorderStroke(2.dp, Chalkboard.Edge)) {
                Text(stringResource(R.string.join), color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.titleMedium)
            }
            Text(
                stringResource(problem ?: R.string.menu_hint),
                color = if (problem != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
fun JoinScreen(games: List<FoundGame>, onJoin: (url: String) -> Unit, onBack: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    var wrong by rememberSaveable { mutableStateOf(false) }
    val joinTyped = {
        val url = gameUrl(typed)
        if (url == null) wrong = true else onJoin(url)
    }
    SideBySide {
        Column(Modifier.weight(1.15f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(if (games.isEmpty()) R.string.looking else R.string.found),
                color = MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.headlineSmall,
            )
            if (games.isEmpty()) {
                Text(
                    stringResource(R.string.looking_hint),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(games, key = { it.name }) { game ->
                    Text(
                        stringResource(R.string.game_of, game.name),
                        Modifier
                            .fillMaxWidth()
                            .clip(CircleShape)
                            .background(Chalkboard.Surround)
                            .clickable { onJoin(game.url) }
                            .padding(horizontal = 24.dp, vertical = 16.dp),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = typed,
                onValueChange = { typed = it; wrong = false },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.address)) },
                supportingText = { Text(stringResource(if (wrong) R.string.address_wrong else R.string.address_hint)) },
                isError = wrong,
                singleLine = true,
                shape = CircleShape,
                textStyle = MaterialTheme.typography.bodyLarge,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { joinTyped() }),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = joinTyped, enabled = typed.isNotBlank()) { Text(stringResource(R.string.join_typed)) }
                TextButton(onBack) { Text(stringResource(R.string.back)) }
            }
        }
    }
}

@Composable
private fun SideBySide(content: @Composable RowScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .paint(painterResource(R.drawable.board), contentScale = ContentScale.Crop)
            .safeDrawingPadding()
            .imePadding()
            .padding(horizontal = 32.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier.widthIn(max = 1000.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(56.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** The name, written by two snakes. The same strokes as in index.html. */
@Composable
private fun Wordmark(modifier: Modifier = Modifier) {
    val name = stringResource(R.string.app_name)
    val snake = remember { strokes(SNAKE) }
    val wars = remember { strokes(WARS) }
    val drawn = remember { Animatable(0f) }
    LaunchedEffect(drawn) { drawn.animateTo(1f, tween(900, easing = LinearEasing)) }
    Canvas(modifier.aspectRatio(WIDTH / HEIGHT).semantics { contentDescription = name }) {
        scale(size.width / WIDTH, pivot = Offset.Zero) {
            write(snake, Chalkboard.Lemon, drawn.value)
            write(wars, Chalkboard.Coral, drawn.value)
        }
    }
}

/** Each stroke on its own, because only a single line can be measured. */
private fun strokes(path: String) = path.split(Regex("(?=M)")).filter { it.isNotEmpty() }.map { stroke ->
    PathMeasure().apply { setPath(PathParser().parsePathString(stroke).toPath(), forceClosed = false) }
}

/** Draws the strokes one after another, each starting while the one before it is still being drawn. */
private fun DrawScope.write(strokes: List<PathMeasure>, color: Color, progress: Float) {
    val pen = Stroke(width = 10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val overlapping = strokes.size + 2f
    strokes.forEachIndexed { index, stroke ->
        val done = ((progress * overlapping - index) / 3f).coerceIn(0f, 1f)
        if (done == 0f) return@forEachIndexed
        val part = Path().also { stroke.getSegment(0f, stroke.length * done, it) }
        drawPath(part, color, style = pen)
    }
}

private const val WIDTH = 438f
private const val HEIGHT = 82f
private const val SNAKE = "M42 20C36 9 10 8 10 25C10 42 44 36 44 54C44 73 14 74 8 60" +
    "M58 70V32M58 46C62 28 88 26 88 46V70" +
    "M134 33V70M134 52C134 25 102 25 102 51C102 77 134 77 134 52" +
    "M150 10V70M176 32L151 54M160 47L178 70" +
    "M190 51H222C222 24 189 24 189 51C189 75 214 76 221 62"
private const val WARS = "M238 12L252 70L268 26L284 70L298 12" +
    "M344 33V70M344 52C344 25 312 25 312 51C312 77 344 77 344 52" +
    "M360 70V32M360 50C362 35 372 30 382 33" +
    "M427 38C420 28 400 29 400 41C400 54 429 48 429 60C429 73 404 74 398 64"

@Preview(widthDp = 844, heightDp = 390)
@Composable
private fun MenuPreview() = SnakeWarsTheme { MenuScreen("Ann", {}, null, {}, {}) }

@Preview(widthDp = 844, heightDp = 390)
@Composable
private fun JoinPreview() = SnakeWarsTheme { JoinScreen(listOf(FoundGame("Ann", "")), {}, {}) }
