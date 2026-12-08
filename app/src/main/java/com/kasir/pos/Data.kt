package com.kasir.pos

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.security.MessageDigest

@Entity(tableName = "users", indices = [Index("username", unique = true)])
data class User(@PrimaryKey(autoGenerate = true) val id: Long = 0, val username: String, val name: String, val hash: String, val role: String) // ADMIN | KASIR

@Entity(tableName = "products", indices = [Index("barcode", unique = true)])
data class Product(@PrimaryKey(autoGenerate = true) val id: Long = 0, val barcode: String, val name: String, val price: Long, val stock: Int)

@Entity(tableName = "sales")
data class Sale(@PrimaryKey(autoGenerate = true) val id: Long = 0, val time: Long, val cashier: String, val total: Long, val paid: Long, val method: String)

@Entity(tableName = "sale_items", indices = [Index("saleId")])
data class SaleItem(@PrimaryKey(autoGenerate = true) val id: Long = 0, val saleId: Long, val barcode: String, val name: String, val price: Long, val qty: Int)

data class CartLine(val p: Product, val qty: Int)

@Dao
abstract class PosDao {
    @Query("SELECT * FROM users WHERE username=:u LIMIT 1") abstract suspend fun user(u: String): User?
    @Query("SELECT COUNT(*) FROM users") abstract suspend fun userCount(): Int
    @Query("SELECT * FROM users ORDER BY username") abstract fun users(): Flow<List<User>>
    @Insert abstract suspend fun addUser(u: User)
    @Delete abstract suspend fun delUser(u: User)

    @Query("SELECT * FROM products ORDER BY name") abstract fun products(): Flow<List<Product>>
    @Query("SELECT * FROM products WHERE barcode=:b LIMIT 1") abstract suspend fun byBarcode(b: String): Product?
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun saveProduct(p: Product)
    @Delete abstract suspend fun delProduct(p: Product)
    @Query("UPDATE products SET stock=stock-:q WHERE barcode=:b") abstract suspend fun reduce(b: String, q: Int)

    @Insert abstract suspend fun addSale(s: Sale): Long
    @Insert abstract suspend fun addItems(i: List<SaleItem>)
    @Query("SELECT * FROM sales ORDER BY time DESC") abstract fun sales(): Flow<List<Sale>>
    @Query("SELECT * FROM sale_items WHERE saleId=:id") abstract suspend fun items(id: Long): List<SaleItem>

    @Transaction
    open suspend fun checkout(s: Sale, l: List<CartLine>): Long {
        val id = addSale(s)
        addItems(l.map { SaleItem(saleId = id, barcode = it.p.barcode, name = it.p.name, price = it.p.price, qty = it.qty) })
        l.forEach { reduce(it.p.barcode, it.qty) }
        return id
    }
}

@Database(entities = [User::class, Product::class, Sale::class, SaleItem::class], version = 1, exportSchema = false)
abstract class Db : RoomDatabase() {
    abstract fun dao(): PosDao
    companion object {
        @Volatile private var i: Db? = null
        fun get(c: Context): Db = i ?: synchronized(this) {
            i ?: Room.databaseBuilder(c.applicationContext, Db::class.java, "pos.db").build().also { i = it }
        }
    }
}

fun sha(s: String): String = MessageDigest.getInstance("SHA-256").digest(("pos-salt:$s").toByteArray()).joinToString("") { "%02x".format(it) }
