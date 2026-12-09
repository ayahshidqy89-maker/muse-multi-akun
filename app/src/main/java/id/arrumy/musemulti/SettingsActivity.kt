package id.arrumy.musemulti

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/**
 * Layar Pengaturan (§3.5 butir 3): keep-alive, notifikasi, avatar + nama tiap
 * slot, hapus data per slot, pengecualian optimasi baterai, entri token manual,
 * dan Tentang.
 *
 * Pengecualian baterai dibuka lewat halaman pengaturan sistem
 * (ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) — TANPA izin tambahan, sesuai
 * §5.1 (tidak ada REQUEST_IGNORE_BATTERY_OPTIMIZATIONS di manifest).
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var keepAliveSwitch: SwitchCompat
    private lateinit var notificationsSwitch: SwitchCompat
    private lateinit var slotRowsContainer: LinearLayout
    private lateinit var tokenRowsContainer: LinearLayout

    private val requestNotificationsPermission = 2001

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        findViewById<Button>(R.id.btn_back_settings).setOnClickListener { finish() }

        keepAliveSwitch = findViewById(R.id.switch_keep_alive)
        notificationsSwitch = findViewById(R.id.switch_notifications)

        keepAliveSwitch.isChecked = SlotStore.isKeepAliveEnabled(this)
        notificationsSwitch.isChecked = SlotStore.isNotificationsEnabled(this)

        keepAliveSwitch.setOnCheckedChangeListener { _, checked ->
            SlotStore.setKeepAliveEnabled(this, checked)
            if (checked) {
                // Notifikasi tetap WAJIB ada untuk foreground service — bila
                // notifikasi dimatikan, hidupkan lagi dan beri tahu alasannya.
                if (!SlotStore.isNotificationsEnabled(this)) {
                    SlotStore.setNotificationsEnabled(this, true)
                    notificationsSwitch.isChecked = true
                    Toast.makeText(
                        this,
                        "Notifikasi dihidupkan lagi — keep-alive wajib menampilkan notifikasi tetap.",
                        Toast.LENGTH_LONG
                    ).show()
                }
                requestNotificationPermissionIfNeeded()
                KeepAliveService.start(this)
            } else {
                KeepAliveService.stop(this)
            }
        }
        notificationsSwitch.setOnCheckedChangeListener { _, checked ->
            SlotStore.setNotificationsEnabled(this, checked)
            if (!checked) {
                // Tanpa notifikasi, foreground service tidak bisa jalan.
                if (SlotStore.isKeepAliveEnabled(this)) {
                    SlotStore.setKeepAliveEnabled(this, false)
                    keepAliveSwitch.isChecked = false
                    KeepAliveService.stop(this)
                    Toast.makeText(
                        this,
                        "Notifikasi dimatikan — keep-alive ikut mati karena notifikasi tetap wajib ada.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } else if (SlotStore.isKeepAliveEnabled(this)) {
                requestNotificationPermissionIfNeeded()
                KeepAliveService.start(this)
            }
        }

        findViewById<Button>(R.id.btn_battery).setOnClickListener {
            // Halaman sistem — pengguna yang memilih aplikasi ini sendiri.
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
                Toast.makeText(
                    this,
                    "Halaman pengaturan baterai tidak bisa dibuka di HP ini.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        slotRowsContainer = findViewById(R.id.slot_rows)
        tokenRowsContainer = findViewById(R.id.token_rows)

        findViewById<TextView>(R.id.about_text).text =
            "Muse Multi Akun (Arrumy) — versi ${BuildConfig.VERSION_NAME} " +
                "(${BuildConfig.VERSION_CODE})\n" +
                "Paket: ${BuildConfig.APPLICATION_ID}\n\n" +
                "Dibuat untuk Imron — kode milik kita, bisa diaudit.\n\n" +
                "Tanpa injeksi JavaScript, tanpa otomatisasi, tanpa pelacak. " +
                "Hanya muse.ai yang dihubungi; tidak ada server kita sendiri; " +
                "tidak ada data siswa di mana pun.\n\n" +
                "Font: Staatliches + Baloo 2 (lisensi OFL, dibundel di aplikasi)."
    }

    override fun onResume() {
        super.onResume()
        rebindSlotRows()
        rebindTokenRows()
    }

    private fun rebindSlotRows() {
        slotRowsContainer.removeAllViews()
        val inflater = LayoutInflater.from(this)
        for (slotId in SlotStore.getSlotIds(this)) {
            val state = SlotStore.readState(this, slotId)
            val row = inflater.inflate(R.layout.item_slot_setting, slotRowsContainer, false)
            val avatar = row.findViewById<TextView>(R.id.setting_slot_avatar)
            avatar.text = state.shortName
            // Warna dihitung DULU di luar apply (Drawable.state menutupi `state`).
            val avatarColor = SlotColors.colorFor(state.colorIndex)
            avatar.background = GradientDrawable().apply {
                setColor(avatarColor)
                setStroke(3, 0xFF000000.toInt())
            }
            row.findViewById<TextView>(R.id.setting_slot_name).text = state.name
            row.findViewById<Button>(R.id.btn_edit_slot).setOnClickListener {
                SlotEditDialog.showEditSlotDialog(this, state) { name, colorIndex ->
                    SlotStore.updateState(this, slotId) {
                        it.copy(
                            name = name,
                            shortName = name.take(2).lowercase().ifBlank { slotId.toString() },
                            colorIndex = colorIndex
                        )
                    }
                    rebindSlotRows()
                    rebindTokenRows()
                }
            }
            row.findViewById<Button>(R.id.btn_wipe_slot).setOnClickListener {
                AlertDialog.Builder(this)
                    .setTitle("Hapus data slot ${state.name}?")
                    .setMessage(
                        "Cookie, cache, dan penyimpanan slot ini saja yang dihapus — " +
                            "slot lain tidak terganggu. Sesudah ini slot harus login lagi. " +
                            "Tab dan nama slot tetap."
                    )
                    .setPositiveButton("Hapus") { _, _ ->
                        SlotActivity.startWipe(this, slotId)
                        Toast.makeText(this, "Menghapus data slot ${state.name}…", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Batal", null)
                    .show()
            }
            row.findViewById<Button>(R.id.btn_delete_slot).setOnClickListener {
                AlertDialog.Builder(this)
                    .setTitle("Hapus slot ${state.name}?")
                    .setMessage(
                        "Slot dihapus dari daftar dan datanya (termasuk sesi login) " +
                            "dibersihkan. Tindakan ini tidak bisa dibatalkan."
                    )
                    .setPositiveButton("Hapus slot") { _, _ ->
                        deleteSlot(slotId)
                    }
                    .setNegativeButton("Batal", null)
                    .show()
            }
            slotRowsContainer.addView(row)
        }
    }

    private fun deleteSlot(slotId: Int) {
        // 1) Keluarkan dari daftar + hapus berkas keadaannya.
        SlotStore.setSlotIds(this, SlotStore.getSlotIds(this) - slotId)
        SlotStore.deleteState(this, slotId)
        // 2) Bersihkan data WebView peninggalannya di proses slot itu.
        //    EXTRA_DELETE_SLOT: mode wipe TIDAK menulis ulang berkas keadaan.
        val intent = Intent().apply {
            component = ComponentName(
                packageName,
                "$packageName.Slot$slotId"
            )
            putExtra(SlotActivity.EXTRA_SLOT_ID, slotId)
            putExtra(SlotActivity.EXTRA_WIPE, true)
            putExtra(SlotActivity.EXTRA_DELETE_SLOT, true)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
        }
        rebindSlotRows()
        rebindTokenRows()
        Toast.makeText(this, "Slot dihapus.", Toast.LENGTH_SHORT).show()
    }

    private fun rebindTokenRows() {
        tokenRowsContainer.removeAllViews()
        val inflater = LayoutInflater.from(this)
        for (slotId in SlotStore.getSlotIds(this)) {
            val state = SlotStore.readState(this, slotId)
            val row = inflater.inflate(R.layout.item_token_setting, tokenRowsContainer, false)
            row.findViewById<TextView>(R.id.token_setting_name).text = state.name
            val source = when (val display = TokenUi.resolveDisplay(state)) {
                is TokenUi.Display.Auto ->
                    "Otomatis • terakhir ${TokenUi.formatTime(display.data.fetchedAtMillis)}"
                is TokenUi.Display.Manual ->
                    "Entri manual • diubah ${TokenUi.formatDateTime(display.data.fetchedAtMillis)}"
                is TokenUi.Display.None -> "Belum ada data"
            }
            row.findViewById<TextView>(R.id.token_setting_source).text = source
            row.findViewById<Button>(R.id.btn_edit_token).setOnClickListener {
                TokenUi.showManualTokenDialog(this, state) { rebindTokenRows() }
            }
            tokenRowsContainer.addView(row)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        ) return
        ActivityCompat.requestPermissions(
            this,
            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
            requestNotificationsPermission
        )
    }
}
