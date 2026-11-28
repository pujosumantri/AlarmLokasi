package id.pujosumantri.alarmlokasi

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.progressindicator.CircularProgressIndicator
import kotlin.math.roundToInt

class TripActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_trip)
        findViewById<View>(R.id.btnHentikan).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Hentikan perjalanan?")
                .setMessage("Alarm turun tidak akan berbunyi.")
                .setPositiveButton("Hentikan") { _, _ ->
                    TrackingService.kirim(this, TrackingService.ACT_STOP)
                    finish()
                }
                .setNegativeButton("Batal", null)
                .show()
        }
    }

    override fun onResume() {
        super.onResume()
        // Layanan mungkin belum sempat menyala sesaat setelah "Mulai"
        val r = TrackingService.rute ?: Store.aktif(this)
        if (r == null) { finish(); return }
        tampilRute(r)
        TrackingService.pendengar = { st -> runOnUiThread { tampilStatus(st) } }
        TrackingService.pendengarSelesai = { runOnUiThread { finish() } }
        TrackingService.statusTerakhir?.let { tampilStatus(it) }
        findViewById<TextView>(R.id.txtBaterai).text = "Baterai ${Izin.persenBaterai(this)}%"
    }

    override fun onPause() {
        TrackingService.pendengar = null
        TrackingService.pendengarSelesai = null
        super.onPause()
    }

    private fun tampilRute(r: Rute) {
        findViewById<TextView>(R.id.txtMenuju).text = "menuju ${r.nama}"
        findViewById<TextView>(R.id.txtTujuanNama).text = r.nama
        findViewById<TextView>(R.id.txtTujuanInfo).text =
            "Alarm “Turun sekarang” di ${Geo.fmtJarak(r.radiusTurun.toDouble())}" +
                if (!r.pakaiTitik) " · siap-siap di ${Geo.fmtJarak(r.radiusSiap.toDouble())}" else ""
        findViewById<View>(R.id.barisTitik).visibility = if (r.pakaiTitik) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.txtTitikNama).text = r.titikNama
    }

    private fun tampilStatus(st: TrackingService.Status) {
        val r = TrackingService.rute ?: return
        findViewById<TextView>(R.id.txtJarak).text = Geo.fmtJarak(st.jarak)
        val kec = st.kecepatanKmh.roundToInt()
        findViewById<TextView>(R.id.txtEta).text =
            if (st.etaDetik >= 0) "${Geo.fmtWaktu(st.etaDetik)} · $kec km/j" else "$kec km/j"

        val gps = findViewById<TextView>(R.id.txtGps)
        if (st.gpsOk) {
            gps.text = "● Memantau · GPS ±${st.akurasi.roundToInt()} m"
            gps.setTextColor(getColor(R.color.teal))
        } else {
            gps.text = if (st.perkiraan) "● GPS lemah · posisi diperkirakan" else "● Sinyal GPS lemah"
            gps.setTextColor(getColor(R.color.amber))
        }

        val awal = if (st.jarakAwal > r.radiusTurun) st.jarakAwal else st.jarak + 1
        val pct = ((1 - (st.jarak - r.radiusTurun) / (awal - r.radiusTurun)) * 100).coerceIn(0.0, 100.0)
        findViewById<CircularProgressIndicator>(R.id.cincin).setProgressCompat(pct.roundToInt(), true)

        if (r.pakaiTitik) {
            findViewById<TextView>(R.id.txtTitikJarak).text =
                if (st.titikLewat) "sudah lewat" else if (st.jarakTitik >= 0) Geo.fmtJarak(st.jarakTitik) else ""
            findViewById<TextView>(R.id.txtTitikInfo).text =
                if (st.titikLewat) "Sudah dilewati · siap-siap turun" else "Titik pemicu · “Siap-siap” di sini"
        }

        findViewById<TextView>(R.id.txtPesan).text = when {
            st.alarmBunyi && st.terlewat -> "Tujuan terlewat! Turun di pemberhentian berikutnya."
            st.alarmBunyi -> "TURUN SEKARANG!"
            st.tahap >= 2 -> "Alarm ditunda — akan bunyi lagi dalam 1 menit."
            st.tahap == 1 -> "Siap-siap turun. Rapikan barang bawaan."
            !st.gpsOk -> "Sinyal GPS lemah (terowongan / gerbong tertutup). Peringatan bisa berbunyi lebih awal."
            else -> "Aman ditinggal tidur: layar boleh dimatikan, HP boleh di saku."
        }
    }
}
