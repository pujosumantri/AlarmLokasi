package id.pujosumantri.alarmlokasi

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

val LOKAL_ID: Locale = Locale("id", "ID")

/** Satu rute: tujuan + cara memicu alarm. */
data class Rute(
    var id: Long = System.currentTimeMillis(),
    var nama: String = "",
    var lat: Double = 0.0,
    var lon: Double = 0.0,
    var mode: String = MODE_RADIUS,
    var titikNama: String = "",
    var titikLat: Double = 0.0,
    var titikLon: Double = 0.0,
    var radiusSiap: Int = 1000,
    var radiusTurun: Int = 300
) {
    val pakaiTitik: Boolean get() = mode == MODE_TITIK

    fun keterangan(): String =
        if (pakaiTitik) "Siap-siap setelah ${titikNama.ifBlank { "titik pemicu" }} · turun ${Geo.fmtJarak(radiusTurun.toDouble())}"
        else "Siap-siap ${Geo.fmtJarak(radiusSiap.toDouble())} · turun ${Geo.fmtJarak(radiusTurun.toDouble())}"

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("nama", nama)
        put("lat", lat)
        put("lon", lon)
        put("mode", mode)
        put("titikNama", titikNama)
        put("titikLat", titikLat)
        put("titikLon", titikLon)
        put("radiusSiap", radiusSiap)
        put("radiusTurun", radiusTurun)
    }

    companion object {
        const val MODE_RADIUS = "radius"
        const val MODE_TITIK = "titik"

        fun fromJson(o: JSONObject) = Rute(
            id = o.optLong("id", System.currentTimeMillis()),
            nama = o.optString("nama", ""),
            lat = o.optDouble("lat", 0.0),
            lon = o.optDouble("lon", 0.0),
            mode = o.optString("mode", MODE_RADIUS),
            titikNama = o.optString("titikNama", ""),
            titikLat = o.optDouble("titikLat", 0.0),
            titikLon = o.optDouble("titikLon", 0.0),
            radiusSiap = o.optInt("radiusSiap", 1000),
            radiusTurun = o.optInt("radiusTurun", 300)
        )
    }
}

/** Penyimpanan sederhana di SharedPreferences (JSON). */
object Store {
    private fun prefs(c: Context) = c.getSharedPreferences("alarmlokasi", Context.MODE_PRIVATE)

    fun favorit(c: Context): MutableList<Rute> {
        val arr = JSONArray(prefs(c).getString("favorit", "[]"))
        val hasil = mutableListOf<Rute>()
        for (i in 0 until arr.length()) hasil.add(Rute.fromJson(arr.getJSONObject(i)))
        return hasil
    }

    private fun tulisFavorit(c: Context, list: List<Rute>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs(c).edit().putString("favorit", arr.toString()).apply()
    }

    fun simpanFavorit(c: Context, r: Rute) {
        val list = favorit(c)
        val idx = list.indexOfFirst { it.id == r.id }
        if (idx >= 0) list[idx] = r else list.add(0, r)
        tulisFavorit(c, list)
    }

    fun hapusFavorit(c: Context, id: Long) {
        tulisFavorit(c, favorit(c).filter { it.id != id })
    }

    fun cariFavorit(c: Context, id: Long): Rute? = favorit(c).firstOrNull { it.id == id }

    fun riwayat(c: Context): List<JSONObject> {
        val arr = JSONArray(prefs(c).getString("riwayat", "[]"))
        val hasil = mutableListOf<JSONObject>()
        for (i in 0 until arr.length()) hasil.add(arr.getJSONObject(i))
        return hasil
    }

    fun tambahRiwayat(c: Context, nama: String, hasil: String) {
        val baru = JSONArray()
        baru.put(JSONObject().put("nama", nama).put("waktu", System.currentTimeMillis()).put("hasil", hasil))
        riwayat(c).take(19).forEach { baru.put(it) }
        prefs(c).edit().putString("riwayat", baru.toString()).apply()
    }

    fun aktif(c: Context): Rute? {
        val s = prefs(c).getString("aktif", null) ?: return null
        return try { Rute.fromJson(JSONObject(s)) } catch (e: Exception) { null }
    }

    fun setAktif(c: Context, r: Rute?) {
        prefs(c).edit().apply {
            if (r == null) remove("aktif") else putString("aktif", r.toJson().toString())
        }.apply()
    }

    fun izinDilihat(c: Context): Boolean = prefs(c).getBoolean("izinDilihat", false)

    fun setIzinDilihat(c: Context) {
        prefs(c).edit().putBoolean("izinDilihat", true).apply()
    }
}

object Geo {
    /** Jarak dua koordinat dalam meter (haversine). */
    fun jarak(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    fun fmtJarak(m: Double): String =
        if (m >= 1000) String.format(LOKAL_ID, "%.1f km", m / 1000.0)
        else "${(m / 10).roundToInt() * 10} m"

    fun fmtWaktu(detik: Int): String = when {
        detik < 0 -> "—"
        detik < 60 -> "± $detik detik"
        else -> "± ${(detik / 60.0).roundToInt()} menit"
    }

    fun fmtTanggal(ms: Long): String =
        SimpleDateFormat("EEE d MMM, HH.mm", LOKAL_ID).format(Date(ms))
}

object Izin {
    fun lokasi(c: Context) =
        ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun notifikasi(c: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun layarPenuh(c: Context): Boolean {
        if (Build.VERSION.SDK_INT < 34) return true
        val nm = c.getSystemService(NotificationManager::class.java)
        return nm.canUseFullScreenIntent()
    }

    fun baterai(c: Context): Boolean {
        val pm = c.getSystemService(PowerManager::class.java)
        return pm.isIgnoringBatteryOptimizations(c.packageName)
    }

    fun semua(c: Context) = lokasi(c) && notifikasi(c) && layarPenuh(c) && baterai(c)

    fun persenBaterai(c: Context): Int {
        val bm = c.getSystemService(BatteryManager::class.java)
        return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    }
}

object Notif {
    const val CH_JALAN = "jalan"
    const val CH_SIAP = "siap"
    const val CH_ALARM = "alarm2"
    const val ID_JALAN = 1
    const val ID_SIAP = 2
    const val ID_ALARM = 3

    fun buatChannel(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        val jalan = NotificationChannel(CH_JALAN, "Perjalanan berjalan", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Sisa jarak ke tujuan"
            setShowBadge(false)
        }
        val siap = NotificationChannel(CH_SIAP, "Siap-siap turun", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Peringatan tahap 1"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 400, 200, 400, 200, 400)
        }
        val alarm = NotificationChannel(CH_ALARM, "Alarm turun sekarang", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Alarm layar penuh tahap 2"
            setSound(null, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            enableVibration(false)
            setBypassDnd(true)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannels(listOf(jalan, siap, alarm))
    }
}
