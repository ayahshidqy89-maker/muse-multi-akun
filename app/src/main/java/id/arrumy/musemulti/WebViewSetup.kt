package id.arrumy.musemulti

import android.webkit.WebView

/**
 * Satu-satunya tempat WebView.setDataDirectorySuffix dipanggil.
 *
 * Aturan Android: suffix WAJIB dipanggil sebelum WebView pertama dibuat di proses itu,
 * dan hanya sekali per proses. Karena tiap slot berjalan di prosesnya sendiri (:slotN),
 * tiap proses memanggil ini sekali dengan suffix-nya sendiri — di SlotActivity.onCreate
 * (sebelum WebView dibuat) dan di TokenFetchService.onCreate (sebelum CookieManager
 * dipakai). Pemanggilan kedua dengan nilai yang sama diabaikan; bila proses ternyata
 * sudah memakai suffix lain, IllegalStateException ditangkap dan pemanggil harus
 * gagal secara aman (fetch token kembali ke angka terakhir / entri manual).
 */
object WebViewSetup {

    @Volatile
    private var appliedSuffix: String? = null

    @Synchronized
    fun ensureDataDirectorySuffix(slotId: Int) {
        val suffix = "slot$slotId"
        if (appliedSuffix == suffix) return
        try {
            WebView.setDataDirectorySuffix(suffix)
            appliedSuffix = suffix
        } catch (_: IllegalStateException) {
            // Suffix sudah terlanjur dipasang (atau WebView sudah dibuat).
            // Jangan crash: biarkan direktori yang sudah aktif, pemanggil akan
            // gagal aman (cookie kosong -> fetch gagal -> angka terakhir/manual).
        }
    }
}
