package id.pujosumantri.alarmlokasi

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton

class AlarmActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_alarm)

        findViewById<MaterialButton>(R.id.btnTurun).setOnClickListener {
            TrackingService.kirim(this, TrackingService.ACT_DONE)
            finish()
        }
        findViewById<MaterialButton>(R.id.btnTunda).setOnClickListener {
            TrackingService.kirim(this, TrackingService.ACT_SNOOZE)
            finish()
        }
        // Tombol kembali tidak mematikan alarm: harus pilih salah satu tombol
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {}
        })
        tampil()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        tampil()
    }

    override fun onResume() {
        super.onResume()
        if (!TrackingService.berjalan) finish() else tampil()
    }

    private fun tampil() {
        val r = TrackingService.rute
        val st = TrackingService.statusTerakhir
        val terlewat = st?.terlewat == true
        findViewById<TextView>(R.id.txtJudul).text = if (terlewat) "Tujuan\nterlewat!" else "Turun\nsekarang!"
        findViewById<TextView>(R.id.txtNama).text = r?.nama ?: ""
        findViewById<TextView>(R.id.txtJarak).text =
            if (st == null) "" else if (terlewat) "Sudah lewat ${Geo.fmtJarak(st.jarak)}"
            else "${Geo.fmtJarak(st.jarak)} lagi" + if (st.etaDetik >= 0) " · ${Geo.fmtWaktu(st.etaDetik)}" else ""
        findViewById<TextView>(R.id.txtSaran).text =
            if (terlewat) "Turun di stasiun/halte berikutnya, lalu putar balik."
            else "Ambil barang bawaan, bergerak ke pintu."
    }
}
