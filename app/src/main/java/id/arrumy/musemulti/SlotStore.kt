package id.arrumy.musemulti

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Warna avatar slot — palet Neo-Brutalism (§3.7).
 */
object SlotColors {
    val PALETTE = intArrayOf(
        0xFFFF90E8.toInt(), // pink
        0xFF7FDBFF.toInt(), // cyan
        0xFFB6F09C.toInt(), // hijau limau
        0xFFFFDE59.toInt(), // kuning
        0xFF00E676.toInt(), // hijau
        0xFFFF5252.toInt()  // merah
    )

    fun colorFor(index: Int): Int = PALETTE[Math.floorMod(index, PALETTE.size)]
}

/**
 * Seluruh keadaan satu slot, disimpan sebagai SATU berkas JSON di filesDir:
 * `slot_state_<n>.json`.
 *
 * Kenapa berkas, bukan SharedPreferences? Keadaan slot ditulis dari DUA proses:
 * proses utama (nama, warna, tab, entri token manual) dan proses slot :slotN
 * (URL + judul terakhir, status, hasil baca token otomatis). SharedPreferences
 * di-cache per proses, jadi proses utama bisa membaca nilai basi sesudah proses
 * slot menulis. Berkas dibaca ulang dari disk setiap kali — selalu segar.
 * Tulis dilakukan atomik (berkas sementara + pindah atomik) dan di bawah kunci
 * berkas antar-proses, supaya dua proses tidak menimpa satu sama lain.
 */
data class SlotState(
    val id: Int,
    val name: String,
    /** Inisial avatar, mis. "id" / "mus". */
    val shortName: String,
    val colorIndex: Int,
    val tabs: List<SlotTab>,
    /** 0 = tab "⌂ Utama", 1..n = tab proyek. */
    val activeTabIndex: Int,
    val lastUrl: String,
    val lastTitle: String,
    val status: SlotStatus,
    /** Benar selama SlotActivity slot ini sedang terbuka. */
    val activeNow: Boolean,
    val lastActiveAt: Long,
    // --- Token: entri manual (ditulis proses utama) ---
    val manualUse: Boolean,
    val manualFreePercent: Int, // -1 = tidak diisi
    val manualFreeReset: String,
    val manualExtraPercent: Int, // -1 = tidak diisi
    val manualExtraRemaining: String,
    val manualUpdatedAt: Long, // 0 = belum pernah
    // --- Token: hasil baca otomatis (ditulis proses slot) ---
    val autoFreePercent: Int, // -1 = belum pernah berhasil dibaca
    val autoFreeReset: String,
    val autoExtraPercent: Int, // -1 = tidak ditemukan
    val autoExtraRemaining: String,
    val autoFetchedAt: Long, // 0 = belum pernah berhasil dibaca
    val lastFetchAttemptAt: Long // 0 = belum pernah dicoba
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("shortName", shortName)
        put("colorIndex", colorIndex)
        put("tabs", JSONArray().apply {
            for (t in tabs) put(JSONObject().apply {
                put("name", t.name)
                put("url", t.url)
            })
        })
        put("activeTabIndex", activeTabIndex)
        put("lastUrl", lastUrl)
        put("lastTitle", lastTitle)
        put("status", status.name)
        put("activeNow", activeNow)
        put("lastActiveAt", lastActiveAt)
        put("manualUse", manualUse)
        put("manualFreePercent", manualFreePercent)
        put("manualFreeReset", manualFreeReset)
        put("manualExtraPercent", manualExtraPercent)
        put("manualExtraRemaining", manualExtraRemaining)
        put("manualUpdatedAt", manualUpdatedAt)
        put("autoFreePercent", autoFreePercent)
        put("autoFreeReset", autoFreeReset)
        put("autoExtraPercent", autoExtraPercent)
        put("autoExtraRemaining", autoExtraRemaining)
        put("autoFetchedAt", autoFetchedAt)
        put("lastFetchAttemptAt", lastFetchAttemptAt)
    }

    companion object {
        fun default(id: Int): SlotState = SlotState(
            id = id,
            name = "Slot $id",
            shortName = id.toString(),
            colorIndex = (id - 1) % SlotColors.PALETTE.size,
            tabs = emptyList(),
            activeTabIndex = 0,
            lastUrl = "",
            lastTitle = "",
            status = SlotStatus.TIDAK_AKTIF,
            activeNow = false,
            lastActiveAt = 0L,
            manualUse = false,
            manualFreePercent = -1,
            manualFreeReset = "",
            manualExtraPercent = -1,
            manualExtraRemaining = "",
            manualUpdatedAt = 0L,
            autoFreePercent = -1,
            autoFreeReset = "",
            autoExtraPercent = -1,
            autoExtraRemaining = "",
            autoFetchedAt = 0L,
            lastFetchAttemptAt = 0L
        )

        fun fromJson(id: Int, json: JSONObject): SlotState {
            val tabs = mutableListOf<SlotTab>()
            val arr = json.optJSONArray("tabs")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    tabs.add(SlotTab(o.optString("name", ""), o.optString("url", "")))
                }
            }
            val status = try {
                SlotStatus.valueOf(json.optString("status", "TIDAK_AKTIF"))
            } catch (_: IllegalArgumentException) {
                SlotStatus.TIDAK_AKTIF
            }
            return SlotState(
                id = id,
                name = json.optString("name", "Slot $id"),
                shortName = json.optString("shortName", id.toString()),
                colorIndex = json.optInt("colorIndex", (id - 1) % SlotColors.PALETTE.size),
                tabs = tabs,
                activeTabIndex = json.optInt("activeTabIndex", 0),
                lastUrl = json.optString("lastUrl", ""),
                lastTitle = json.optString("lastTitle", ""),
                status = status,
                activeNow = json.optBoolean("activeNow", false),
                lastActiveAt = json.optLong("lastActiveAt", 0L),
                manualUse = json.optBoolean("manualUse", false),
                manualFreePercent = json.optInt("manualFreePercent", -1),
                manualFreeReset = json.optString("manualFreeReset", ""),
                manualExtraPercent = json.optInt("manualExtraPercent", -1),
                manualExtraRemaining = json.optString("manualExtraRemaining", ""),
                manualUpdatedAt = json.optLong("manualUpdatedAt", 0L),
                autoFreePercent = json.optInt("autoFreePercent", -1),
                autoFreeReset = json.optString("autoFreeReset", ""),
                autoExtraPercent = json.optInt("autoExtraPercent", -1),
                autoExtraRemaining = json.optString("autoExtraRemaining", ""),
                autoFetchedAt = json.optLong("autoFetchedAt", 0L),
                lastFetchAttemptAt = json.optLong("lastFetchAttemptAt", 0L)
            )
        }

    /**
     * Status dari URL + judul saja (§3.4). Heuristik yang jujur:
     * halaman login Muse mengandung "login"/"sign in"; halaman muse.ai lain yang
     * berhasil dimuat berarti sesi sedang masuk (bila belum login, muse.ai
     * mengarahkan ke halaman login). URL di luar muse.ai bukan status slot.
     */
    fun deriveStatus(url: String, title: String): SlotStatus {
        if (url.isBlank()) return SlotStatus.TIDAK_AKTIF
        val u = url.lowercase()
        if (!u.contains("muse.ai")) return SlotStatus.TIDAK_AKTIF
        val t = title.lowercase()
        if (u.contains("login") || u.contains("signin") || u.contains("sign-in") ||
            t.contains("log in") || t.contains("sign in")
        ) {
            return SlotStatus.BELUM_LOGIN
        }
        return SlotStatus.MASUK
    }
    }
}

object SlotStore {

    const val MAX_SLOTS = 10
    private const val APP_PREFS = "app_settings"
    private const val KEY_INITIALIZED = "initialized"
    private const val KEY_SLOT_IDS = "slot_ids"
    private const val KEY_USED_NUMBERS = "used_numbers"
    private const val KEY_KEEP_ALIVE = "keep_alive"
    private const val KEY_NOTIFICATIONS = "notifications"

    private fun stateFile(context: Context, slotId: Int): File =
        File(context.filesDir, "slot_state_$slotId.json")

    private fun lockFile(context: Context, slotId: Int): File =
        File(context.filesDir, "slot_state_$slotId.lock")

    /** Baca keadaan slot; bila berkas belum ada/rusak, kembalikan bawaan. */
    fun readState(context: Context, slotId: Int): SlotState {
        return try {
            val file = stateFile(context, slotId)
            if (!file.exists()) return SlotState.default(slotId)
            SlotState.fromJson(slotId, JSONObject(file.readText(Charsets.UTF_8)))
        } catch (_: Exception) {
            SlotState.default(slotId)
        }
    }

    /**
     * Ubah keadaan slot secara atomik (baca-ubah-tulis di bawah kunci berkas
     * antar-proses). Dipakai dari proses utama DAN proses slot.
     */
    fun updateState(context: Context, slotId: Int, mutate: (SlotState) -> SlotState) {
        val lockRaf = RandomAccessFile(lockFile(context, slotId), "rw")
        lockRaf.use { raf ->
            var lock: FileLock? = null
            try {
                lock = raf.channel.lock()
                val updated = mutate(readState(context, slotId))
                writeStateAtomic(context, slotId, updated)
            } finally {
                try {
                    lock?.release()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun writeStateAtomic(context: Context, slotId: Int, state: SlotState) {
        val target = stateFile(context, slotId)
        val tmp = File(context.filesDir, "slot_state_$slotId.tmp")
        tmp.writeText(state.toJson().toString(), Charsets.UTF_8)
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            // Sistem berkas tidak mendukung pindah atomik — pakai ganti nama biasa.
            tmp.renameTo(target)
        }
    }

    /** Hapus berkas keadaan slot (dipakai bila slot dihapus; data WebView dihapus terpisah). */
    fun deleteState(context: Context, slotId: Int) {
        try {
            stateFile(context, slotId).delete()
        } catch (_: Exception) {
        }
    }

    private fun appPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE)

    /**
     * Inisialisasi pertama: 2 slot bawaan — 1 "id" (Musaa'id, pink),
     * 2 "mus" (Musaa'id2, cyan). Dipanggil dari MainActivity.onCreate.
     */
    fun ensureDefaults(context: Context) {
        val prefs = appPrefs(context)
        if (prefs.getBoolean(KEY_INITIALIZED, false)) return
        updateState(context, 1) {
            it.copy(name = "Musaa'id", shortName = "id", colorIndex = 0)
        }
        updateState(context, 2) {
            it.copy(name = "Musaa'id2", shortName = "mus", colorIndex = 1)
        }
        prefs.edit()
            .putString(KEY_SLOT_IDS, "1,2")
            .putString(KEY_USED_NUMBERS, "1,2")
            .putBoolean(KEY_KEEP_ALIVE, true)
            .putBoolean(KEY_NOTIFICATIONS, true)
            .putBoolean(KEY_INITIALIZED, true)
            .apply()
    }

    fun getSlotIds(context: Context): List<Int> {
        val raw = appPrefs(context).getString(KEY_SLOT_IDS, "1,2") ?: "1,2"
        return raw.split(",").mapNotNull { it.trim().toIntOrNull() }.sorted()
    }

    fun setSlotIds(context: Context, ids: List<Int>) {
        appPrefs(context).edit()
            .putString(KEY_SLOT_IDS, ids.sorted().joinToString(","))
            .apply()
    }

    /** Nomor slot bebas terendah (1..10), atau null bila sudah 10 slot. */
    fun nextFreeSlotNumber(context: Context): Int? {
        val used = getSlotIds(context).toSet()
        for (n in 1..MAX_SLOTS) if (n !in used) return n
        return null
    }

    /** Benar bila nomor ini pernah dipakai slot sebelumnya (datanya mungkin masih ada). */
    fun wasSlotNumberUsedBefore(context: Context, number: Int): Boolean {
        val raw = appPrefs(context).getString(KEY_USED_NUMBERS, "") ?: ""
        return raw.split(",").mapNotNull { it.trim().toIntOrNull() }.contains(number)
    }

    fun markSlotNumberUsed(context: Context, number: Int) {
        val prefs = appPrefs(context)
        val raw = prefs.getString(KEY_USED_NUMBERS, "") ?: ""
        val set = raw.split(",").mapNotNull { it.trim().toIntOrNull() }.toMutableSet()
        if (set.add(number)) {
            prefs.edit().putString(KEY_USED_NUMBERS, set.sorted().joinToString(",")).apply()
        }
    }

    fun isKeepAliveEnabled(context: Context): Boolean =
        appPrefs(context).getBoolean(KEY_KEEP_ALIVE, true)

    fun setKeepAliveEnabled(context: Context, enabled: Boolean) {
        appPrefs(context).edit().putBoolean(KEY_KEEP_ALIVE, enabled).apply()
    }

    fun isNotificationsEnabled(context: Context): Boolean =
        appPrefs(context).getBoolean(KEY_NOTIFICATIONS, true)

    fun setNotificationsEnabled(context: Context, enabled: Boolean) {
        appPrefs(context).edit().putBoolean(KEY_NOTIFICATIONS, enabled).apply()
    }
}
