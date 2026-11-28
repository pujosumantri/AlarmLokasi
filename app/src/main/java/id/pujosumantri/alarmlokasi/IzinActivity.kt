package id.pujosumantri.alarmlokasi

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton

class IzinActivity : AppCompatActivity() {

    private val mintaIzin = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        segarkan()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_izin)

        findViewById<View>(R.id.btnLanjut).setOnClickListener {
            Store.setIzinDilihat(this)
            finish()
        }
        findViewById<View>(R.id.btnInfoApp).setOnClickListener {
            bukaAman(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    override fun onResume() {
        super.onResume()
        segarkan()
    }

    private fun baris(idBaris: Int, nomor: String, judul: String, ket: String, ok: Boolean, aksi: () -> Unit) {
        val b = findViewById<View>(idBaris)
        b.findViewById<TextView>(R.id.txtJudul).text = judul
        b.findViewById<TextView>(R.id.txtKet).text = ket
        val tanda = b.findViewById<TextView>(R.id.txtTanda)
        val btn = b.findViewById<MaterialButton>(R.id.btnAtur)
        if (ok) {
            tanda.text = "✓"
            tanda.setTextColor(getColor(R.color.teal))
            btn.visibility = View.GONE
        } else {
            tanda.text = nomor
            tanda.setTextColor(getColor(R.color.amber))
            btn.visibility = View.VISIBLE
            btn.setOnClickListener { aksi() }
        }
    }

    private fun segarkan() {
        baris(R.id.barisLokasi, "1", "Lokasi (GPS)", "Pilih “Saat aplikasi digunakan” & lokasi akurat. Tetap jalan saat layar mati.", Izin.lokasi(this)) {
            mintaIzin.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
        baris(R.id.barisNotif, "2", "Notifikasi", "Untuk sisa jarak & peringatan siap-siap.", Izin.notifikasi(this)) {
            if (Build.VERSION.SDK_INT >= 33) mintaIzin.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        }
        baris(R.id.barisLayar, "3", "Alarm layar penuh", "Alarm muncul di atas layar kunci.", Izin.layarPenuh(this)) {
            if (Build.VERSION.SDK_INT >= 34) {
                bukaAman(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
            }
        }
        baris(R.id.barisBaterai, "4", "Abaikan penghemat baterai", "Agar sistem tidak mematikan aplikasi di tengah jalan.", Izin.baterai(this)) {
            bukaAman(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        val btn = findViewById<MaterialButton>(R.id.btnLanjut)
        btn.text = if (Izin.semua(this)) "Lanjut" else "Lanjut nanti"
    }

    private fun bukaAman(i: Intent) {
        try {
            startActivity(i)
        } catch (e: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            } catch (e2: Exception) { }
        }
    }
}
