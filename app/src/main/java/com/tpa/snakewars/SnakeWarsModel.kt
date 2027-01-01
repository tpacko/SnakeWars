package com.tpa.snakewars

import android.app.Application
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tpa.snakewars.core.GameServer
import com.tpa.snakewars.core.Records
import com.tpa.snakewars.core.lanAddresses
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.concurrent.thread

sealed interface Screen {
    data object Menu : Screen
    data object Join : Screen
    data class Game(val url: String, val hosting: Boolean) : Screen
}

class SnakeWarsModel(application: Application) : AndroidViewModel(application) {
    var screen by mutableStateOf<Screen>(Screen.Menu)
        private set

    /** What went wrong last, as a string resource. */
    var problem by mutableStateOf<Int?>(null)
        private set

    private val settings = application.getSharedPreferences("settings", Context.MODE_PRIVATE)
    var playerName by mutableStateOf(settings.getString(NAME, "").orEmpty())
        private set

    private val announcer = GameAnnouncer(application)
    private val finder = GameFinder(application)
    val games = finder.games
    private val records = Records(File(application.filesDir, "records.json"))

    private var server: GameServer? = null
    private var starting = false

    fun rename(name: String) {
        playerName = name.take(MAX_NAME_LENGTH)
        settings.edit { putString(NAME, playerName) }
    }

    fun host() = host(UUID.randomUUID().toString())

    /** Nobody plays on the TV itself, so the first player decides when to start. */
    fun hostOnTv() = host(hostKey = null)

    private fun host(hostKey: String?) {
        if (starting) return
        starting = true
        problem = null
        viewModelScope.launch {
            val newServer = GameServer(hostKey, records = records)
            try {
                val (port, address) = withContext(Dispatchers.IO) { newServer.start() to lanAddresses().firstOrNull() }
                server = newServer
                announcer.start(playerName.ifBlank { deviceName() }.trim(), port, address)
                val page = "http://127.0.0.1:$port"
                screen = Screen.Game(if (hostKey == null) tvPageUrl(page) else pageUrl(page, playerName, hostKey), hosting = true)
            } catch (e: Exception) {
                Log.e("SnakeWars", "Hosting failed", e)
                thread { newServer.stop() }
                problem = R.string.problem_hosting
            } finally {
                starting = false
            }
        }
    }

    fun findGames() {
        problem = null
        finder.start()
        screen = Screen.Join
    }

    fun join(url: String) {
        finder.stop()
        screen = Screen.Game(pageUrl(url, playerName), hosting = false)
    }

    fun unreachable() {
        leave()
        problem = R.string.problem_unreachable
    }

    fun leave() {
        problem = null
        finder.stop()
        stopHosting()
        screen = Screen.Menu
    }

    /** While the host does something else, the game waits for them. */
    fun setInForeground(inForeground: Boolean) {
        server?.setPaused(!inForeground)
    }

    private fun stopHosting() {
        announcer.stop()
        val old = server ?: return
        server = null
        thread { old.stop() } // Takes a moment, so not on the main thread.
    }

    private fun deviceName(): String =
        Settings.Global.getString(getApplication<Application>().contentResolver, Settings.Global.DEVICE_NAME)
            ?.ifBlank { null } ?: Build.MODEL

    override fun onCleared() {
        finder.stop()
        stopHosting()
    }

    private companion object {
        const val NAME = "name"

        /** As much as the host accepts. */
        const val MAX_NAME_LENGTH = 12
    }
}
