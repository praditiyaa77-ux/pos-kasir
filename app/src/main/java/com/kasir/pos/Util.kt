package com.kasir.pos

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import java.text.SimpleDateFormat
import java.util.*

fun rp(n: Long): String = "Rp" + String.format(Locale("id", "ID"), "%,d", n)

/** Struk teks untuk kertas thermal 58mm (32 karakter). */
fun receipt(store: String, s: Sale, items: List<SaleItem>): String {
    val w = 32
    val b = StringBuilder()
    fun c(t: String) { b.append(" ".repeat(maxOf(0, (w - t.length) / 2))).append(t).append('\n') }
    fun lr(l: String, r: String) { b.append(l.take(w - r.length - 1).padEnd(w - r.length)).append(r).append('\n') }
    val line = "-".repeat(w)
    c(store)
    c(SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(Date(s.time)))
    b.append("No: ${s.id}  Kasir: ${s.cashier}\n").append(line).append('\n')
    items.forEach { b.append(it.name.take(w)).append('\n'); lr("  ${it.qty} x ${rp(it.price)}", rp(it.price * it.qty)) }
    b.append(line).append('\n')
    lr("TOTAL", rp(s.total)); lr("Bayar (${s.method})", rp(s.paid)); lr("Kembali", rp(s.paid - s.total))
    b.append(line).append('\n'); c("Terima kasih")
    return b.toString()
}

/** Cetak ESC/POS lewat Bluetooth SPP. Panggil dari thread background. */
@SuppressLint("MissingPermission")
fun printBt(c: Context, mac: String, text: String) {
    val ad = c.getSystemService(BluetoothManager::class.java).adapter
    val sock = ad.getRemoteDevice(mac).createRfcommSocketToServiceRecord(UUID.fromString("00001101-0000-1000-8000-00805F9B34FB"))
    ad.cancelDiscovery()
    sock.connect()
    sock.outputStream.use {
        it.write(byteArrayOf(0x1B, 0x40))
        it.write(text.toByteArray(Charsets.US_ASCII))
        it.write("\n\n\n".toByteArray())
        it.flush()
    }
    Thread.sleep(500)
    sock.close()
}

@SuppressLint("MissingPermission")
fun bondedPrinters(c: Context): List<Pair<String, String>> =
    (c.getSystemService(BluetoothManager::class.java).adapter?.bondedDevices ?: emptySet()).map { "${it.name} (${it.address})" to it.address }
