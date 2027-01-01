package com.tpa.snakewars

import java.net.URLEncoder

private const val USUAL_PORT = 8080
private val ADDRESS = Regex("""(?:http://)?(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})(?::(\d{1,5}))?/?""")

/** The page that lets [name] play in the game at [address]. With the [hostKey], as its host. */
fun pageUrl(address: String, name: String, hostKey: String? = null): String {
    val page = "$address/?app=1&name=" + URLEncoder.encode(name.trim(), "UTF-8")
    return if (hostKey == null) page else "$page&host=$hostKey"
}

/** The page that shows the game on a TV to everyone in the room, without playing. */
fun tvPageUrl(address: String) = "$address/?tv"

/** Turns an address typed from the host's screen into the game's URL, or null if it isn't one. */
fun gameUrl(typed: String): String? {
    val parts = ADDRESS.matchEntire(typed.trim())?.groupValues?.drop(1) ?: return null
    val numbers = parts.take(4).map { it.toInt() }
    val port = parts[4].ifEmpty { "$USUAL_PORT" }.toInt()
    if (numbers.any { it > 255 } || port !in 1..65535) return null
    return "http://${numbers.joinToString(".")}:$port"
}
