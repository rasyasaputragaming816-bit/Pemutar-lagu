# Pemutar Lagu — Android

Aplikasi Android dengan antarmuka HTML/CSS/JavaScript di WebView dan mesin audio native Media3 ExoPlayer + MediaSessionService.

## Build APK melalui GitHub Actions
1. Buka tab **Actions** di repository.
2. Pilih workflow **Build APK Android**.
3. Jalankan **Run workflow** atau tunggu build otomatis setelah commit ke `main`.
4. Buka workflow run yang selesai, lalu unduh artifact **Pemutar-Lagu-debug-apk**.
5. Ekstrak ZIP dan pasang `app-debug.apk` di perangkat Android.

## Mengedit antarmuka
HTML asli berada di `app/src/main/assets/index.html.gz` agar ukuran repository lebih kecil. Jalankan `python tools/unpack-ui.py`, edit `index.html` di root, lalu jalankan `python tools/pack-ui.py` sebelum commit.

## Arsitektur
- `MainActivity.kt`: WebView, Android Storage Access Framework, dan JavaScript Bridge.
- `MusicPlaybackService.kt`: Media3 ExoPlayer dan MediaSessionService untuk audio latar belakang/notifikasi.
- File M4A yang diimpor disalin bertahap ke penyimpanan privat aplikasi agar pemutar native tidak bergantung pada lifecycle WebView.
- UI mempertahankan IndexedDB/localStorage untuk koleksi, album, playlist, favorit, lirik, dan metadata visual.
- Kecepatan pemutaran tidak diubah. File sumber pengguna tidak dimodifikasi.

## Izin Android
- `INTERNET`: memuat font eksternal yang digunakan antarmuka.
- `FOREGROUND_SERVICE` dan `FOREGROUND_SERVICE_MEDIA_PLAYBACK`: pemutaran latar belakang.
- `POST_NOTIFICATIONS`: diminta pada Android 13+ untuk notifikasi media.
- Tidak meminta izin baca seluruh penyimpanan; pemilihan file memakai Storage Access Framework.

## Catatan
Build pertama menghasilkan **debug APK** untuk uji perangkat, bukan APK release bertanda tangan Play Store. Uji pemilihan M4A, pemutaran, pause/seek, notifikasi, layar mati, dan pemulihan koleksi pada perangkat fisik sebelum dipakai sehari-hari.
