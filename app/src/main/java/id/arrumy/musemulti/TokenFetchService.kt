package id.arrumy.musemulti

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import kotlin.concurrent.thread

/**
 * Service sekali-jalan yang mengambil angka token di PROSES SLOT (:slotN).
 *
 * Satu service per slot — masing-masing dideklarasikan di AndroidManifest dengan
 * android:process=":slotN" sendiri. Tidak ada jalan lain: satu class service
 * yang sama tidak bisa didaftarkan dua kali dengan proses berbeda, dan cookie
 * slot N hanya bisa dibaca CookieManager di proses :slotN (direktori data
 * WebView "slotN"). Service ini ringan (tanpa WebView, tanpa notifikasi —
 * dimulai saat aplikasi di latar depan, jadi startService biasa diizinkan),
 * melakukan SATU fetch HTTP lalu berhenti sendiri (stopSelf). Tanpa timer,
 * tanpa polling, tanpa loop.
 *
 * Pemicu: MainActivity.onResume (saat layar Akun dibuka / aplikasi kembali
 * dibuka), paling sering 1 menit sekali per slot, hanya untuk slot yang
 * statusnya MASUK. Bila cookie kosong / jaringan gagal / parse gagal, service
 * diam-diam selesai tanpa mengubah apa pun — layar Akun tetap menampilkan
 * angka terakhir / entri manual.
 */
abstract class TokenFetchServiceBase : Service() {

    protected abstract val slotId: Int

    override fun onCreate() {
        super.onCreate()
        // WAJIB sebelum CookieManager dipakai: arahkan CookieManager proses ini
        // ke direktori data WebView slot ini.
        WebViewSetup.ensureDataDirectorySuffix(slotId)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        thread(name = "token-fetch-service-slot$slotId") {
            try {
                TokenFetcher.fetchNow(applicationContext, slotId)
            } catch (_: Exception) {
                // Gagal diam-diam.
            } finally {
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

class TokenFetchServiceSlot1 : TokenFetchServiceBase() {
    override val slotId = 1
}

class TokenFetchServiceSlot2 : TokenFetchServiceBase() {
    override val slotId = 2
}

class TokenFetchServiceSlot3 : TokenFetchServiceBase() {
    override val slotId = 3
}

class TokenFetchServiceSlot4 : TokenFetchServiceBase() {
    override val slotId = 4
}

class TokenFetchServiceSlot5 : TokenFetchServiceBase() {
    override val slotId = 5
}

class TokenFetchServiceSlot6 : TokenFetchServiceBase() {
    override val slotId = 6
}

class TokenFetchServiceSlot7 : TokenFetchServiceBase() {
    override val slotId = 7
}

class TokenFetchServiceSlot8 : TokenFetchServiceBase() {
    override val slotId = 8
}

class TokenFetchServiceSlot9 : TokenFetchServiceBase() {
    override val slotId = 9
}

class TokenFetchServiceSlot10 : TokenFetchServiceBase() {
    override val slotId = 10
}

/** Memulai service fetch untuk satu slot (aman dipanggil dari proses utama). */
object TokenFetchServiceStarter {
    fun start(context: Context, slotId: Int) {
        val cls = when (slotId) {
            1 -> TokenFetchServiceSlot1::class.java
            2 -> TokenFetchServiceSlot2::class.java
            3 -> TokenFetchServiceSlot3::class.java
            4 -> TokenFetchServiceSlot4::class.java
            5 -> TokenFetchServiceSlot5::class.java
            6 -> TokenFetchServiceSlot6::class.java
            7 -> TokenFetchServiceSlot7::class.java
            8 -> TokenFetchServiceSlot8::class.java
            9 -> TokenFetchServiceSlot9::class.java
            10 -> TokenFetchServiceSlot10::class.java
            else -> return
        }
        try {
            context.startService(Intent(context, cls))
        } catch (_: Exception) {
            // Mis. aplikasi sedang di latar saat pemicu datang — lewatkan saja;
            // fetch berikutnya terjadi saat layar Akun dibuka lagi.
        }
    }
}
