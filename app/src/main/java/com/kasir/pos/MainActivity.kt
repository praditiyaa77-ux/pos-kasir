package com.kasir.pos

import android.Manifest
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize()) { App() } } }
    }
}

@Composable fun App() { val vm: VM = viewModel(); if (vm.user == null) Login(vm) else Home(vm) }

@Composable fun Login(vm: VM) {
    var u by remember { mutableStateOf("") }; var p by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.Center) {
        Text("POS Kasir", style = MaterialTheme.typography.headlineLarge)
        Text("Login awal: admin / admin123 (segera ganti)")
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(u, { u = it }, Modifier.fillMaxWidth(), label = { Text("Username") }, singleLine = true)
        OutlinedTextField(p, { p = it }, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
        if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
        Button({ vm.login(u.trim(), p) { ok -> err = if (ok) "" else "Username/password salah" } }, Modifier.fillMaxWidth().padding(top = 12.dp)) { Text("Masuk") }
    }
}

@Composable fun Home(vm: VM) {
    val admin = vm.user!!.role == "ADMIN"
    val tabs = if (admin) listOf("Kasir", "Produk", "Laporan", "Setelan") else listOf("Kasir", "Laporan")
    var t by remember { mutableIntStateOf(0) }
    Scaffold(bottomBar = { NavigationBar { tabs.forEachIndexed { i, n -> NavigationBarItem(t == i, { t = i }, {}, label = { Text(n) }) } } }) { pad ->
        Box(Modifier.padding(pad)) {
            when (tabs[t]) { "Kasir" -> Kasir(vm); "Produk" -> Produk(vm); "Laporan" -> Laporan(vm); else -> Setelan(vm) }
        }
    }
}

@Composable fun Kasir(vm: VM) {
    var code by remember { mutableStateOf("") }; var scan by remember { mutableStateOf(false) }
    var pay by remember { mutableStateOf(false) }; var msg by remember { mutableStateOf("") }
    var done by remember { mutableStateOf<Pair<Sale, List<SaleItem>>?>(null) }
    val prod by vm.products.collectAsState()
    val shown = if (code.isBlank()) prod else prod.filter { it.name.contains(code, true) || it.barcode.contains(code) }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(code, { code = it }, Modifier.weight(1f), label = { Text("Cari nama / barcode") }, singleLine = true)
            Spacer(Modifier.width(6.dp)); Button({ scan = true }) { Text("Scan") }
            Spacer(Modifier.width(6.dp)); Button({ vm.addByCode(code) { msg = it }; code = "" }) { Text("+") }
        }
        if (msg.isNotEmpty()) Text(msg, color = MaterialTheme.colorScheme.error)
        Text("Pilih produk (ketuk untuk tambah)", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
        if (prod.isEmpty()) Text("Belum ada produk. Tambahkan di tab Produk.")
        LazyColumn(Modifier.weight(1f)) {
            items(shown) { p ->
                Column(Modifier.fillMaxWidth().clickable { msg = vm.add(p) ?: "" }.padding(vertical = 8.dp)) {
                    Text(p.name); Text("${rp(p.price)} • stok ${p.stock}", style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider()
            }
        }
        Text("Keranjang", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
        LazyColumn(Modifier.heightIn(max = 180.dp)) {
            itemsIndexed(vm.cart) { i, l ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(l.p.name); Text(rp(l.p.price) + " x " + l.qty + " = " + rp(l.p.price * l.qty)) }
                    OutlinedButton({ vm.dec(i) }) { Text("-") }
                    Spacer(Modifier.width(4.dp)); OutlinedButton({ msg = vm.add(l.p) ?: "" }) { Text("+") }
                }
            }
        }
        Text("Total: ${rp(vm.total)}", style = MaterialTheme.typography.headlineSmall)
        Button({ pay = true }, Modifier.fillMaxWidth(), enabled = vm.cart.isNotEmpty()) { Text("Bayar") }
    }
    if (scan) Scanner({ scan = false; vm.addByCode(it) { m -> msg = m } }, { scan = false })
    if (pay) Pay(vm, { pay = false }) { s, i -> pay = false; done = s to i }
    done?.let { (s, i) -> ReceiptDialog(vm, receipt(vm.storeName, s, i)) { done = null } }
}

@Composable fun Pay(vm: VM, onClose: () -> Unit, onDone: (Sale, List<SaleItem>) -> Unit) {
    val ctx = LocalContext.current; val total = vm.total
    var m by remember { mutableStateOf("TUNAI") }; var paid by remember { mutableStateOf("") }
    val bmp = remember(vm.qris, total) { if (vm.qris.isBlank()) null else runCatching { qrBitmap(qrisDynamic(vm.qris, total)) }.getOrNull() }
    val p = if (m == "QRIS") total else paid.toLongOrNull() ?: 0L
    AlertDialog(onDismissRequest = onClose, title = { Text("Total ${rp(total)}") }, text = {
        Column {
            Row { listOf("TUNAI", "QRIS").forEach { FilterChip(m == it, { m = it }, { Text(it) }); Spacer(Modifier.width(8.dp)) } }
            if (m == "TUNAI") {
                OutlinedTextField(paid, { paid = it.filter(Char::isDigit) }, label = { Text("Uang diterima") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text("Kembali: ${rp(maxOf(0L, p - total))}")
            } else {
                if (bmp != null) Image(bmp, "QRIS", Modifier.fillMaxWidth().height(280.dp)) else Text("QRIS toko belum diatur (menu Setelan).")
                Text("Nominal sudah otomatis ${rp(total)}. Konfirmasi setelah dana masuk.")
            }
        }
    }, confirmButton = { Button({ vm.checkout(p, m, onDone) }, enabled = p >= total && total > 0) { Text(if (m == "QRIS") "Sudah dibayar" else "Selesai") } },
        dismissButton = { TextButton(onClose) { Text("Batal") } })
}

@Composable fun ReceiptDialog(vm: VM, text: String, onClose: () -> Unit) {
    var m by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onClose, title = { Text("Struk") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(text, fontFamily = FontFamily.Monospace); if (m.isNotEmpty()) Text(m)
        }
    }, confirmButton = { Button({ vm.print(text) { m = it } }) { Text("Cetak") } }, dismissButton = { TextButton(onClose) { Text("Tutup") } })
}

@Composable fun Produk(vm: VM) {
    val prod by vm.products.collectAsState()
    var edit by remember { mutableStateOf<Product?>(null) }; var show by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Button({ edit = null; show = true }, Modifier.fillMaxWidth()) { Text("Tambah produk") }
        LazyColumn {
            items(prod) { p ->
                Row(Modifier.fillMaxWidth().clickable { edit = p; show = true }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(p.name); Text("${p.barcode} • ${rp(p.price)} • stok ${p.stock}") }
                    TextButton({ vm.delProduct(p) }) { Text("Hapus") }
                }
            }
        }
    }
    if (show) ProductForm(edit, vm, { show = false })
}

@Composable fun ProductForm(p: Product?, vm: VM, onClose: () -> Unit) {
    var bc by remember { mutableStateOf(p?.barcode ?: "") }; var n by remember { mutableStateOf(p?.name ?: "") }
    var pr by remember { mutableStateOf(p?.price?.toString() ?: "") }; var st by remember { mutableStateOf(p?.stock?.toString() ?: "") }
    var scan by remember { mutableStateOf(false) }
    val num = KeyboardOptions(keyboardType = KeyboardType.Number)
    AlertDialog(onDismissRequest = onClose, title = { Text(if (p == null) "Produk baru" else "Edit produk") }, text = {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(bc, { bc = it }, Modifier.weight(1f), label = { Text("Barcode") }, singleLine = true)
                TextButton({ scan = true }) { Text("Scan") }
            }
            OutlinedTextField(n, { n = it }, label = { Text("Nama") }, singleLine = true)
            OutlinedTextField(pr, { pr = it.filter(Char::isDigit) }, label = { Text("Harga") }, singleLine = true, keyboardOptions = num)
            OutlinedTextField(st, { st = it.filter(Char::isDigit) }, label = { Text("Stok") }, singleLine = true, keyboardOptions = num)
        }
    }, confirmButton = {
        Button({ vm.saveProduct(Product(p?.id ?: 0, bc.trim(), n.trim(), pr.toLongOrNull() ?: 0, st.toIntOrNull() ?: 0)); onClose() }, enabled = bc.isNotBlank() && n.isNotBlank()) { Text("Simpan") }
    }, dismissButton = { TextButton(onClose) { Text("Batal") } })
    if (scan) Scanner({ bc = it; scan = false }, { scan = false })
}

@Composable fun Laporan(vm: VM) {
    val all by vm.sales.collectAsState()
    val admin = vm.user!!.role == "ADMIN"
    val list = if (admin) all else all.filter { it.cashier == vm.user!!.name }
    val today = SimpleDateFormat("yyyyMMdd", Locale.US).let { f -> val d = f.format(Date()); list.filter { f.format(Date(it.time)) == d } }
    var view by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Text("Hari ini: ${today.size} transaksi • ${rp(today.sumOf { it.total })}", style = MaterialTheme.typography.titleMedium)
        LazyColumn {
            items(list) { s ->
                Row(Modifier.fillMaxWidth().clickable { vm.saleItems(s.id) { view = receipt(vm.storeName, s, it) } }.padding(vertical = 8.dp)) {
                    Column(Modifier.weight(1f)) { Text("#${s.id} • ${s.cashier} • ${s.method}"); Text(SimpleDateFormat("dd/MM HH:mm", Locale.US).format(Date(s.time))) }
                    Text(rp(s.total))
                }
            }
        }
    }
    view?.let { ReceiptDialog(vm, it) { view = null } }
}

@Composable fun Setelan(vm: VM) {
    val ctx = LocalContext.current
    val users by vm.users.collectAsState()
    var msg by remember { mutableStateOf("") }; var pick by remember { mutableStateOf(false) }; var addU by remember { mutableStateOf(false) }
    val img = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) {
            val sc = BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build())
            sc.process(InputImage.fromFilePath(ctx, u))
                .addOnSuccessListener { r ->
                    val v = r.firstOrNull { it.rawValue?.startsWith("000201") == true }?.rawValue
                    if (v != null) { vm.saveQris(v); msg = "QRIS tersimpan permanen" } else msg = "QR tidak terbaca / bukan QRIS. Pakai gambar yang jelas."
                }
                .addOnFailureListener { msg = "Gagal membaca gambar" }
        }
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) pick = true else msg = "Izin Bluetooth ditolak" }
    LazyColumn(Modifier.fillMaxSize().padding(12.dp)) {
        item {
            OutlinedTextField(vm.storeName, { vm.setStore(it) }, Modifier.fillMaxWidth(), label = { Text("Nama toko (di struk)") }, singleLine = true)
            Button({ img.launch(arrayOf("image/*")) }, Modifier.fillMaxWidth().padding(top = 8.dp)) { Text(if (vm.qris.isEmpty()) "Upload QRIS toko (sekali saja)" else "QRIS tersimpan ✓ (ketuk untuk ganti)") }
            Button({ if (Build.VERSION.SDK_INT >= 31) perm.launch(Manifest.permission.BLUETOOTH_CONNECT) else pick = true }, Modifier.fillMaxWidth()) {
                Text(if (vm.printerMac.isEmpty()) "Pilih printer Bluetooth" else "Printer: ${vm.printerMac}")
            }
            if (msg.isNotEmpty()) Text(msg)
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Akun", style = MaterialTheme.typography.titleMedium)
            Button({ addU = true }) { Text("Tambah akun") }
        }
        items(users) { u ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${u.username} (${u.role})", Modifier.weight(1f))
                if (u.id != vm.user!!.id) TextButton({ vm.delUser(u) }) { Text("Hapus") }
            }
        }
        item { OutlinedButton({ vm.logout() }, Modifier.fillMaxWidth().padding(top = 16.dp)) { Text("Keluar") } }
    }
    if (pick) AlertDialog(onDismissRequest = { pick = false }, title = { Text("Printer terpasang (paired)") }, text = {
        Column { val l = bondedPrinters(ctx); if (l.isEmpty()) Text("Pasangkan printer di pengaturan Bluetooth HP dulu.")
            l.forEach { (n, mac) -> Text(n, Modifier.fillMaxWidth().clickable { vm.setPrinter(mac); pick = false }.padding(10.dp)) } }
    }, confirmButton = { TextButton({ pick = false }) { Text("Tutup") } })
    if (addU) AddUser(vm, { addU = false }) { msg = it }
}

@Composable fun AddUser(vm: VM, onClose: () -> Unit, msg: (String) -> Unit) {
    var u by remember { mutableStateOf("") }; var n by remember { mutableStateOf("") }; var p by remember { mutableStateOf("") }; var admin by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onClose, title = { Text("Akun baru") }, text = {
        Column {
            OutlinedTextField(u, { u = it }, label = { Text("Username") }, singleLine = true)
            OutlinedTextField(n, { n = it }, label = { Text("Nama") }, singleLine = true)
            OutlinedTextField(p, { p = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(admin, { admin = it }); Text("Admin") }
        }
    }, confirmButton = {
        Button({ vm.addUser(u.trim(), n.trim().ifEmpty { u.trim() }, p, if (admin) "ADMIN" else "KASIR", msg); onClose() }, enabled = u.isNotBlank() && p.length >= 4) { Text("Simpan") }
    }, dismissButton = { TextButton(onClose) { Text("Batal") } })
}
