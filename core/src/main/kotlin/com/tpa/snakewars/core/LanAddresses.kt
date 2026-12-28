package com.tpa.snakewars.core

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

// Android names its networks like "wlan0", Windows like "Intel(R) Wi-Fi 6 AX201".
private val NOT_LOCAL = Regex("^(rmnet|ccmni|pdp|wwan|tun|tap|ppp|ipsec|dummy|docker|veth)|Hyper-V|VirtualBox|VMware", RegexOption.IGNORE_CASE)
private val WIFI = Regex("^(wlan|swlan|ap|softap|wifi)|Wi-Fi|Wireless", RegexOption.IGNORE_CASE)

/** This device's addresses that others on the same Wi-Fi or hotspot can reach, best first. */
fun lanAddresses(): List<String> = usableAddresses(
    NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { network -> network.inetAddresses.toList().filterIsInstance<Inet4Address>().map { network.displayName to it.hostAddress.orEmpty() } },
)

/** Takes pairs of network name and IPv4 address. */
internal fun usableAddresses(candidates: List<Pair<String, String>>): List<String> = candidates
    .filter { (network, address) -> !NOT_LOCAL.containsMatchIn(network) && InetAddress.getByName(address).isSiteLocalAddress }
    .sortedBy { (network, _) -> if (WIFI.containsMatchIn(network)) 0 else 1 }
    .map { (_, address) -> address }
