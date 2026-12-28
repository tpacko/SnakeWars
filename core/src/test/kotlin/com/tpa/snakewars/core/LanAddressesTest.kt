package com.tpa.snakewars.core

import org.junit.Assert.assertEquals
import org.junit.Test

class LanAddressesTest {
    @Test
    fun mobileDataAndVpnAddressesAreLeftOut() {
        val candidates = listOf("rmnet_data0" to "10.20.30.40", "tun0" to "10.8.0.2", "wlan0" to "192.168.1.23", "ccmni1" to "10.1.1.1")
        assertEquals(listOf("192.168.1.23"), usableAddresses(candidates))
    }

    @Test
    fun virtualAdaptersOnAPcAreLeftOut() {
        val candidates = listOf(
            "Hyper-V Virtual Ethernet Adapter" to "172.23.16.1",
            "VirtualBox Host-Only Ethernet Adapter" to "192.168.56.1",
            "VMware Virtual Ethernet Adapter for VMnet8" to "192.168.80.1",
            "Realtek PCIe GbE Family Controller" to "192.168.0.7",
            "Intel(R) Wi-Fi 6 AX201 160MHz" to "192.168.0.53",
        )
        assertEquals(listOf("192.168.0.53", "192.168.0.7"), usableAddresses(candidates))
    }

    @Test
    fun publicAddressesAreLeftOut() {
        assertEquals(listOf("172.16.0.9"), usableAddresses(listOf("eth0" to "8.8.8.8", "eth1" to "172.16.0.9")))
    }

    @Test
    fun wifiComesBeforeOtherNetworks() {
        val candidates = listOf("eth0" to "10.0.0.5", "wlan0" to "192.168.1.23", "ap0" to "192.168.43.1")
        assertEquals(listOf("192.168.1.23", "192.168.43.1", "10.0.0.5"), usableAddresses(candidates))
    }
}
