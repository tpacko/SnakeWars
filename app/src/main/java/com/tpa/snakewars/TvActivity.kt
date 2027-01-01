package com.tpa.snakewars

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tpa.snakewars.ui.GameScreen
import com.tpa.snakewars.ui.SnakeWarsTheme

/** The app on a TV. There is nothing to choose: it hosts a game right away and shows it, and everyone plays on their phone. */
class TvActivity : ComponentActivity() {
    private val model: SnakeWarsModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (model.screen == Screen.Menu && model.problem == null) model.hostOnTv()
        setContent {
            SnakeWarsTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), Alignment.Center) {
                    val screen = model.screen
                    val problem = model.problem
                    if (screen is Screen.Game) {
                        GameScreen(screen, onLeave = ::finish, onUnreachable = model::unreachable, leavingMeans = R.string.leave_tv_detail)
                    } else if (problem != null) {
                        Problem(problem, onRetry = model::hostOnTv)
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        model.setInForeground(true)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) model.setInForeground(false)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) goFullscreen()
    }
}

@Composable
private fun Problem(@StringRes problem: Int, onRetry: () -> Unit) {
    val button = remember { FocusRequester() }
    LaunchedEffect(button) { button.requestFocus() }
    Column(Modifier.widthIn(max = 560.dp), Arrangement.spacedBy(24.dp), Alignment.CenterHorizontally) {
        Text(
            stringResource(problem),
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Button(onRetry, Modifier.focusRequester(button)) {
            Text(stringResource(R.string.try_again), style = MaterialTheme.typography.titleMedium)
        }
    }
}
