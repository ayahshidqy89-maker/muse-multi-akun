package id.arrumy.musemulti

import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tampilan indikator token (layar Akun, di bawah tiap kartu slot) + dialog
 * entri manual. Tulisan SAMA seperti halaman Pemakaian Muse (§3.9).
 *
 * Aturan tampil:
 *  - Bila pengguna memilih entri manual (manualUse) dan angka manual ada →
 *    tampilkan angka manual, berlabel jelas "Entri manual".
 *  - Bila tidak, tampilkan hasil baca otomatis terakhir (bila ada), berlabel
 *    "Diperbarui otomatis • terakhir HH:MM".
 *  - Bila tidak ada keduanya → "Belum ada angka token — ketuk untuk isi manual".
 * Bar menunjukkan % yang SUDAH DIPAKAI; hijau bila < 90%, merah bila >= 90%.
 */
object TokenUi {

    sealed class Display {
        data class Auto(val data: TokenData) : Display()
        data class Manual(val data: TokenData) : Display()
        object None : Display()
    }

    fun resolveDisplay(state: SlotState): Display {
        if (state.manualUse && state.manualFreePercent in 0..100) {
            return Display.Manual(
                TokenData(
                    freePercent = state.manualFreePercent,
                    freeResetText = state.manualFreeReset,
                    extraPercent = state.manualExtraPercent,
                    extraRemainingText = state.manualExtraRemaining,
                    fetchedAtMillis = state.manualUpdatedAt,
                    source = TokenSource.MANUAL
                )
            )
        }
        if (state.autoFreePercent in 0..100) {
            return Display.Auto(
                TokenData(
                    freePercent = state.autoFreePercent,
                    freeResetText = state.autoFreeReset,
                    extraPercent = state.autoExtraPercent,
                    extraRemainingText = state.autoExtraRemaining,
                    fetchedAtMillis = state.autoFetchedAt,
                    source = TokenSource.AUTO
                )
            )
        }
        return Display.None
    }

    /** Isi blok token (layout token_block.xml) dari keadaan slot. */
    fun bindTokenBlock(root: View, state: SlotState, onTap: () -> Unit) {
        root.setOnClickListener { onTap() }
        val content = root.findViewById<LinearLayout>(R.id.token_content)
        val empty = root.findViewById<TextView>(R.id.token_empty)
        when (val display = resolveDisplay(state)) {
            is Display.None -> {
                content.visibility = View.GONE
                empty.visibility = View.VISIBLE
            }
            is Display.Auto, is Display.Manual -> {
                content.visibility = View.VISIBLE
                empty.visibility = View.GONE
                val data = when (display) {
                    is Display.Auto -> display.data
                    is Display.Manual -> display.data
                    else -> return
                }
                val isManual = display is Display.Manual
                root.findViewById<TextView>(R.id.token_source_label).text =
                    if (isManual) "ENTRI MANUAL" else "TOKEN"
                root.findViewById<TextView>(R.id.token_free_percent).text =
                    "${data.freePercent}% digunakan"
                root.findViewById<TextView>(R.id.token_free_reset).text =
                    if (data.freeResetText.isNotBlank()) {
                        "Batas mingguan diatur ulang pada ${data.freeResetText}"
                    } else {
                        "Batas mingguan diatur ulang — tanggal tidak diketahui"
                    }
                setBar(
                    root.findViewById(R.id.token_free_fill),
                    root.findViewById(R.id.token_free_spacer),
                    data.freePercent
                )
                if (data.extraPercent in 0..100) {
                    root.findViewById<TextView>(R.id.token_extra_percent).text =
                        if (data.extraRemainingText.isNotBlank()) {
                            "${data.extraPercent}% digunakan (sisa ${data.extraRemainingText} token)"
                        } else {
                            "${data.extraPercent}% digunakan"
                        }
                    setBar(
                        root.findViewById(R.id.token_extra_fill),
                        root.findViewById(R.id.token_extra_spacer),
                        data.extraPercent
                    )
                    root.findViewById<View>(R.id.token_extra_row).visibility = View.VISIBLE
                    root.findViewById<View>(R.id.token_extra_bar).visibility = View.VISIBLE
                } else {
                    root.findViewById<TextView>(R.id.token_extra_percent).text = "—"
                    root.findViewById<View>(R.id.token_extra_row).visibility = View.GONE
                    root.findViewById<View>(R.id.token_extra_bar).visibility = View.GONE
                }
                root.findViewById<TextView>(R.id.token_footer).text =
                    if (isManual) {
                        "Entri manual • diubah ${formatDateTime(data.fetchedAtMillis)}"
                    } else {
                        "Diperbarui otomatis • terakhir ${formatTime(data.fetchedAtMillis)}"
                    }
            }
        }
    }

    private fun setBar(fill: View, spacer: View, percent: Int) {
        val p = percent.coerceIn(0, 100)
        val fillParams = fill.layoutParams as LinearLayout.LayoutParams
        fillParams.weight = p.toFloat()
        fill.layoutParams = fillParams
        val spacerParams = spacer.layoutParams as LinearLayout.LayoutParams
        spacerParams.weight = (100 - p).toFloat()
        spacer.layoutParams = spacerParams
        // Hijau bila pemakaian rendah, merah bila >= 90% dipakai (hampir habis).
        fill.setBackgroundColor(if (p >= 90) 0xFFFF5252.toInt() else 0xFF00E676.toInt())
    }

    fun formatTime(millis: Long): String {
        if (millis <= 0L) return "--:--"
        return SimpleDateFormat("HH:mm", Locale("id", "ID")).format(Date(millis))
    }

    fun formatDateTime(millis: Long): String {
        if (millis <= 0L) return "belum pernah"
        return SimpleDateFormat("HH:mm, d MMM yyyy", Locale("id", "ID")).format(Date(millis))
    }

    /**
     * Dialog entri manual: pengguna mengetik sendiri angka yang ia baca dari
     * halaman Pemakaian di dalam slot. Dipakai bila baca otomatis tidak
     * menemukan angka (mis. halaman dirender JS) — dan kapan pun pengguna mau.
     * Angka manual yang disimpan SELALU ditampilkan dengan label "Entri manual"
     * sampai pengguna menghapusnya ("Kembali ke otomatis").
     */
    fun showManualTokenDialog(
        activity: AppCompatActivity,
        state: SlotState,
        onSaved: () -> Unit
    ) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_manual_token, null)
        val freePercentInput = view.findViewById<EditText>(R.id.input_free_percent)
        val freeResetInput = view.findViewById<EditText>(R.id.input_free_reset)
        val extraPercentInput = view.findViewById<EditText>(R.id.input_extra_percent)
        val extraRemainingInput = view.findViewById<EditText>(R.id.input_extra_remaining)
        if (state.manualFreePercent in 0..100) {
            freePercentInput.setText(state.manualFreePercent.toString())
        }
        freeResetInput.setText(state.manualFreeReset)
        if (state.manualExtraPercent in 0..100) {
            extraPercentInput.setText(state.manualExtraPercent.toString())
        }
        extraRemainingInput.setText(state.manualExtraRemaining)
        // Bila belum ada entri manual, isi awal dari angka otomatis terakhir
        // (bila ada) supaya pengguna tinggal mengoreksi, bukan mengetik dari nol.
        if (!state.manualUse && state.manualFreePercent !in 0..100) {
            if (state.autoFreePercent in 0..100) {
                freePercentInput.setText(state.autoFreePercent.toString())
            }
            if (state.autoFreeReset.isNotBlank()) freeResetInput.setText(state.autoFreeReset)
            if (state.autoExtraPercent in 0..100) {
                extraPercentInput.setText(state.autoExtraPercent.toString())
            }
            if (state.autoExtraRemaining.isNotBlank()) {
                extraRemainingInput.setText(state.autoExtraRemaining)
            }
        }
        // Tombol "Simpan" dipasang tanpa listener dulu, supaya dialog TIDAK
        // tertutup sendiri bila validasi gagal — listener dipasang di onShow.
        val dialog = AlertDialog.Builder(activity)
            .setTitle("Token ${state.name} — isi manual")
            .setView(view)
            .setPositiveButton("Simpan", null)
            .setNeutralButton("Kembali ke otomatis") { _, _ ->
                SlotStore.updateState(activity, state.id) {
                    it.copy(manualUse = false)
                }
                onSaved()
            }
            .setNegativeButton("Batal", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val free = freePercentInput.text.toString().trim().toIntOrNull()
                val extra = extraPercentInput.text.toString().trim().toIntOrNull()
                if ((free != null && free !in 0..100) || (extra != null && extra !in 0..100)) {
                    Toast.makeText(activity, "Persen harus 0–100.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (free == null && extra == null) {
                    Toast.makeText(activity, "Isi minimal satu persen.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                SlotStore.updateState(activity, state.id) {
                    it.copy(
                        manualUse = true,
                        manualFreePercent = free ?: -1,
                        manualFreeReset = freeResetInput.text.toString().trim(),
                        manualExtraPercent = extra ?: -1,
                        manualExtraRemaining = extraRemainingInput.text.toString().trim(),
                        manualUpdatedAt = System.currentTimeMillis()
                    )
                }
                dialog.dismiss()
                onSaved()
            }
        }
        dialog.show()
    }
}
