package id.arrumy.musemulti

import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/**
 * Dialog nama + warna slot. Dipakai saat tambah slot (MainActivity) dan saat
 * ubah slot (SettingsActivity). Warna dipilih dari palet Neo-Brutalism.
 */
object SlotEditDialog {

    fun showAddSlotDialog(
        activity: AppCompatActivity,
        slotNumber: Int,
        onSave: (name: String, colorIndex: Int) -> Unit
    ) {
        showDialog(activity, "Tambah slot $slotNumber", "Slot $slotNumber", slotNumber - 1, onSave)
    }

    fun showEditSlotDialog(
        activity: AppCompatActivity,
        state: SlotState,
        onSave: (name: String, colorIndex: Int) -> Unit
    ) {
        showDialog(activity, "Ubah slot ${state.name}", state.name, state.colorIndex, onSave)
    }

    private fun showDialog(
        activity: AppCompatActivity,
        title: String,
        initialName: String,
        initialColor: Int,
        onSave: (name: String, colorIndex: Int) -> Unit
    ) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_edit_slot, null)
        val nameInput = view.findViewById<EditText>(R.id.edit_slot_name)
        nameInput.setText(initialName)
        val colorRow = view.findViewById<LinearLayout>(R.id.color_row)
        var selected = initialColor % SlotColors.PALETTE.size
        val buttons = mutableListOf<Button>()
        val density = activity.resources.displayMetrics.density
        val buttonSize = (48 * density).toInt()
        val buttonMargin = (8 * density).toInt()
        for ((index, color) in SlotColors.PALETTE.withIndex()) {
            val button = Button(activity).apply {
                text = if (index == selected) "✓" else ""
                textSize = 18f
                setTextColor(0xFF000000.toInt())
                layoutParams = LinearLayout.LayoutParams(buttonSize, buttonSize).apply {
                    marginEnd = buttonMargin
                }
            }
            fun paint() {
                button.background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(color)
                    setStroke(if (index == selected) 6 else 3, 0xFF000000.toInt())
                }
                button.text = if (index == selected) "✓" else ""
            }
            paint()
            button.setOnClickListener {
                selected = index
                for (b in buttons) {
                    // Gambar ulang semua tombol supaya hanya yang dipilih bercincin tebal.
                    val i = buttons.indexOf(b)
                    b.background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(SlotColors.PALETTE[i])
                        setStroke(if (i == selected) 6 else 3, 0xFF000000.toInt())
                    }
                    b.text = if (i == selected) "✓" else ""
                }
            }
            buttons.add(button)
            colorRow.addView(button)
        }
        AlertDialog.Builder(activity)
            .setTitle(title)
            .setView(view)
            .setPositiveButton("Simpan") { _, _ ->
                val name = nameInput.text.toString().trim().ifBlank { initialName }
                onSave(name, selected)
            }
            .setNegativeButton("Batal", null)
            .create()
            .show()
    }

    /** Dialog nama proyek untuk tab baru (diisi awal dari judul halaman). */
    fun showAddTabDialog(
        activity: AppCompatActivity,
        suggestedName: String,
        onSave: (name: String) -> Unit
    ) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_add_tab, null)
        val nameInput = view.findViewById<EditText>(R.id.edit_tab_name)
        nameInput.setText(suggestedName)
        view.findViewById<TextView>(R.id.add_tab_hint).text =
            "Tab menyimpan alamat proyek yang sedang terbuka. Ketuk tab untuk memuat " +
                "alamat itu — tanpa membaca isi."
        AlertDialog.Builder(activity)
            .setTitle("Simpan sebagai tab")
            .setView(view)
            .setPositiveButton("Simpan") { _, _ ->
                val name = nameInput.text.toString().trim().ifBlank { suggestedName }
                onSave(name)
            }
            .setNegativeButton("Batal", null)
            .create()
            .show()
    }
}
