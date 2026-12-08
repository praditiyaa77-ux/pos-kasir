package com.kasir.pos

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class VM(private val app: Application) : AndroidViewModel(app) {
    private val dao = Db.get(app).dao()
    private val prefs = app.getSharedPreferences("pos", 0)

    var user by mutableStateOf<User?>(null)
    val cart = mutableStateListOf<CartLine>()
    var storeName by mutableStateOf(prefs.getString("store", "Toko Saya")!!)
    var qris by mutableStateOf(prefs.getString("qris_payload", "")!!)
    var printerMac by mutableStateOf(prefs.getString("printer", "")!!)

    val products = dao.products().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val sales = dao.sales().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val users = dao.users().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val total: Long get() = cart.sumOf { it.p.price * it.qty }

    init {
        viewModelScope.launch {
            if (dao.userCount() == 0) dao.addUser(User(username = "admin", name = "Admin", hash = sha("admin123"), role = "ADMIN"))
        }
    }

    fun login(u: String, p: String, cb: (Boolean) -> Unit) = viewModelScope.launch {
        val x = dao.user(u)
        if (x != null && x.hash == sha(p)) { user = x; cb(true) } else cb(false)
    }
    fun logout() { user = null; cart.clear() }

    fun setStore(v: String) { storeName = v; prefs.edit().putString("store", v).apply() }
    fun saveQris(v: String) { qris = v; prefs.edit().putString("qris_payload", v).apply() }
    fun setPrinter(v: String) { printerMac = v; prefs.edit().putString("printer", v).apply() }

    fun add(p: Product): String? {
        val i = cart.indexOfFirst { it.p.id == p.id }
        val n = (if (i >= 0) cart[i].qty else 0) + 1
        if (n > p.stock) return "Stok ${p.name} tidak cukup"
        if (i >= 0) cart[i] = CartLine(p, n) else cart.add(CartLine(p, 1))
        return null
    }
    fun dec(i: Int) { val l = cart[i]; if (l.qty <= 1) cart.removeAt(i) else cart[i] = l.copy(qty = l.qty - 1) }

    fun addByCode(code: String, msg: (String) -> Unit) = viewModelScope.launch {
        val p = dao.byBarcode(code.trim())
        if (p == null) msg("Produk tidak ditemukan: $code") else add(p)?.let(msg)
    }

    fun checkout(paid: Long, method: String, done: (Sale, List<SaleItem>) -> Unit) {
        val lines = cart.toList()
        if (lines.isEmpty()) return
        val s = Sale(time = System.currentTimeMillis(), cashier = user!!.name, total = total, paid = paid, method = method)
        viewModelScope.launch {
            val id = dao.checkout(s, lines)
            val items = dao.items(id)
            cart.clear()
            done(s.copy(id = id), items)
        }
    }
    fun saleItems(id: Long, cb: (List<SaleItem>) -> Unit) = viewModelScope.launch { cb(dao.items(id)) }

    fun saveProduct(p: Product) = viewModelScope.launch { dao.saveProduct(p) }
    fun delProduct(p: Product) = viewModelScope.launch { dao.delProduct(p) }
    fun addUser(u: String, n: String, pw: String, role: String, msg: (String) -> Unit) = viewModelScope.launch {
        if (dao.user(u) != null) msg("Username sudah dipakai") else dao.addUser(User(username = u, name = n, hash = sha(pw), role = role))
    }
    fun delUser(u: User) = viewModelScope.launch { if (u.id != user?.id) dao.delUser(u) }

    fun print(text: String, msg: (String) -> Unit) {
        if (printerMac.isBlank()) { msg("Printer belum dipilih (Setelan)"); return }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { printBt(app, printerMac, text) }
                .onSuccess { msg("Struk dicetak") }
                .onFailure { msg("Gagal cetak: ${it.message}") }
        }
    }
}
