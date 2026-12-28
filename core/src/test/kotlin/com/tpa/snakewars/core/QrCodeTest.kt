package com.tpa.snakewars.core

import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.decoder.Decoder
import org.junit.Assert.assertEquals
import org.junit.Test

class QrCodeTest {
    @Test
    fun theDrawnCodeReadsBackAsTheAddress() {
        val svg = qrSvg("http://192.168.1.23:8080")
        val size = Regex("""viewBox="0 0 (\d+) \d+"""").find(svg)!!.groupValues[1].toInt()
        val drawn = BitMatrix(size)
        for (run in Regex("""M(\d+) (\d+)h(\d+)""").findAll(svg.substringAfter("#0a2a25"))) {
            val (x, y, width) = run.destructured.toList().map(String::toInt)
            drawn.setRegion(x, y, width, 1)
        }
        // The decoder wants the bare code without its white border.
        val (left, top, width, height) = drawn.enclosingRectangle.toList()
        val bare = BitMatrix(width, height)
        for (y in 0 until height) for (x in 0 until width) if (drawn[left + x, top + y]) bare.set(x, y)
        assertEquals("http://192.168.1.23:8080", Decoder().decode(bare).text)
        assertEquals("scanners need a border of 4 modules", listOf(4, 4), listOf(left, top))
    }
}
