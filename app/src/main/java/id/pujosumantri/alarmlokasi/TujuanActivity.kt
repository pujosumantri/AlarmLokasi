package id.pujosumantri.alarmlokasi

import android.graphics.Color
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.slider.Slider
import org.json.JSONArray
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.roundToInt

class TujuanActivity : AppCompatActivity() {

    private lateinit var peta: MapView
    private lateinit var edtNama: EditText
    private lateinit var edtTitik: EditText
    private lateinit var edtCari: EditText
    private lateinit var sliderSiap: Slider
    private lateinit var sliderTurun: Slider
    private lateinit var grupMode: MaterialButtonToggleGroup
    private lateinit var grupTarget: MaterialButtonToggleGroup

    private var tujuan: GeoPoint? = null
    private var titik: GeoPoint? = null
    private var idEdit: Long = -1L
    private var lokasiSaya: MyLocationNewOverlay? = null
    private val overlayGambar = mutableListOf<Overlay>()

    private val modeTitik get() = grupMode.checkedButtonId == R.id.btnModeTitik
    private val sedangTitik get() = modeTitik && grupTarget.checkedButtonId == R.id.btnTargetTitik

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().apply {
            userAgentValue = packageName
            osmdroidBasePath = File(cacheDir, "osmdroid")
            osmdroidTileCache = File(cacheDir, "osmdroid/tiles")
        }
        setContentView(R.layout.activity_tujuan)

        peta = findViewById(R.id.peta)
        edtNama = findViewById(R.id.edtNama)
        edtTitik = findViewById(R.id.edtTitik)
        edtCari = findViewById(R.id.edtCari)
        sliderSiap = findViewById(R.id.sliderSiap)
        sliderTurun = findViewById(R.id.sliderTurun)
        grupMode = findViewById(R.id.grupMode)
        grupTarget = findViewById(R.id.grupTarget)

        siapkanPeta()

        findViewById<View>(R.id.btnKembali).setOnClickListener { finish() }
        findViewById<View>(R.id.btnCari).setOnClickListener { cari() }
        edtCari.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) { cari(); true } else false
        }
        findViewById<View>(R.id.btnPosisiSaya).setOnClickListener { pakaiLokasiSaya() }

        grupMode.addOnButtonCheckedListener { _, _, isChecked ->
            if (isChecked) aturTampilanMode()
        }
        grupTarget.addOnButtonCheckedListener { _, _, isChecked ->
            if (isChecked) aturPetunjuk()
        }
        sliderSiap.addOnChangeListener { _, _, _ -> aturLabel(); gambarUlang() }
        sliderTurun.addOnChangeListener { _, _, _ -> aturLabel(); gambarUlang() }

        findViewById<View>(R.id.btnMulai).setOnClickListener { mulai() }
        findViewById<View>(R.id.btnHapus).setOnClickListener { hapus() }

        // Mode ubah favorit
        idEdit = intent.getLongExtra("id", -1L)
        val r = if (idEdit > 0) Store.cariFavorit(this, idEdit) else null
        if (r != null) isiDari(r)

        aturTampilanMode()
        aturLabel()
        gambarUlang()
    }

    override fun onResume() {
        super.onResume()
        peta.onResume()
        lokasiSaya?.enableMyLocation()
    }

    override fun onPause() {
        lokasiSaya?.disableMyLocation()
        peta.onPause()
        super.onPause()
    }

    // ---------- Peta ----------

    private fun siapkanPeta() {
        peta.setTileSource(TileSourceFactory.MAPNIK)
        peta.setMultiTouchControls(true)
        peta.zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
        peta.controller.setZoom(14.0)
        peta.controller.setCenter(GeoPoint(-6.2088, 106.8456)) // Jakarta

        peta.overlays.add(MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean = false
            override fun longPressHelper(p: GeoPoint?): Boolean {
                if (p != null) taruh(p, null)
                return true
            }
        }))

        if (Izin.lokasi(this)) {
            val o = MyLocationNewOverlay(GpsMyLocationProvider(this), peta)
            o.enableMyLocation()
            peta.overlays.add(o)
            lokasiSaya = o
            lokasiTerakhirHp()?.let {
                if (tujuan == null) peta.controller.setCenter(GeoPoint(it.latitude, it.longitude))
            }
        }
    }

    private fun lokasiTerakhirHp(): Location? {
        if (!Izin.lokasi(this)) return null
        val lm = getSystemService(LocationManager::class.java)
        return try {
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
                .mapNotNull { lm.getLastKnownLocation(it) }
                .maxByOrNull { it.time }
        } catch (e: SecurityException) { null }
    }

    private fun taruh(p: GeoPoint, nama: String?) {
        if (sedangTitik) {
            titik = p
            if (!nama.isNullOrBlank()) edtTitik.setText(nama)
        } else {
            tujuan = p
            if (!nama.isNullOrBlank()) edtNama.setText(nama)
            if (modeTitik && titik == null) {
                grupTarget.check(R.id.btnTargetTitik)
                Toast.makeText(this, "Tujuan ditaruh. Sekarang taruh titik pemicu.", Toast.LENGTH_SHORT).show()
            }
        }
        peta.controller.animateTo(p)
        gambarUlang()
    }

    private fun lingkaran(pusat: GeoPoint, radius: Int, warna: Int): Polygon {
        val pg = Polygon(peta)
        pg.setPoints(Polygon.pointsAsCircle(pusat, radius.toDouble()))
        pg.fillPaint.color = Color.argb(40, Color.red(warna), Color.green(warna), Color.blue(warna))
        pg.outlinePaint.color = warna
        pg.outlinePaint.strokeWidth = 3f
        return pg
    }

    private fun gambarUlang() {
        peta.overlays.removeAll(overlayGambar)
        overlayGambar.clear()
        val amber = ContextCompat.getColor(this, R.color.amber)
        val teal = ContextCompat.getColor(this, R.color.teal)

        tujuan?.let { t ->
            if (!modeTitik) overlayGambar.add(lingkaran(t, sliderSiap.value.toInt(), teal))
            overlayGambar.add(lingkaran(t, sliderTurun.value.toInt(), amber))
            val m = Marker(peta)
            m.position = t
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            m.icon = ContextCompat.getDrawable(this, R.drawable.ic_tujuan)
            m.title = edtNama.text.toString().ifBlank { "Tujuan" }
            overlayGambar.add(m)
        }
        if (modeTitik) titik?.let { p ->
            val m = Marker(peta)
            m.position = p
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            m.icon = ContextCompat.getDrawable(this, R.drawable.ic_titik)
            m.title = edtTitik.text.toString().ifBlank { "Titik pemicu" }
            overlayGambar.add(m)
        }
        peta.overlays.addAll(overlayGambar)
        peta.invalidate()

        findViewById<TextView>(R.id.txtKoordinat).text = tujuan?.let {
            String.format(LOKAL_ID, "Titik tujuan: %.5f, %.5f", it.latitude, it.longitude)
        } ?: "Belum ada titik tujuan — cari, tekan lama di peta, atau pakai lokasi saya"
        if (modeTitik) {
            findViewById<TextView>(R.id.txtTitikKoordinat).text = titik?.let {
                val jarak = tujuan?.let { t -> " · ${Geo.fmtJarak(Geo.jarak(it.latitude, it.longitude, t.latitude, t.longitude))} sebelum tujuan" } ?: ""
                String.format(LOKAL_ID, "Titik pemicu: %.5f, %.5f", it.latitude, it.longitude) + jarak
            } ?: "Biasanya stasiun/halte sebelum tujuan. Siap-siap berbunyi saat titik ini dilewati."
        }
    }

    // ---------- Tampilan ----------

    private fun aturTampilanMode() {
        findViewById<View>(R.id.panelTitik).visibility = if (modeTitik) View.VISIBLE else View.GONE
        findViewById<View>(R.id.panelSiap).visibility = if (modeTitik) View.GONE else View.VISIBLE
        if (!modeTitik) grupTarget.check(R.id.btnTargetTujuan)
        aturPetunjuk()
        gambarUlang()
    }

    private fun aturPetunjuk() {
        findViewById<TextView>(R.id.txtPetunjuk).text =
            if (sedangTitik) "Tekan lama di peta untuk menaruh titik pemicu"
            else "Tekan lama di peta untuk menaruh tujuan"
    }

    private fun aturLabel() {
        findViewById<TextView>(R.id.lblSiap).text =
            "Siap-siap (getar): ${Geo.fmtJarak(sliderSiap.value.toDouble())} dari tujuan"
        findViewById<TextView>(R.id.lblTurun).text =
            "Alarm turun sekarang: ${Geo.fmtJarak(sliderTurun.value.toDouble())} dari tujuan"
    }

    private fun aman(s: Slider, v: Int) {
        val step = s.stepSize
        val dibatasi = v.toFloat().coerceIn(s.valueFrom, s.valueTo)
        val dibulatkan = s.valueFrom + ((dibatasi - s.valueFrom) / step).roundToInt() * step
        s.value = dibulatkan.coerceIn(s.valueFrom, s.valueTo)
    }

    private fun isiDari(r: Rute) {
        edtNama.setText(r.nama)
        tujuan = GeoPoint(r.lat, r.lon)
        if (r.pakaiTitik) {
            titik = GeoPoint(r.titikLat, r.titikLon)
            edtTitik.setText(r.titikNama)
            grupMode.check(R.id.btnModeTitik)
        } else {
            grupMode.check(R.id.btnModeRadius)
        }
        aman(sliderSiap, r.radiusSiap)
        aman(sliderTurun, r.radiusTurun)
        findViewById<View>(R.id.btnHapus).visibility = View.VISIBLE
        findViewById<CheckBox>(R.id.cekFavorit).isChecked = true
        peta.controller.setZoom(15.0)
        peta.controller.setCenter(tujuan)
    }

    // ---------- Aksi ----------

    private fun pakaiLokasiSaya() {
        val p = lokasiSaya?.myLocation ?: lokasiTerakhirHp()?.let { GeoPoint(it.latitude, it.longitude) }
        if (p == null) {
            if (!Izin.lokasi(this)) Toast.makeText(this, "Izinkan lokasi dulu (menu Izin di beranda).", Toast.LENGTH_LONG).show()
            else Toast.makeText(this, "Lokasi belum didapat. Tunggu sebentar di tempat terbuka.", Toast.LENGTH_LONG).show()
            return
        }
        taruh(p, null)
        Toast.makeText(this, if (sedangTitik) "Titik pemicu = posisi saya sekarang" else "Tujuan = posisi saya sekarang", Toast.LENGTH_SHORT).show()
    }

    private fun cari() {
        val q = edtCari.text.toString().trim()
        if (q.length < 3) {
            Toast.makeText(this, "Ketik minimal 3 huruf", Toast.LENGTH_SHORT).show()
            return
        }
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(edtCari.windowToken, 0)
        Toast.makeText(this, "Mencari…", Toast.LENGTH_SHORT).show()
        val pusat = peta.mapCenter
        Thread {
            try {
                val url = URL(
                    "https://nominatim.openstreetmap.org/search?format=json&limit=8&countrycodes=id&accept-language=id" +
                        "&q=" + URLEncoder.encode(q, "UTF-8")
                )
                val con = url.openConnection() as HttpURLConnection
                con.setRequestProperty("User-Agent", "AlarmLokasi/1.0 (Android; $packageName)")
                con.connectTimeout = 10000
                con.readTimeout = 10000
                val teks = con.inputStream.bufferedReader().use { it.readText() }
                con.disconnect()
                val arr = JSONArray(teks)
                val hasil = mutableListOf<Triple<String, String, GeoPoint>>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val lengkap = o.optString("display_name")
                    val pendek = lengkap.substringBefore(",").trim()
                    hasil.add(Triple(pendek, lengkap, GeoPoint(o.optDouble("lat"), o.optDouble("lon"))))
                }
                // urutkan dari yang paling dekat dengan pusat peta
                hasil.sortBy { Geo.jarak(pusat.latitude, pusat.longitude, it.third.latitude, it.third.longitude) }
                runOnUiThread { tampilHasil(hasil) }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Gagal mencari. Cek internet, atau tekan lama di peta.", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun tampilHasil(hasil: List<Triple<String, String, GeoPoint>>) {
        if (isFinishing) return
        if (hasil.isEmpty()) {
            Toast.makeText(this, "Tidak ditemukan. Coba nama lain atau tekan lama di peta.", Toast.LENGTH_LONG).show()
            return
        }
        val label = hasil.map { it.second.split(",").take(3).joinToString(",").trim() }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(if (sedangTitik) "Pilih titik pemicu" else "Pilih tujuan")
            .setItems(label) { _, i ->
                peta.controller.setZoom(16.0)
                taruh(hasil[i].third, hasil[i].first)
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun bangunRute(): Rute? {
        val t = tujuan
        if (t == null) {
            Toast.makeText(this, "Taruh titik tujuan dulu.", Toast.LENGTH_LONG).show()
            return null
        }
        val tk = titik
        if (modeTitik && tk == null) {
            grupTarget.check(R.id.btnTargetTitik)
            Toast.makeText(this, "Taruh titik pemicu dulu (stasiun/halte sebelum tujuan).", Toast.LENGTH_LONG).show()
            return null
        }
        return Rute(
            id = if (idEdit > 0) idEdit else System.currentTimeMillis(),
            nama = edtNama.text.toString().trim().ifBlank { "Tujuan" },
            lat = t.latitude,
            lon = t.longitude,
            mode = if (modeTitik) Rute.MODE_TITIK else Rute.MODE_RADIUS,
            titikNama = if (modeTitik) edtTitik.text.toString().trim().ifBlank { "Titik pemicu" } else "",
            titikLat = tk?.latitude ?: 0.0,
            titikLon = tk?.longitude ?: 0.0,
            radiusSiap = sliderSiap.value.toInt(),
            radiusTurun = sliderTurun.value.toInt()
        )
    }

    private fun mulai() {
        val r = bangunRute() ?: return
        if (findViewById<CheckBox>(R.id.cekFavorit).isChecked) Store.simpanFavorit(this, r)
        if (Perjalanan.mulai(this, r)) finish()
    }

    private fun hapus() {
        if (idEdit <= 0) return
        AlertDialog.Builder(this)
            .setTitle("Hapus favorit?")
            .setMessage(edtNama.text.toString())
            .setPositiveButton("Hapus") { _, _ ->
                Store.hapusFavorit(this, idEdit)
                finish()
            }
            .setNegativeButton("Batal", null)
            .show()
    }
}
