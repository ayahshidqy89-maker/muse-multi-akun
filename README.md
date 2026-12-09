# Muse Multi Akun (Arrumy)

Wadah WebView multi-akun untuk Muse (`muse.ai`) — **versi TANPA OTOMATISASI**.
Tiap akun punya slot sendiri dengan sesi sendiri. Login dilakukan pengguna
sendiri di dalam WebView; aplikasi tidak pernah meminta, menyimpan, atau
melihat kata sandi.

- Nama: **Muse Multi Akun (Arrumy)** — label launcher "Muse Multi Akun"
- Package: `id.arrumy.musemulti` — versionCode 1 / versionName 1.0.0
- Bahasa: Kotlin + AndroidX — AGP 8.5.2, Kotlin 1.9.24, Gradle 8.7, JDK 17
- compileSdk 36 / targetSdk 36 / minSdk 28 (minSdk 28 karena
  `setDataDirectorySuffix` butuh API 28+)

## Yang dibangun

- **Slot WebView terpisah per akun (maks 10).** Satu proses per slot
  (`activity-alias` `:slot1`..`:slot10`) + `WebView.setDataDirectorySuffix("slotN")`
  sebelum WebView pertama dibuat di proses itu — cookie tiap slot benar-benar
  terpisah. 2 slot bawaan: **id** (Musaa'id) dan **mus** (Musaa'id2).
- **Tab proyek atas** di layar Sesi: `⌂ Utama | 1 | 2 | + Tambah`. Tab cuma
  angka, tab aktif kuning. Tekan-tahan tab → tooltip popup nama lengkap proyek.
  Nama proyek aktif selalu tertulis kecil di bawah nama slot di appbar.
  `+ Tambah` menempel di kanan (terpisah dari baris tab yang bisa digeser),
  selalu kelihatan penuh; menekan-nya menyimpan URL yang sedang terbuka
  sebagai tab baru. Tab disimpan per slot; `⌂ Utama` memuat `https://muse.ai`.
- **Keep-alive**: foreground service (tipe `dataSync`) + partial WakeLock +
  notifikasi tetap ("Slot Muse tetap hidup — N akun aktif"). Hanya menjaga
  proses tetap hidup; tidak membaca/mengirim apa pun; bisa dimatikan dari
  Pengaturan.
- **Layar**: Akun (daftar slot + status + token), Sesi (WebView + tab),
  Pengaturan (keep-alive, notifikasi, avatar + nama slot, hapus data per slot,
  pengecualian baterai, Tentang). Status slot HANYA dari URL + judul halaman.
- **Kamera + mikrofon** lewat file chooser standar WebView
  (`onShowFileChooser`): pilih berkas → kamera → foto (FileProvider) →
  kembali ke WebView; mikrofon web Muse lewat izin `RECORD_AUDIO`.
  Keduanya izin runtime, hanya diminta saat pengguna menekan kamera/mikrofon.
- **Indikator token** di bawah tiap kartu slot (tulisan sama seperti halaman
  Pemakaian Muse): "Paket gratis" + "% digunakan" + "Batas mingguan diatur
  ulang pada [tanggal]"; "Token tambahan" + "% digunakan (sisa X M token)" +
  "Tidak pernah kedaluwarsa". Bar = % yang SUDAH DIPAKAI (hijau, merah bila
  ≥90%). Baca otomatis paling sering 1 menit sekali + saat layar Akun dibuka
  + saat aplikasi kembali dibuka; bila gagal, dipakai angka terakhir —
  tanpa pop-up. **Fallback entri manual wajib ada** (lihat bawah).
- **Visual Neo-Brutalism**: latar `#FFDE59`, appbar `#FF90E8`, garis hitam 3px,
  bayangan keras tanpa blur, sudut tajam, avatar kotak. Font: Staatliches
  (judul/logo) + Baloo 2 variable (header 800 + isi 400), keduanya OFL
  (lisensi di `app/src/main/assets/licenses/`).

## Yang TIDAK ada di versi ini (ditahan, bukan dibatalkan selamanya)

Ruang Obrolan (§4 spek), pengawas "jawaban selesai" (§3.10), dan — sebagai
bagian yang DITAHAN — tidak ada otomatisasi apa pun: tidak ada pengiriman
pesan oleh aplikasi, tidak ada pembacaan isi percakapan, tidak ada baca token
otomatis yang memakai injeksi. (Baca token otomatis di versi ini memakai HTTP
fetch + parse — lihat bawah.)

## Indikator token — cara kerja + batas jujur

**Baca otomatis: terimplementasi, BELUM terverifikasi dengan sesi sungguhan
(verifikasi sesungguhnya baru bisa sesudah APK dipasang dan login); fallback
entri manual: ada.**

- URL yang diambil: `https://muse.ai/settings` — halaman Pengaturan aplikasi
  web Muse, tempat panel Pemakaian (Settings → General → Usage) berada.
  Konstanta: `TokenFetcher.USAGE_PAGE_URL`. Ini halaman web biasa, BUKAN
  endpoint API; tidak ada endpoint API yang ditebak/dipakai. Bila halaman
  itu tidak mengembalikan 200, dicoba `https://muse.ai` sebagai cadangan.
- Cara: HTTP GET biasa (`HttpURLConnection`) dengan cookie sesi slot itu
  (`CookieManager.getInstance().getCookie(...)`) + User-Agent peramban biasa,
  lalu parse HTML dengan Jsoup: persen "Paket gratis", tanggal reset, persen
  "Token tambahan", sisa "X M token". Hanya membaca; tidak ada pengiriman.
- Kenapa fetch jalan di proses slot: `CookieManager` itu per proses — dari
  proses utama hanya terlihat cookie proses utama (kosong). Karena itu ada
  `TokenFetchService` (satu service per slot, proses `:slotN`) yang dipicu
  dari layar Akun, plus fetch dari `SlotActivity` saat slot itu terbuka.
  Keduanya menulis ke berkas keadaan slot yang dibaca layar Akun.
- **Batas yang harus diketahui**: panel Pemakaian Muse dirender JavaScript di
  dalam aplikasi web `muse.ai` (Settings → General → Usage); tidak ada URL
  `/usage` tersendiri. Karena itu angka-angka biasanya TIDAK ada di HTML awal
  yang dikembalikan server — parse akan gagal. Bila parse gagal: aplikasi
  diam-diam memakai angka terakhir yang diketahui; bila belum ada angka sama
  sekali, tampil "Belum ada angka token — ketuk untuk isi manual". Tanpa
  pop-up, tanpa tebakan, tanpa endpoint API.
- **Entri manual** (layar Akun — ketuk blok token — atau Pengaturan):
  pengguna mengetik sendiri angka yang ia baca dari halaman Pemakaian di
  dalam slot. Angka manual ditampilkan dengan label jelas
  "ENTRI MANUAL • diubah HH:MM, d MMM yyyy" sampai dihapus
  ("Kembali ke otomatis"). Bila sudah ada angka otomatis, dialog manual
  sudah terisi angka itu supaya tinggal dikoreksi.

## Hapus data per slot — cara yang dipilih

Penghapusan dijalankan **DI DALAM proses slot itu** (`:slotN`), lewat
`SlotActivity` mode wipe (dipicu dari Pengaturan / hapus slot / tambah slot
dengan nomor bekas). Alasannya: `CookieManager` / `WebStorage` / `WebView`
yang dipanggil di proses lain menyentuh direktori data proses lain — hanya
di proses `:slotN` (sesudah `setDataDirectorySuffix("slotN")`) ketiganya
menyentuh direktori slot itu. Yang dibersihkan: semua cookie, semua
WebStorage (localStorage/sessionStorage/IndexedDB), cache disk, data
formulir, riwayat, HTTP auth. Yang TIDAK ikut dihapus: tab, nama slot, dan
entri token manual (data aplikasi, bukan sesi). Status slot kembali
"Tidak aktif" dan angka token otomatis dibuang (sudah basi tanpa sesi).
Alternatif yang TIDAK dipilih: menghapus folder `app_webview_slotN` langsung
dari disk — jalurnya tidak didokumentasikan dan balapan dengan proses yang
masih jalan; API resmi di atas sudah cukup (sesi = cookie, dan cookie
pasti terhapus).

## Keadaan lintas proses

Keadaan tiap slot disimpan sebagai SATU berkas JSON
(`filesDir/slot_state_<n>.json`), bukan SharedPreferences — karena keadaan
ditulis dari dua proses (utama + slot) dan SharedPreferences di-cache per
proses (bisa basi). Tulis atomik (berkas sementara + pindah atomik) di bawah
kunci berkas antar-proses. Pengaturan aplikasi saja (keep-alive, notifikasi,
daftar slot) memakai SharedPreferences proses utama.

## Izin (tepat §5.1, tidak lebih)

`INTERNET`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`,
`WAKE_LOCK`, `POST_NOTIFICATIONS`, `CAMERA`, `RECORD_AUDIO`.
Tanpa SMS, kontak, lokasi, penyimpanan, telepon. Pengecualian optimasi
baterai dibuka lewat halaman pengaturan sistem (tanpa izin tambahan).

## Build

```sh
./gradlew assembleRelease        # APK di app/build/outputs/apk/release/
./gradlew testDebugUnitTest      # uji parse token (fungsi murni)
```

Build resmi lewat GitHub Actions (`.github/workflows/build.yml`): checkout →
JDK 17 → Gradle 8.7 → Android SDK (platform 36) → pemeriksaan keamanan §11
(grep injeksi/polling/analitik — gagalkan build bila ada) → unit test →
keystore dari GitHub Secrets (v1 + v2 signing hidup) → `assembleRelease` →
upload artifact APK. Keystore/sandi TIDAK ADA di repo. Secrets yang harus
dibuat (oleh Imron): `ARUMMY_KEYSTORE_BASE64`, `ARUMMY_KEYSTORE_PASSWORD`,
`ARUMMY_KEY_ALIAS`, `ARUMMY_KEY_PASSWORD`. Bila secret keystore belum ada,
build tetap jalan (APK tanpa tanda tangan) supaya pemeriksaan keamanan +
unit test tetap terperiksa.

Gradle wrapper 8.7 sudah dibundel (`gradle/wrapper/gradle-wrapper.jar` resmi
dari repo Gradle tag v8.7.0, `distributionSha256Sum` tercantum di
`gradle-wrapper.properties`).

## Uji di HP (sesudah APK dipasang)

1. Login `id` di slot 1, login `mus` di slot 2 → buka slot 1: sesi slot 1
   tetap milik akun 1 (bukti pisah sesi).
2. Matikan keep-alive → proses slot mati → buka lagi → sesi tetap ada
   (cookie tersimpan per slot).
3. Tab: buka proyek di slot → `+ Tambah` → pindah tab angka → tekan-tahan
   tab → tooltip nama proyek muncul.
4. Token: buka slot yang sudah login → kembali ke Akun → bila angka tidak
   muncul (halaman dirender JS), ketuk blok token → isi manual → label
   "ENTRI MANUAL" tampil.
5. Kamera: di dalam slot, ketuk lampiran → pilih kamera → foto → foto
   terkirim ke Muse. Mikrofon: ketuk tombol mikrofon web → izin diminta →
   suara jalan.
6. Hapus data: Pengaturan → slot → "Hapus data" → slot harus login lagi;
   slot lain tidak terganggu.

## Hal yang belum bisa diverifikasi di sini (butuh HP + sesi sungguhan)

- Baca token otomatis (cookie di proses service tanpa WebView + isi HTML
  halaman Pengaturan) — lihat "batas jujur" di atas.
- `CookieManager.getCookie` di proses service `:slotN` (tanpa WebView yang
  pernah dibuat di proses itu) mengembalikan cookie slot — bila ternyata
  kosong, fetch gagal aman dan entri manual yang dipakai; fetch dari
  `SlotActivity` (WebView sudah ada) tetap jalan.
- AGP 8.5.2 + compileSdk/targetSdk 36: kombinasi ini mengikuti spek §5
  (persis pola Adzan); bila AGP 8.5.2 menolak SDK 36 di CI, naikkan AGP ke
  versi yang mendukung SDK 36 (satu baris di `build.gradle.kts` root).
- Heuristik status (URL + judul): halaman login Muse yang sebenarnya bisa
  berjudul/ber-URL berbeda dari yang diasumsikan — status "Masuk" vs
  "Belum login" perlu dicek dengan login sungguhan.
