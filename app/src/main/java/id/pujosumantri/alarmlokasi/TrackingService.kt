package id.pujosumantri.alarmlokasi

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import kotlin.math.max

/**
 * Layanan latar depan: membaca GPS selama perjalanan, menghitung jarak,
 * lalu membunyikan peringatan tahap 1 (siap-siap) dan tahap 2 (alarm turun).
 */
class TrackingService : Service(), LocationListener {

    data class Status(
        val jarak: Double,
        val jarakAwal: Double,
        val jarakTitik: Double,
        val kecepatanKmh: Double,
        val etaDetik: Int,
        val gpsOk: Boolean,
        val akurasi: Float,
        val tahap: Int,
        val titikLewat: Boolean,
        val perkiraan: Boolean,
        val terlewat: Boolean,
        val alarmBunyi: Boolean
    )

    companion object {
        const val ACT_START = "start"
        const val ACT_STOP = "stop"
        const val ACT_DONE = "done"
        const val ACT_SNOOZE = "snooze"
        const val EXTRA_RUTE = "rute"

        @Volatile var berjalan = false
        var rute: Rute? = null
        var statusTerakhir: Status? = null
        var pendengar: ((Status) -> Unit)? = null
        var pendengarSelesai: (() -> Unit)? = null

        fun mulai(ctx: Context, r: Rute) {
            val i = Intent(ctx, TrackingService::class.java)
                .setAction(ACT_START)
                .putExtra(EXTRA_RUTE, r.toJson().toString())
            ContextCompat.startForegroundService(ctx, i)
        }

        fun kirim(ctx: Context, aksi: String) {
            try {
                ctx.startService(Intent(ctx, TrackingService::class.java).setAction(aksi))
            } catch (e: Exception) {
                // layanan tidak berjalan
            }
        }
    }

    private lateinit var lm: LocationManager
    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var player: MediaPlayer? = null

    private var intervalSekarang = 0L
    private var waktuFixTerakhir = 0L
    private var waktuGpsTerakhir = 0L
    private var lokasiTerakhir: Location? = null
    private var jarakTerakhir = -1.0
    private var jarakTitikTerakhir = -1.0
    private var akurasiTerakhir = 0f
    private var kecepatan = 0.0 // m/s, dihaluskan
    private var jarakAwal = -1.0
    private var minJarak = Double.MAX_VALUE
    private var minJarakTitik = Double.MAX_VALUE
    private var tahap = 0
    private var titikLewat = false
    private var terlewat = false
    private var alarmBunyi = false
    private var jumlahTunda = 0
    private var gpsOk = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        lm = getSystemService(LocationManager::class.java)
        Notif.buatChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACT_START -> {
                val js = intent.getStringExtra(EXTRA_RUTE)
                if (js == null) { stopSelf(); return START_NOT_STICKY }
                mulaiTracking(Rute.fromJson(JSONObject(js)))
            }
            ACT_STOP -> selesai("dihentikan")
            ACT_DONE -> selesai(
                when {
                    terlewat -> "terlewat"
                    jumlahTunda > 0 -> "turun · tunda ${jumlahTunda}×"
                    else -> "turun tepat"
                }
            )
            ACT_SNOOZE -> tunda()
            else -> {
                // Dihidupkan ulang oleh sistem
                val r = Store.aktif(this)
                if (r != null && !berjalan) mulaiTracking(r) else if (r == null) stopSelf()
            }
        }
        return START_STICKY
    }

    // ---------- Mulai & selesai ----------

    private fun mulaiTracking(r: Rute) {
        hentikanAlarm()
        handler.removeCallbacksAndMessages(null)
        rute = r
        Store.setAktif(this, r)
        intervalSekarang = 0L
        waktuFixTerakhir = 0L
        waktuGpsTerakhir = 0L
        lokasiTerakhir = null
        jarakTerakhir = -1.0
        jarakTitikTerakhir = -1.0
        kecepatan = 0.0
        jarakAwal = -1.0
        minJarak = Double.MAX_VALUE
        minJarakTitik = Double.MAX_VALUE
        tahap = 0
        titikLewat = false
        terlewat = false
        jumlahTunda = 0
        gpsOk = false
        statusTerakhir = null

        try {
            val tipe = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
            ServiceCompat.startForeground(this, Notif.ID_JALAN, notifBerjalan("Mencari sinyal GPS…", null), tipe)
        } catch (e: Exception) {
            berjalan = false
            Store.setAktif(this, null)
            stopSelf()
            return
        }
        berjalan = true

        if (wakeLock == null) {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AlarmLokasi:gps")
        }
        wakeLock?.let { if (!it.isHeld) it.acquire(6 * 60 * 60 * 1000L) }

        aturInterval(3000L)
        handler.postDelayed(pengawas, 15000L)
    }

    private fun selesai(hasil: String) {
        val r = rute
        if (r != null && berjalan) Store.tambahRiwayat(this, r.nama, hasil)
        hentikanAlarm()
        handler.removeCallbacksAndMessages(null)
        try { lm.removeUpdates(this) } catch (e: Exception) { }
        Store.setAktif(this, null)
        berjalan = false
        rute = null
        statusTerakhir = null
        getSystemService(NotificationManager::class.java).cancel(Notif.ID_SIAP)
        wakeLock?.let { if (it.isHeld) it.release() }
        pendengarSelesai?.invoke()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        hentikanAlarm()
        handler.removeCallbacksAndMessages(null)
        try { lm.removeUpdates(this) } catch (e: Exception) { }
        wakeLock?.let { if (it.isHeld) it.release() }
        berjalan = false
        super.onDestroy()
    }

    // ---------- GPS ----------

    /** GPS adaptif: makin dekat tujuan, makin sering dibaca. */
    private fun aturInterval(ms: Long) {
        if (ms == intervalSekarang) return
        intervalSekarang = ms
        try {
            lm.removeUpdates(this)
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, ms, 0f, this, Looper.getMainLooper())
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, max(ms, 10000L), 0f, this, Looper.getMainLooper())
            }
        } catch (e: SecurityException) {
            selesai("izin lokasi dicabut")
        } catch (e: Exception) {
            // abaikan
        }
    }

    override fun onLocationChanged(loc: Location) {
        val r = rute ?: return
        val now = SystemClock.elapsedRealtime()
        val dariGps = loc.provider == LocationManager.GPS_PROVIDER
        // Utamakan GPS; lokasi jaringan hanya dipakai kalau GPS diam > 20 detik
        if (!dariGps && now - waktuGpsTerakhir < 20000L) return
        if (loc.hasAccuracy() && loc.accuracy > 800f) return
        if (dariGps) waktuGpsTerakhir = now

        // Kecepatan
        val sebelum = lokasiTerakhir
        var v = if (loc.hasSpeed() && loc.speed > 0f) loc.speed.toDouble() else -1.0
        if (v < 0 && sebelum != null && waktuFixTerakhir > 0) {
            val dt = (now - waktuFixTerakhir) / 1000.0
            if (dt > 0.5) v = loc.distanceTo(sebelum) / dt
        }
        if (v >= 0) kecepatan = if (kecepatan <= 0.0) v else kecepatan * 0.7 + v * 0.3

        lokasiTerakhir = loc
        waktuFixTerakhir = now
        akurasiTerakhir = if (loc.hasAccuracy()) loc.accuracy else 50f
        gpsOk = true

        val d = Geo.jarak(loc.latitude, loc.longitude, r.lat, r.lon)
        val dTitik = if (r.pakaiTitik) Geo.jarak(loc.latitude, loc.longitude, r.titikLat, r.titikLon) else -1.0
        jarakTerakhir = d
        jarakTitikTerakhir = dTitik
        proses(r, d, dTitik, perkiraan = false)
    }

    /** Dipanggil tiap 15 detik: mendeteksi GPS hilang dan memperkirakan posisi. */
    private val pengawas = object : Runnable {
        override fun run() {
            val r = rute
            val now = SystemClock.elapsedRealtime()
            if (r != null && berjalan) {
                if (waktuFixTerakhir > 0 && now - waktuFixTerakhir > 45000L) {
                    gpsOk = false
                    if (jarakTerakhir >= 0 && kecepatan > 2.0) {
                        val dt = (now - waktuFixTerakhir) / 1000.0
                        val dEst = max(0.0, jarakTerakhir - kecepatan * dt)
                        val dTitikEst = if (r.pakaiTitik && !titikLewat && jarakTitikTerakhir >= 0)
                            max(0.0, jarakTitikTerakhir - kecepatan * dt) else jarakTitikTerakhir
                        proses(r, dEst, dTitikEst, perkiraan = true)
                    } else {
                        kirimStatus(r, max(jarakTerakhir, 0.0), jarakTitikTerakhir, true)
                    }
                } else if (waktuFixTerakhir == 0L) {
                    // belum pernah dapat lokasi
                    perbaruiNotifTeks("Mencari sinyal GPS… pastikan Lokasi HP aktif")
                }
            }
            handler.postDelayed(this, 15000L)
        }
    }

    private fun proses(r: Rute, d: Double, dTitik: Double, perkiraan: Boolean) {
        if (jarakAwal < 0) jarakAwal = d
        if (!perkiraan) {
            if (d < minJarak) minJarak = d
            if (r.pakaiTitik && dTitik >= 0 && dTitik < minJarakTitik) minJarakTitik = dTitik
        }

        // Tahap 1: siap-siap
        if (tahap < 1) {
            val kena = if (r.pakaiTitik) {
                val dekatTitik = dTitik >= 0 && dTitik <= max(150.0, akurasiTerakhir.toDouble())
                val sudahLewat = !perkiraan && minJarakTitik < 1500 && dTitik > minJarakTitik + 150
                dekatTitik || sudahLewat
            } else {
                d <= r.radiusSiap
            }
            if (kena) {
                tahap = 1
                if (r.pakaiTitik) titikLewat = true
                peringatanSiap(r, perkiraan)
            }
        }

        // Tahap 2: turun sekarang / tujuan terlewat
        if (tahap < 2) {
            if (d <= r.radiusTurun) {
                tahap = 2
                terlewat = false
                if (r.pakaiTitik) titikLewat = true
                bunyikanAlarm(r)
            } else if (!perkiraan && minJarak < 2000 && minJarak < jarakAwal - 300 && d > minJarak + 250) {
                tahap = 2
                terlewat = true
                bunyikanAlarm(r)
            }
        }

        if (!perkiraan) {
            aturInterval(
                when {
                    d > 10000 -> 30000L
                    d > 3000 -> 10000L
                    d > 1200 -> 4000L
                    else -> 2000L
                }
            )
        }
        kirimStatus(r, d, dTitik, perkiraan)
    }

    private fun kirimStatus(r: Rute, d: Double, dTitik: Double, perkiraan: Boolean) {
        val eta = if (kecepatan > 1.0) (max(0.0, d - r.radiusTurun) / kecepatan).toInt() else -1
        val st = Status(
            jarak = d,
            jarakAwal = if (jarakAwal > 0) jarakAwal else d,
            jarakTitik = dTitik,
            kecepatanKmh = kecepatan * 3.6,
            etaDetik = eta,
            gpsOk = gpsOk,
            akurasi = akurasiTerakhir,
            tahap = tahap,
            titikLewat = titikLewat,
            perkiraan = perkiraan,
            terlewat = terlewat,
            alarmBunyi = alarmBunyi
        )
        statusTerakhir = st
        pendengar?.invoke(st)
        if (!alarmBunyi) {
            val teks = when {
                !gpsOk && perkiraan -> "GPS lemah · perkiraan ${Geo.fmtJarak(d)} lagi"
                !gpsOk -> "Sinyal GPS lemah · terakhir ${Geo.fmtJarak(d)} lagi"
                else -> "${Geo.fmtJarak(d)} lagi · ${Geo.fmtWaktu(eta)}"
            }
            val sub = when {
                tahap >= 2 -> "Alarm ditunda — bunyi lagi sebentar"
                tahap == 1 -> "Siap-siap turun"
                r.pakaiTitik -> "Siap-siap setelah ${r.titikNama.ifBlank { "titik pemicu" }}"
                else -> "Siap-siap di ${Geo.fmtJarak(r.radiusSiap.toDouble())}"
            }
            perbaruiNotifTeks(teks, sub)
        }
    }

    // ---------- Notifikasi ----------

    private fun piLayanan(aksi: String, kode: Int): PendingIntent =
        PendingIntent.getService(
            this, kode, Intent(this, TrackingService::class.java).setAction(aksi),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun piTrip(): PendingIntent =
        PendingIntent.getActivity(
            this, 10,
            Intent(this, TripActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun notifBerjalan(teks: String, sub: String?): Notification {
        val nama = rute?.nama ?: "Alarm Lokasi"
        return NotificationCompat.Builder(this, Notif.CH_JALAN)
            .setSmallIcon(R.drawable.ic_notif)
            .setColor(0xFFFFB020.toInt())
            .setContentTitle("Menuju $nama")
            .setContentText(teks)
            .setSubText(sub)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(piTrip())
            .addAction(0, "Hentikan", piLayanan(ACT_STOP, 20))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun perbaruiNotifTeks(teks: String, sub: String? = null) {
        if (!berjalan) return
        try {
            getSystemService(NotificationManager::class.java).notify(Notif.ID_JALAN, notifBerjalan(teks, sub))
        } catch (e: Exception) { }
    }

    private fun peringatanSiap(r: Rute, perkiraan: Boolean) {
        val isi = if (r.pakaiTitik)
            "Sudah lewat ${r.titikNama.ifBlank { "titik pemicu" }}. Berikutnya ${r.nama}."
        else "Sebentar lagi ${r.nama}. Siapkan barang bawaan."
        val n = NotificationCompat.Builder(this, Notif.CH_SIAP)
            .setSmallIcon(R.drawable.ic_notif)
            .setColor(0xFFFFB020.toInt())
            .setContentTitle(if (perkiraan) "Siap-siap turun (perkiraan, GPS lemah)" else "Siap-siap turun")
            .setContentText(isi)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setVibrate(longArrayOf(0, 400, 200, 400, 200, 400))
            .setAutoCancel(true)
            .setContentIntent(piTrip())
            .build()
        try {
            getSystemService(NotificationManager::class.java).notify(Notif.ID_SIAP, n)
        } catch (e: Exception) { }
        getar(longArrayOf(0, 400, 200, 400, 200, 400), -1)
    }

    // ---------- Alarm ----------

    private val ulangAlarm = Runnable { rute?.let { bunyikanAlarm(it) } }

    private fun bunyikanAlarm(r: Rute) {
        if (alarmBunyi) return
        alarmBunyi = true
        handler.removeCallbacks(ulangAlarm)
        getSystemService(NotificationManager::class.java).cancel(Notif.ID_SIAP)

        val i = Intent(this, AlarmActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        val pi = PendingIntent.getActivity(this, 30, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, Notif.CH_ALARM)
            .setSmallIcon(R.drawable.ic_notif)
            .setColor(0xFFFFB020.toInt())
            .setContentTitle(if (terlewat) "Tujuan terlewat!" else "Turun sekarang!")
            .setContentText(if (terlewat) "${r.nama} sudah lewat. Turun di pemberhentian berikutnya." else r.nama)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setOngoing(true)
            .setAutoCancel(false)
            .addAction(0, "Sudah turun", piLayanan(ACT_DONE, 31))
            .addAction(0, "Tunda 1 menit", piLayanan(ACT_SNOOZE, 32))
            .build()
        try {
            getSystemService(NotificationManager::class.java).notify(Notif.ID_ALARM, n)
        } catch (e: Exception) { }
        try { startActivity(i) } catch (e: Exception) { }

        mulaiSuara()
        getar(longArrayOf(0, 800, 400), 0)
        rute?.let { kirimStatus(it, max(jarakTerakhir, 0.0), jarakTitikTerakhir, false) }
    }

    private fun mulaiSuara() {
        hentikanSuara()
        val uri: Uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: Settings.System.DEFAULT_NOTIFICATION_URI
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(this@TrackingService, uri)
                isLooping = true
                prepare()
                start()
            }
        } catch (e: Exception) {
            player = null
        }
    }

    private fun hentikanSuara() {
        try { player?.stop() } catch (e: Exception) { }
        try { player?.release() } catch (e: Exception) { }
        player = null
    }

    private fun hentikanAlarm() {
        hentikanSuara()
        vibrator()?.cancel()
        alarmBunyi = false
        try { getSystemService(NotificationManager::class.java).cancel(Notif.ID_ALARM) } catch (e: Exception) { }
    }

    private fun tunda() {
        if (!berjalan) return
        jumlahTunda++
        hentikanAlarm()
        handler.removeCallbacks(ulangAlarm)
        handler.postDelayed(ulangAlarm, 60000L)
        perbaruiNotifTeks("Alarm ditunda 1 menit", "Ketuk “Sudah turun” saat alarm berikutnya")
    }

    private fun vibrator(): Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java)?.defaultVibrator
        else getSystemService(Vibrator::class.java)

    private fun getar(pola: LongArray, ulang: Int) {
        try {
            val v = vibrator() ?: return
            v.vibrate(
                VibrationEffect.createWaveform(pola, ulang),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
            )
        } catch (e: Exception) { }
    }

    // LocationListener (versi lama Android memerlukan ini)
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}
    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
}
