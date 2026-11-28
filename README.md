# Alarm Lokasi

Alarm turun kendaraan berbasis GPS (kereta, KRL, bus, TransJakarta).

## Fitur
- Tujuan dari pencarian (OpenStreetMap), tekan lama di peta, atau "Pakai lokasi saya".
- Dua mode pemicu:
  - **Dekat tujuan**: siap-siap di radius luar (mis. 1 km), alarm di radius dalam (mis. 300 m).
  - **Setelah lewat titik**: siap-siap saat melewati stasiun/halte sebelumnya, alarm saat dekat tujuan.
- Dua tahap: getar + notifikasi → alarm layar penuh (tetap bunyi di mode senyap).
- Deteksi "tujuan terlewat", perkiraan posisi saat GPS hilang, GPS adaptif hemat baterai.
- Rute favorit (1 ketuk langsung mulai) dan riwayat.

## Build APK (GitHub Actions)
1. Buat repo baru (mis. `alarm-lokasi`), unggah SEMUA isi folder ini termasuk folder `.github`.
2. Buka tab **Actions** → workflow **Build APK** berjalan otomatis (atau klik *Run workflow*).
3. Setelah selesai (±5 menit), unduh artefak **AlarmLokasi-apk** → ekstrak → `AlarmLokasi.apk`.

APK ditandatangani dengan kunci tetap (`app/alarmlokasi.keystore`), jadi versi baru bisa dipasang menimpa versi lama.
