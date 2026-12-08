package com.kasir.pos

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

fun crc16(s: String): String {
    var c = 0xFFFF
    for (b in s.toByteArray()) {
        c = c xor ((b.toInt() and 0xFF) shl 8)
        repeat(8) { c = if ((c and 0x8000) != 0) (c shl 1) xor 0x1021 else c shl 1; c = c and 0xFFFF }
    }
    return "%04X".format(c)
}

/** Ubah QRIS statis (tag 01 = 11) menjadi dinamis dengan nominal (tag 54), hitung ulang CRC (tag 63). */
fun qrisDynamic(payload: String, amount: Long): String {
    val tags = mutableListOf<Pair<String, String>>()
    var i = 0
    while (i + 4 <= payload.length) {
        val id = payload.substring(i, i + 2)
        val len = payload.substring(i + 2, i + 4).toInt()
        tags.add(id to payload.substring(i + 4, i + 4 + len))
        i += 4 + len
    }
    val out = tags.filter { it.first != "63" && it.first != "54" }.map { if (it.first == "01") it.first to "12" else it }.toMutableList()
    val at = out.indexOfFirst { it.first == "58" }.let { if (it < 0) out.size else it }
    out.add(at, "54" to amount.toString())
    val body = out.joinToString("") { it.first + "%02d".format(it.second.length) + it.second } + "6304"
    return body + crc16(body)
}

fun qrBitmap(text: String, size: Int = 720): ImageBitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val px = IntArray(size * size) { if (m[it % size, it / size]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
}
