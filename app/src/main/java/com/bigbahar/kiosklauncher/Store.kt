package com.bigbahar.kiosklauncher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** All persisted state. The exit code is only ever stored as a salted PBKDF2 hash. */
class Store(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("kiosk", Context.MODE_PRIVATE)

    val codeSet: Boolean get() = p.getString("hash", null) != null

    sealed class Attempt {
        object Ok : Attempt()
        object Bad : Attempt()
        class Locked(val ms: Long) : Attempt()
    }

    fun lockRemaining(): Long = (p.getLong("lockUntil", 0) - System.currentTimeMillis()).coerceAtLeast(0)

    fun tryCode(code: String): Attempt {
        val wait = lockRemaining()
        if (wait > 0) return Attempt.Locked(wait)
        val salt = p.getString("salt", null) ?: return Attempt.Bad
        if (hash(code, salt) == p.getString("hash", null)) {
            p.edit().putInt("fails", 0).apply()
            return Attempt.Ok
        }
        val fails = p.getInt("fails", 0) + 1
        val e = p.edit().putInt("fails", fails)
        if (fails >= 5) {
            // 30 s, doubling each further round of five, capped at 1 h.
            val round = (fails / 5 - 1).coerceAtMost(7)
            e.putLong("lockUntil", System.currentTimeMillis() + (30_000L shl round).coerceAtMost(3_600_000L))
        }
        e.apply()
        return if (fails >= 5) Attempt.Locked(lockRemaining()) else Attempt.Bad
    }

    fun setCode(code: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        p.edit().putString("salt", salt).putString("hash", hash(code, salt)).putInt("fails", 0).putLong("lockUntil", 0).apply()
    }

    private fun hash(code: String, saltHex: String): String {
        val salt = saltHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val k = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(code.toCharArray(), salt, 60_000, 256))
        return k.encoded.joinToString("") { "%02x".format(it) }
    }

    /** True after the owner entered the code: the launcher stays out of the way until its icon is opened. */
    var released: Boolean
        get() = p.getBoolean("released", false)
        set(v) = p.edit().putBoolean("released", v).apply()

    /** The owner chose to block through root ([Root]). */
    var useRoot: Boolean
        get() = p.getBoolean("useRoot", false)
        set(v) = p.edit().putBoolean("useRoot", v).apply()

    /** Shown on the exit card. Empty user id = taken from the device name; the tenant has a default. */
    var userId: String
        get() = p.getString("userId", "")!!
        set(v) = p.edit().putString("userId", v).apply()
    var tenantId: String
        get() = p.getString("tenantId", "mdm.jotit.io")!!
        set(v) = p.edit().putString("tenantId", v).apply()

    // ---- app slot overrides: slot id -> "component|userSerial"
    fun overrides(): Map<String, String> {
        val o = JSONObject(p.getString("overrides", "{}")!!)
        return o.keys().asSequence().associateWith { o.getString(it) }
    }
    fun setOverride(slot: String, value: String?) {
        val o = JSONObject(p.getString("overrides", "{}")!!)
        if (value == null) o.remove(slot) else o.put(slot, value)
        p.edit().putString("overrides", o.toString()).apply()
    }

    // ---- apps the owner added: id, label, "component|userSerial"
    class Custom(val id: String, val label: String, val app: String)
    fun customs(): List<Custom> {
        val a = JSONArray(p.getString("customs", "[]")!!)
        return (0 until a.length()).map { a.getJSONObject(it).let { o -> Custom(o.getString("id"), o.getString("label"), o.getString("app")) } }
    }
    fun addCustom(label: String, app: String) {
        val a = JSONArray(p.getString("customs", "[]")!!)
        a.put(JSONObject().put("id", "my" + java.util.UUID.randomUUID().toString().take(8)).put("label", label).put("app", app))
        p.edit().putString("customs", a.toString()).apply()
    }
    fun removeCustom(id: String) {
        val keep = customs().filter { it.id != id }
        p.edit().putString("customs", JSONArray(keep.map { JSONObject().put("id", it.id).put("label", it.label).put("app", it.app) }).toString()).apply()
    }

    // ---- updates
    var updateUrl: String
        get() = p.getString("updateUrl", "") ?: ""
        set(v) = p.edit().putString("updateUrl", v.trim()).apply()
    var autoUpdate: Boolean
        get() = p.getBoolean("autoUpdate", true)
        set(v) = p.edit().putBoolean("autoUpdate", v).apply()
    var latestCode: Long
        get() = p.getLong("latestCode", 0)
        set(v) = p.edit().putLong("latestCode", v).apply()
    var latestName: String
        get() = p.getString("latestName", "") ?: ""
        set(v) = p.edit().putString("latestName", v).apply()
    var lastCheck: Long
        get() = p.getLong("lastCheck", 0)
        set(v) = p.edit().putLong("lastCheck", v).apply()
    var updateNote: String
        get() = p.getString("updateNote", "") ?: ""
        set(v) = p.edit().putString("updateNote", v).apply()
}
