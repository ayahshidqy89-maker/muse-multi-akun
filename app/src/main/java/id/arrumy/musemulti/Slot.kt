package id.arrumy.musemulti

/**
 * Model data slot + token. Tidak ada logika Android di sini selain tipe data.
 *
 * Satu slot = satu akun Muse. Satu proses Android per slot (:slotN) + direktori
 * data WebView sendiri (setDataDirectorySuffix "slotN") membuat cookie tiap slot
 * benar-benar terpisah (§3.2).
 */

/** Status slot — HANYA dari URL + judul halaman (§3.4). Tanpa injeksi. */
enum class SlotStatus {
    MASUK,
    BELUM_LOGIN,
    TIDAK_AKTIF
}

data class SlotTab(
    /** Nama lengkap proyek, ditulis pengguna saat menekan "+ Tambah". */
    val name: String,
    /** Alamat proyek, hanya dimuat ulang saat tab diketuk. Tanpa dibaca isinya. */
    val url: String
)

/** Sumber angka token yang sedang ditampilkan. */
enum class TokenSource {
    /** Dibaca otomatis dari halaman Pemakaian Muse (HTTP fetch + parse). */
    AUTO,
    /** Diketik sendiri oleh pengguna dari halaman Pemakaian di dalam slot. */
    MANUAL
}

/**
 * Angka pemakaian dari halaman Pemakaian Muse (Settings → General → Usage).
 * Bar menunjukkan % yang SUDAH DIPAKAI — bukan sisa (§3.9).
 */
data class TokenData(
    /** % "Paket gratis" yang sudah dipakai (0..100). -1 = tidak ditemukan. */
    val freePercent: Int,
    /** Teks tanggal "Batas mingguan diatur ulang pada ..." (boleh kosong). */
    val freeResetText: String,
    /** % "Token tambahan" yang sudah dipakai (0..100). -1 = tidak ditemukan. */
    val extraPercent: Int,
    /** Sisa token tambahan, mis. "29 M" (boleh kosong bila tidak ditemukan). */
    val extraRemainingText: String,
    /** Waktu angka ini diperoleh (epoch millis). */
    val fetchedAtMillis: Long,
    val source: TokenSource
) {
    /** Benar bila blok "Paket gratis" berhasil dibaca. */
    fun hasFree(): Boolean = freePercent in 0..100

    /** Benar bila ada satu angka pun yang bisa ditampilkan. */
    fun hasAnything(): Boolean = hasFree() || extraPercent in 0..100
}
