package com.tpa.snakewars.ui

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.view.ViewGroup
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import com.tpa.snakewars.R
import com.tpa.snakewars.Screen

/** The game itself: the same page that others open in their browser. */
@Composable
fun GameScreen(
    game: Screen.Game,
    onLeave: () -> Unit,
    onUnreachable: () -> Unit,
    @StringRes leavingMeans: Int? = if (game.hosting) R.string.leave_hosting_detail else null,
) {
    var asking by rememberSaveable { mutableStateOf(false) }
    var page by remember { mutableStateOf<WebView?>(null) }
    BackHandler { page?.evaluateJavascript(CLOSE_DIALOG) { closed -> if (closed != "true") asking = true } }
    FastWifi()

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding()) {
        AndroidView(
            factory = { context -> gameView(context, game.url, onUnreachable).also { page = it } },
            modifier = Modifier.fillMaxSize(),
            onRelease = WebView::destroy,
        )
    }
    if (asking) {
        val stay = remember { FocusRequester() }
        LaunchedEffect(stay) { stay.requestFocus() } // For a remote. It does nothing on a touch screen.
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(if (game.hosting) R.string.leave_hosting else R.string.leave)) },
            text = leavingMeans?.let { { Text(stringResource(it)) } },
            confirmButton = {
                TextButton(onLeave) { Text(stringResource(if (game.hosting) R.string.leave_hosting_yes else R.string.leave_yes)) }
            },
            dismissButton = { TextButton({ asking = false }, Modifier.focusRequester(stay)) { Text(stringResource(R.string.keep_playing)) } },
        )
    }
}

/** Closes the help or the records and says whether one of them was open. */
private const val CLOSE_DIALOG = "(() => { const open = document.querySelector('dialog[open]'); open?.close(); return !!open; })()"

@SuppressLint("SetJavaScriptEnabled") // The page comes from the game's own server.
private fun gameView(context: Context, url: String, onUnreachable: () -> Unit) = WebView(context).apply {
    // Without this, the page is told that its height is 0.
    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    keepScreenOn = true
    setBackgroundColor(Chalkboard.Surround.toArgb())
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.textZoom = 100
    settings.mediaPlaybackRequiresUserGesture = false // The tap was in the app's menu, not on the page.
    isVerticalScrollBarEnabled = false
    isHorizontalScrollBarEnabled = false
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) onUnreachable()
        }
    }
    loadUrl(url)
}

/** Keeps the Wi-Fi from napping between messages, which would make the snakes stutter. */
@Composable
private fun FastWifi() {
    val context = LocalContext.current
    val lock = remember {
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        context.applicationContext.getSystemService(WifiManager::class.java)
            .createWifiLock(mode, "SnakeWars:game")
            .apply { setReferenceCounted(false) }
    }
    DisposableEffect(lock) {
        lock.acquire()
        onDispose { lock.release() }
    }
}
