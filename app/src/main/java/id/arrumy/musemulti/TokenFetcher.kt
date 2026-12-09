package id.arrumy.musemulti

import android.content.Context
import android.content.Intent
import android.webkit.CookieManager
import org.jsoup.Jsoup
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Baca angka token TANPA injeksi JavaScript sama sekali.
 *
 * Cara (sesuai re-scope token): ambil halaman Pengaturan aplikasi web Muse lewat
 * HTTP biasa (HttpURLConnection), memakai cookie sesi slot itu sendiri dari
 * CookieManager, lalu parse angkanya dari HTML dengan Jsoup. Hanya membaca —
 * tidak ada pengiriman, tidak ada injeksi JavaScript, tidak ada endpoint API.
 *
 * BATAS JUJUR — baca komentar di [USAGE_PAGE_URL]: panel Pemakaian Muse adalah
 * panel yang dirender JavaScript di dalam aplikasi web muse.ai (Settings →
 * General → Usage); tidak ada URL /usage tersendiri. Karena itu angka-angka
 * biasanya TIDAK ada di HTML awal yang dikembalikan server — parse akan gagal
 * dan aplikasi diam-diam memakai angka terakhir / entri manual (tanpa pop-up).
 * Entri manual adalah jalan yang bisa diandalkan; baca otomatis ini
 * best-effort dan BELUM terverifikasi dengan sesi sungguhan (verifikasi
 * sesungguhnya baru bisa sesudah APK dipasang dan login).
 *
 * Kenapa fetch harus jalan di PROSES SLOT (:slotN)? CookieManager itu per proses
 * dan cookie tiap slot tersimpan di direktori data WebView proses itu
 * (setDataDirectorySuffix "slotN"). Dari proses utama, CookieManager hanya
 * melihat cookie proses utama (kosong). Karena itu fetch dipicu dari dua tempat
 * yang sama-sama berjalan di proses slot:
 *  1. [TokenFetchService] — service ringan di proses :slotN, dimulai dari layar
 *     Akun saat layar dibuka / aplikasi kembali dibuka (paling sering 1 menit
 *     sekali per slot, hanya untuk slot yang statusnya MASUK).
 *  2. SlotActivity — saat WebView slot itu melaporkan status MASUK.
 * Keduanya memanggil [fetchNow] yang sama dan menulis hasilnya ke berkas keadaan
 * slot ([SlotStore]) — berkas itulah yang dibaca layar Akun (proses utama).
 */
object TokenFetcher {

    /** Layar utama slot — tab "⌂ Utama" memuat alamat ini. */
    const val MUSE_HOME_URL = "https://muse.ai"

    /**
     * Halaman Pengaturan aplikasi web Muse — tempat panel Pemakaian
     * (Settings → General → Usage) berada.
     *
     * Ini halaman web biasa yang sama dengan yang pengguna lihat di dalam slot,
     * BUKAN endpoint API (tidak ada endpoint API yang ditebak/dipakai di sini).
     * Catatan: panel Pemakaian dirender JavaScript di dalam aplikasi web muse.ai
     * dan tidak ada URL /usage tersendiri — jadi angka biasanya tidak ada di
     * HTML awal; bila parse gagal, berlaku fallback (angka terakhir / manual).
     */
    const val USAGE_PAGE_URL = "https://muse.ai/settings"

    /** User-Agent peramban biasa, supaya server mengembalikan halaman web biasa. */
    const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    /** Pembacaan paling sering 1 menit sekali per slot. */
    const val FETCH_MIN_INTERVAL_MS = 60_000L

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 20_000
    private const val MAX_BODY_BYTES = 2 * 1024 * 1024

    /** Broadcast lokal (tidak diekspor) bila angka token satu slot berubah. */
    const val ACTION_TOKEN_UPDATED = "id.arrumy.musemulti.TOKEN_UPDATED"
    const val EXTRA_UPDATED_SLOT_ID = "slot_id"

    /**
     * Picu satu kali fetch bila sudah lewat [FETCH_MIN_INTERVAL_MS] sejak percobaan
     * terakhir. Aman dipanggil dari UI thread proses UTAMA: pemeriksaan throttle
     * cepat, lalu fetch dijalankan oleh [TokenFetchService] di PROSES SLOT
     * (:slotN) — hanya di situ CookieManager mengembalikan cookie slot itu.
     * Mengembalikan benar bila fetch dimulai. Tidak pernah menampilkan pop-up;
     * kegagalan diam-diam memakai angka terakhir.
     */
    fun fetchIfDueAsync(context: Context, slotId: Int): Boolean {
        val appContext = context.applicationContext
        val state = SlotStore.readState(appContext, slotId)
        val now = System.currentTimeMillis()
        if (now - state.lastFetchAttemptAt < FETCH_MIN_INTERVAL_MS) return false
        // Catat percobaan DULU supaya pemicu beruntun tidak menumpuk service.
        SlotStore.updateState(appContext, slotId) { it.copy(lastFetchAttemptAt = now) }
        TokenFetchServiceStarter.start(appContext, slotId)
        return true
    }

    /**
     * Sama seperti [fetchIfDueAsync], tapi untuk pemanggil yang SUDAH berada di
     * proses slot :slotN (SlotActivity): fetch jalan di thread latar proses ini
     * sendiri, tanpa service. Jangan dipanggil dari proses utama — cookie slot
     * tidak ada di sana.
     */
    fun fetchIfDueInSlotProcessAsync(context: Context, slotId: Int): Boolean {
        val appContext = context.applicationContext
        val state = SlotStore.readState(appContext, slotId)
        val now = System.currentTimeMillis()
        if (now - state.lastFetchAttemptAt < FETCH_MIN_INTERVAL_MS) return false
        SlotStore.updateState(appContext, slotId) { it.copy(lastFetchAttemptAt = now) }
        thread(name = "token-fetch-slot$slotId") {
            try {
                fetchNow(appContext, slotId)
            } catch (_: Exception) {
                // Gagal diam-diam: angka terakhir / entri manual tetap ditampilkan.
            }
        }
        return true
    }

    /**
     * Satu kali fetch + parse + simpan. HARUS dipanggil di thread latar dan di
     * PROSES SLOT (:slotN) — hanya di situ CookieManager mengembalikan cookie
     * slot itu. Mengembalikan data bila berhasil, null bila gagal di langkah
     * mana pun (tidak login, tidak ada cookie, jaringan gagal, parse gagal).
     * Tidak melempar kecuali galat tak terduga; pemanggil menelan semuanya.
     */
    fun fetchNow(context: Context, slotId: Int): TokenData? {
        val now = System.currentTimeMillis()
        WebViewSetup.ensureDataDirectorySuffix(slotId)
        val cookies = try {
            CookieManager.getInstance().getCookie(USAGE_PAGE_URL)
        } catch (_: Exception) {
            null
        }
        if (cookies.isNullOrBlank()) return null // belum login di proses ini
        val html = downloadUsageHtml(cookies) ?: return null
        val parsed = parseUsageHtml(html, now) ?: return null
        SlotStore.updateState(context, slotId) {
            it.copy(
                autoFreePercent = parsed.freePercent,
                autoFreeReset = parsed.freeResetText,
                autoExtraPercent = parsed.extraPercent,
                autoExtraRemaining = parsed.extraRemainingText,
                autoFetchedAt = parsed.fetchedAtMillis
            )
        }
        notifyUpdated(context, slotId)
        return parsed
    }

    /**
     * Unduh HTML halaman Pengaturan dengan cookie sesi slot. Hanya host muse.ai
     * yang diambil — bila redirect membawa ke host lain, batalkan.
     */
    private fun downloadUsageHtml(cookies: String): String? {
        for (urlString in listOf(USAGE_PAGE_URL, MUSE_HOME_URL)) {
            var connection: HttpURLConnection? = null
            try {
                val url = URL(urlString)
                connection = url.openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.instanceFollowRedirects = true
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.setRequestProperty("Cookie", cookies)
                connection.setRequestProperty("User-Agent", BROWSER_USER_AGENT)
                connection.setRequestProperty("Accept", "text/html,application/xhtml+xml")
                connection.setRequestProperty("Accept-Language", "id-ID,id;q=0.9,en;q=0.8")
                connection.connect()
                if (connection.responseCode != HttpURLConnection.HTTP_OK) continue
                val host = connection.url.host ?: continue
                if (host != "muse.ai" && !host.endsWith(".muse.ai")) continue
                val out = ByteArrayOutputStream()
                connection.inputStream.use { input ->
                    // Baca aliran sampai habis (bukan polling — berhenti di akhir
                    // aliran, dan dibatasi MAX_BODY_BYTES).
                    val buffer = ByteArray(8192)
                    var total = 0
                    var read = input.read(buffer)
                    while (read >= 0) {
                        total += read
                        if (total > MAX_BODY_BYTES) return null // halaman tak wajar besar
                        out.write(buffer, 0, read)
                        read = input.read(buffer)
                    }
                }
                return String(out.toByteArray(), Charsets.UTF_8)
            } catch (_: Exception) {
                continue // coba URL berikutnya; gagal total -> null
            } finally {
                connection?.disconnect()
            }
        }
        return null
    }

    /**
     * Parse angka dari HTML halaman Pemakaian. Fungsi murni (tanpa Android) —
     * bisa diuji unit tanpa perangkat.
     *
     * Yang dicari — tulisan SAMA seperti halaman Pemakaian Muse:
     *  "Paket gratis" + "% digunakan", di bawahnya "Batas mingguan diatur ulang
     *  pada [tanggal]"; "Token tambahan" + "% digunakan (sisa X M token)",
     *  di bawahnya "Tidak pernah kedaluwarsa".
     * Mengembalikan null bila blok "Paket gratis" tidak ditemukan (halaman
     * dirender JS sehingga angkanya tidak ada di HTML awal — kasus yang umum).
     */
    fun parseUsageHtml(html: String, fetchedAtMillis: Long): TokenData? {
        val bodyText = try {
            Jsoup.parse(html).body()?.wholeText() ?: return null
        } catch (_: Exception) {
            return null
        }
        // Ratakan spasi (termasuk non-breaking space) supaya regex konteks stabil.
        val text = bodyText.replace('\u00A0', ' ').replace(Regex("\\s+"), " ")

        val freePercent = percentAfter(
            text,
            listOf("Paket gratis", "Free plan")
        ) ?: return null
        if (freePercent !in 0..100) return null

        val freeReset = textAfter(
            text,
            listOf("Batas mingguan diatur ulang pada", "Weekly limit resets on")
        )
        val extraPercent = percentAfter(
            text,
            listOf("Token tambahan", "Additional tokens")
        ) ?: -1
        val extraRemaining = remainingAfter(
            text,
            listOf("Token tambahan", "Additional tokens")
        )
        return TokenData(
            freePercent = freePercent,
            freeResetText = freeReset,
            extraPercent = extraPercent,
            extraRemainingText = extraRemaining,
            fetchedAtMillis = fetchedAtMillis,
            source = TokenSource.AUTO
        )
    }

    /**
     * Persen pertama ("% ...") dalam 400 karakter sesudah salah satu label.
     * Contoh teks: "Paket gratis 100% digunakan Batas mingguan diatur ulang ...".
     */
    private fun percentAfter(text: String, labels: List<String>): Int? {
        val lower = text.lowercase()
        for (label in labels) {
            val idx = lower.indexOf(label.lowercase())
            if (idx < 0) continue
            val window = text.substring(idx, minOf(text.length, idx + label.length + 400))
            val match = Regex("(\\d{1,3})(?:[.,]\\d+)?\\s*%").find(window) ?: continue
            return match.groupValues[1].toIntOrNull()
        }
        return null
    }

    /**
     * Teks tanggal sesudah label. Cari pola tanggal ("10 Des", "10 Desember 2026",
     * "Oct 5") di potongan sesudah label; bila tidak ada, ambil maksimal 3 kata
     * pertama. Potongan dipotong dulu di label blok berikutnya bila menempel.
     */
    private fun textAfter(text: String, labels: List<String>): String {
        val lower = text.lowercase()
        for (label in labels) {
            val idx = lower.indexOf(label.lowercase())
            if (idx < 0) continue
            val start = idx + label.length
            val window = text.substring(start, minOf(text.length, start + 80))
            val cutAt = listOf("token tambahan", "additional tokens", "tidak pernah", "never expires")
                .mapNotNull { key -> window.lowercase().indexOf(key).takeIf { it >= 0 } }
                .minOrNull() ?: window.length
            val clean = window.substring(0, cutAt).trim()
            val datePattern = Regex(
                "(\\d{1,2}\\s+(?:Jan|Feb|Mar|Apr|Mei|Jun|Jul|Agu|Sep|Okt|Nov|Des)[a-z]*\\s*\\d{0,4}" +
                    "|(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\\s+\\d{1,2}(?:,?\\s*\\d{4})?)",
                RegexOption.IGNORE_CASE
            )
            val match = datePattern.find(clean)
            if (match != null) return match.groupValues[1].trim().trimEnd(',').trim()
            return clean.split(" ").filter { it.isNotBlank() }.take(3).joinToString(" ")
        }
        return ""
    }

    /**
     * Sisa token tambahan sesudah label, mis. "sisa 29 M token" -> "29 M".
     * Bila tidak ada, kembalikan "" (tampilan memakai "-").
     */
    private fun remainingAfter(text: String, labels: List<String>): String {
        val lower = text.lowercase()
        val pattern = Regex(
            "sisa\\s+([0-9]+(?:[.,][0-9]+)?\\s*(?:M|JT|juta|B|K|rb)?)\\s*token",
            RegexOption.IGNORE_CASE
        )
        for (label in labels) {
            val idx = lower.indexOf(label.lowercase())
            if (idx < 0) continue
            val window = text.substring(idx, minOf(text.length, idx + label.length + 600))
            val match = pattern.find(window) ?: continue
            return match.groupValues[1].trim()
        }
        return ""
    }

    fun notifyUpdated(context: Context, slotId: Int) {
        try {
            val intent = Intent(ACTION_TOKEN_UPDATED)
                .setPackage(context.packageName)
                .putExtra(EXTRA_UPDATED_SLOT_ID, slotId)
            context.sendBroadcast(intent)
        } catch (_: Exception) {
        }
    }
}
