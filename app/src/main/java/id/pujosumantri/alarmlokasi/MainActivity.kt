package id.pujosumantri.alarmlokasi

import android.content.Intent
import android.location.LocationManager
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.Calendar

class MainActivity : AppCompatActivity() {

    private lateinit var wadahFavorit: LinearLayout
    private lateinit var wadahRiwayat: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        Notif.buatChannel(this)

        wadahFavorit = findViewById(R.id.wadahFavorit)
        wadahRiwayat = findViewById(R.id.wadahRiwayat)

        findViewById<View>(R.id.btnBaru).setOnClickListener {
            startActivity(Intent(this, TujuanActivity::class.java))
        }
        findViewById<View>(R.id.btnIzin).setOnClickListener { bukaIzin() }
        findViewById<View>(R.id.kartuIzin).setOnClickListener { bukaIzin() }
        findViewById<View>(R.id.kartuAktif).setOnClickListener {
            startActivity(Intent(this, TripActivity::class.java))
        }

        if (!Store.izinDilihat(this)) bukaIzin()
    }

    override fun onResume() {
        super.onResume()
        tampilkan()
    }

    private fun bukaIzin() = startActivity(Intent(this, IzinActivity::class.java))

    private fun tampilkan() {
        val jam = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        findViewById<TextView>(R.id.txtSapa).text = when (jam) {
            in 4..10 -> "Selamat pagi"
            in 11..14 -> "Selamat siang"
            in 15..17 -> "Selamat sore"
            else -> "Selamat malam"
        }

        // Perjalanan aktif
        val aktif = if (TrackingService.berjalan) TrackingService.rute else null
        findViewById<View>(R.id.kartuAktif).visibility = if (aktif != null) View.VISIBLE else View.GONE
        if (aktif != null) findViewById<TextView>(R.id.txtAktif).text = "Menuju ${aktif.nama}"

        // Izin
        findViewById<View>(R.id.kartuIzin).visibility = if (Izin.semua(this)) View.GONE else View.VISIBLE
        val kurang = mutableListOf<String>()
        if (!Izin.lokasi(this)) kurang.add("lokasi")
        if (!Izin.notifikasi(this)) kurang.add("notifikasi")
        if (!Izin.layarPenuh(this)) kurang.add("alarm layar penuh")
        if (!Izin.baterai(this)) kurang.add("penghemat baterai")
        findViewById<TextView>(R.id.txtIzinKurang).text =
            "Belum: ${kurang.joinToString(", ")}. Ketuk untuk mengatur."

        // Favorit
        wadahFavorit.removeAllViews()
        val fav = Store.favorit(this)
        findViewById<View>(R.id.txtFavoritKosong).visibility = if (fav.isEmpty()) View.VISIBLE else View.GONE
        for (r in fav) {
            val v = layoutInflater.inflate(R.layout.item_favorit, wadahFavorit, false)
            v.findViewById<TextView>(R.id.txtNama).text = r.nama
            v.findViewById<TextView>(R.id.txtKet).text = r.keterangan()
            v.setOnClickListener { mulaiFavorit(r) }
            v.setOnLongClickListener {
                startActivity(Intent(this, TujuanActivity::class.java).putExtra("id", r.id))
                true
            }
            wadahFavorit.addView(v)
        }

        // Riwayat
        wadahRiwayat.removeAllViews()
        val riw = Store.riwayat(this).take(5)
        if (riw.isEmpty()) {
            val t = TextView(this)
            t.text = "Belum ada perjalanan."
            t.setTextColor(getColor(R.color.redup))
            t.textSize = 14f
            t.setPadding(0, 10, 0, 10)
            wadahRiwayat.addView(t)
        }
        for (o in riw) {
            val v = layoutInflater.inflate(R.layout.item_riwayat, wadahRiwayat, false)
            v.findViewById<TextView>(R.id.txtNama).text = o.optString("nama")
            v.findViewById<TextView>(R.id.txtKet).text =
                "${Geo.fmtTanggal(o.optLong("waktu"))} · ${o.optString("hasil")}"
            wadahRiwayat.addView(v)
        }

        // Status bawah
        val lm = getSystemService(LocationManager::class.java)
        val gpsHidup = lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
        findViewById<TextView>(R.id.txtStatus).text =
            "${if (gpsHidup) "● GPS HP aktif" else "○ GPS HP mati — nyalakan Lokasi"} · Baterai ${Izin.persenBaterai(this)}% · Alarm tetap bunyi di mode senyap"
    }

    private fun mulaiFavorit(r: Rute) {
        if (TrackingService.berjalan) {
            AlertDialog.Builder(this)
                .setTitle("Ganti perjalanan?")
                .setMessage("Perjalanan ke ${TrackingService.rute?.nama ?: "tujuan lain"} sedang berjalan. Ganti ke ${r.nama}?")
                .setPositiveButton("Ganti") { _, _ -> Perjalanan.mulai(this, r) }
                .setNegativeButton("Batal", null)
                .show()
        } else {
            Perjalanan.mulai(this, r)
        }
    }
}

/** Pemeriksaan sebelum memulai perjalanan, dipakai beberapa layar. */
object Perjalanan {
    fun mulai(a: AppCompatActivity, r: Rute): Boolean {
        if (!Izin.lokasi(a)) {
            a.startActivity(Intent(a, IzinActivity::class.java))
            return false
        }
        val lm = a.getSystemService(LocationManager::class.java)
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            AlertDialog.Builder(a)
                .setTitle("Lokasi HP mati")
                .setMessage("Nyalakan Lokasi (GPS) di HP agar jarak bisa dihitung.")
                .setPositiveButton("Buka pengaturan") { _, _ ->
                    a.startActivity(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                }
                .setNegativeButton("Batal", null)
                .show()
            return false
        }
        if (Izin.persenBaterai(a) in 1..14) {
            android.widget.Toast.makeText(a, "Baterai di bawah 15% — pertimbangkan mengisi daya.", android.widget.Toast.LENGTH_LONG).show()
        }
        Store.setAktif(a, r)
        TrackingService.mulai(a, r)
        a.startActivity(Intent(a, TripActivity::class.java))
        return true
    }
}
