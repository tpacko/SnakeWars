package com.tpa.snakewars.core

import java.io.File

/** Hosts a game on this PC. Started by the Gradle task :core:runServer, which says where to keep the records. */
fun main(arguments: Array<String>) {
    val port = GameServer(hostKey = "dev", records = Records(arguments.firstOrNull()?.let(::File))).start()
    println("Host:   http://localhost:$port/?host=dev")
    println("Guests: " + lanAddresses().joinToString { "http://$it:$port" }.ifEmpty { "http://localhost:$port" })
    Thread.currentThread().join()
}
