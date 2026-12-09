package id.arrumy.musemulti

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/**
 * Layar Akun (layar utama): daftar slot + monitor status + indikator token.
 *
 * Status tiap slot dibaca dari berkas keadaan slot (ditulis proses slot saat
 * halaman selesai dimuat — URL + judul saja). Angka token dibaca dari berkas
 * yang sama (hasil fetch otomatis proses slot, atau entri manual).
 * Layar ini TIDAK PERNAH membuka WebView dan TIDAK PERNAH menyentuh isi chat.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var slotListContainer: LinearLayout

    private val tokenUpdatedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            // Fetch token selesai di proses slot — tampilkan angka terbaru.
            rebindSlots()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SlotStore.ensureDefaults(this)
        setContentView(R.layout.activity_main)
        slotListContainer = findViewById(R.id.slot_list)

        findViewById<Button>(R.id.btn_add_slot).setOnClickListener { onAddSlot() }
        findViewById<Button>(R.id.btn_settings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        // Keep-alive jalan lagi setiap aplikasi dibuka (bila dihidupkan).
        if (SlotStore.isKeepAliveEnabled(this) && SlotStore.isNotificationsEnabled(this)) {
            KeepAliveService.start(this)
        }
    }

    override fun onResume() {
        super.onResume()
        ContextCompat.registerReceiver(
            this,
            tokenUpdatedReceiver,
            IntentFilter(TokenFetcher.ACTION_TOKEN_UPDATED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        rebindSlots()
        // Baca token otomatis: saat layar Akun dibuka (+ aplikasi kembali dibuka),
        // paling sering 1 menit sekali per slot, hanya untuk slot yang MASUK.
        for (slotId in SlotStore.getSlotIds(this)) {
            val state = SlotStore.readState(this, slotId)
            if (state.status == SlotStatus.MASUK) {
                TokenFetcher.fetchIfDueAsync(this, slotId)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        try {
            unregisterReceiver(tokenUpdatedReceiver)
        } catch (_: IllegalArgumentException) {
        }
    }

    private fun rebindSlots() {
        slotListContainer.removeAllViews()
        val inflater = LayoutInflater.from(this)
        val slotIds = SlotStore.getSlotIds(this)
        if (slotIds.isEmpty()) {
            val empty = inflater.inflate(R.layout.item_empty_slots, slotListContainer, false)
            slotListContainer.addView(empty)
        }
        for (slotId in slotIds) {
            val state = SlotStore.readState(this, slotId)
            val card = inflater.inflate(R.layout.item_slot, slotListContainer, false)
            bindSlotCard(card, state)
            slotListContainer.addView(card)
        }
    }

    private fun bindSlotCard(card: View, state: SlotState) {
        val avatar = card.findViewById<TextView>(R.id.slot_avatar)
        avatar.text = state.shortName
        // Warna dihitung DULU di luar apply (Drawable.state menutupi `state`).
        val avatarColor = SlotColors.colorFor(state.colorIndex)
        avatar.background = GradientDrawable().apply {
            setColor(avatarColor)
            setStroke(3, 0xFF000000.toInt())
        }
        card.findViewById<TextView>(R.id.slot_name).text = state.name

        val dot = card.findViewById<View>(R.id.slot_status_dot)
        val statusText = card.findViewById<TextView>(R.id.slot_status)
        when (state.status) {
            SlotStatus.MASUK -> {
                dot.setBackgroundColor(0xFF00E676.toInt())
                statusText.text = "Masuk"
            }
            SlotStatus.BELUM_LOGIN -> {
                dot.setBackgroundColor(0xFFFF5252.toInt())
                statusText.text = "Belum login"
            }
            SlotStatus.TIDAK_AKTIF -> {
                dot.setBackgroundColor(0xFFCFCFCF.toInt())
                statusText.text = "Tidak aktif"
            }
        }
        // Proyek aktif (bila ada tab yang dipilih selain Utama).
        val projectView = card.findViewById<TextView>(R.id.slot_active_project)
        if (state.activeTabIndex > 0 && state.activeTabIndex <= state.tabs.size) {
            projectView.text = state.tabs[state.activeTabIndex - 1].name
            projectView.visibility = View.VISIBLE
        } else {
            projectView.visibility = View.GONE
        }

        // Indikator token di bawah kartu slot (otomatis / manual / belum ada).
        val tokenBlock = card.findViewById<View>(R.id.token_block)
        TokenUi.bindTokenBlock(tokenBlock, state) {
            TokenUi.showManualTokenDialog(this, SlotStore.readState(this, state.id)) {
                rebindSlots()
            }
        }

        val open = { openSlot(state.id) }
        card.findViewById<Button>(R.id.btn_open_slot).setOnClickListener { open() }
        card.setOnClickListener { open() }
    }

    /** Buka slot lewat activity-alias-nya, supaya berjalan di proses :slotN. */
    private fun openSlot(slotId: Int) {
        val intent = Intent().apply {
            component = ComponentName(
                packageName,
                "$packageName.Slot$slotId"
            )
            putExtra(SlotActivity.EXTRA_SLOT_ID, slotId)
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Tidak bisa membuka slot $slotId.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun onAddSlot() {
        val number = SlotStore.nextFreeSlotNumber(this)
        if (number == null) {
            Toast.makeText(this, "Maksimal ${SlotStore.MAX_SLOTS} slot.", Toast.LENGTH_SHORT).show()
            return
        }
        SlotEditDialog.showAddSlotDialog(this, number) { name, colorIndex ->
            // Bila nomor ini pernah dipakai slot lama, bersihkan dulu data WebView
            // peninggalannya di proses slot itu — supaya slot baru mulai bersih.
            val needsWipe = SlotStore.wasSlotNumberUsedBefore(this, number)
            SlotStore.setSlotIds(this, SlotStore.getSlotIds(this) + number)
            SlotStore.markSlotNumberUsed(this, number)
            SlotStore.updateState(this, number) {
                val base = SlotState.default(number)
                base.copy(
                    name = name,
                    shortName = name.take(2).lowercase().ifBlank { number.toString() },
                    colorIndex = colorIndex
                )
            }
            if (needsWipe) {
                SlotActivity.startWipe(this, number)
            }
            rebindSlots()
        }
    }
}
