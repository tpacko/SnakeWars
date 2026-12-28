package com.tpa.snakewars

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.tpa.snakewars.ui.GameScreen
import com.tpa.snakewars.ui.JoinScreen
import com.tpa.snakewars.ui.MenuScreen
import com.tpa.snakewars.ui.SnakeWarsTheme

class MainActivity : ComponentActivity() {
    private val model: SnakeWarsModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        setContent {
            SnakeWarsTheme {
                when (val screen = model.screen) {
                    Screen.Menu -> MenuScreen(model.playerName, model::rename, model.problem, onHost = model::host, onJoin = model::findGames)
                    Screen.Join -> {
                        BackHandler(onBack = model::leave)
                        val games by model.games.collectAsState()
                        JoinScreen(games, onJoin = model::join, onBack = model::leave)
                    }
                    is Screen.Game -> GameScreen(screen, onLeave = model::leave, onUnreachable = model::unreachable)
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
        if (hasFocus) goFullscreen() // The keyboard and dialogs bring the system bars back.
    }

    private fun goFullscreen() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}
