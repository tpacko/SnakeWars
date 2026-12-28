package com.tpa.snakewars.core

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** Draws [text] as a QR code: one unit per module, dark on white, with the border scanners need. */
internal fun qrSvg(text: String): String {
    val code = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 4))
    val runs = buildString {
        for (y in 0 until code.height) {
            var x = 0
            while (x < code.width) {
                val from = x
                while (x < code.width && code[x, y]) x++
                if (x > from) append("M$from ${y}h${x - from}v1H${from}z") else x++
            }
        }
    }
    val size = code.width
    return """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 $size $size" shape-rendering="crispEdges">""" +
        """<path fill="#fff" d="M0 0h${size}v${size}H0z"/><path fill="#0a2a25" d="$runs"/></svg>"""
}
