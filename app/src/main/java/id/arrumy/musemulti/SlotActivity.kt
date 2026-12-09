package id.arrumy.musemulti

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File

/**
 * Layar Sesi (satu slot): WebView Muse penuh + appbar + bar tab proyek.
 *
 * Satu proses per slot: activity ini HANYA dibuka lewat activity-alias-nya
 * (Slot1..Slot10, proses :slotN). Di onCreate — sebelum WebView pertama dibuat —
 * WebView.setDataDirectorySuffix("slotN") dipasang, jadi cookie + storage slot
 * ini terpisah dari slot lain (§3.2).
 *
 * TANPA INJEKSI: kode ini tidak pernah menjalankan skrip JavaScript sendiri
 * ke halaman Muse dan tidak memasang jembatan JavaScript ke WebView. Status
 * slot hanya dari URL + judul halaman. Ketuk tab hanya memuat alamat (loadUrl)
 * — tanpa membaca isi halaman.
 */
class SlotActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SLOT_ID = "slot_id"
        const val EXTRA_WIPE = "wipe_slot"
        const val EXTRA_DELETE_SLOT = "delete_slot"
        const val MAX_TABS = 20

        private const val REQUEST_FILE_CHOOSER = 1001
        private const val REQUEST_CAMERA_PERMISSION = 1002
        private const val REQUEST_AUDIO_PERMISSION = 1003

        /** Jalankan mode hapus-data untuk satu slot (berjalan di proses :slotN). */
        fun startWipe(context: Context, slotId: Int) {
            val intent = Intent().apply {
                component = ComponentName(
                    context.packageName,
                    "${context.packageName}.Slot$slotId"
                )
                putExtra(EXTRA_SLOT_ID, slotId)
                putExtra(EXTRA_WIPE, true)
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
            }
        }
    }

    private var slotId: Int = 0
    private var state: SlotState = SlotState.default(0)
    private var isWipeMode: Boolean = false
    private var isDeleteSlot: Boolean = false

    private var webView: WebView? = null
    private lateinit var tabContainer: LinearLayout
    private lateinit var tabScroll: HorizontalScrollView
    private lateinit var progressBar: ProgressBar
    private lateinit var webErrorView: View
    private lateinit var projectNameView: TextView
    private lateinit var statusView: TextView

    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var cameraPhotoUri: Uri? = null
    private var pendingFileChooser: Boolean = false
    private var pendingPermissionRequest: PermissionRequest? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        slotId = intent.getIntExtra(EXTRA_SLOT_ID, 0)
        if (slotId <= 0) {
            // Cadangan: kenali slot dari nama alias yang membukanya (Slot1..Slot10).
            val alias = intent.component?.className ?: ""
            slotId = alias.substringAfterLast("Slot").toIntOrNull() ?: 0
        }
        if (slotId <= 0 || slotId > SlotStore.MAX_SLOTS) {
            Toast.makeText(this, "Slot tidak dikenal.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        // WAJIB sebelum WebView pertama dibuat di proses ini.
        WebViewSetup.ensureDataDirectorySuffix(slotId)
        state = SlotStore.readState(this, slotId)
        isWipeMode = intent.getBooleanExtra(EXTRA_WIPE, false)
        isDeleteSlot = intent.getBooleanExtra(EXTRA_DELETE_SLOT, false)

        if (isWipeMode) {
            setContentView(R.layout.activity_wipe)
            findViewById<TextView>(R.id.wipe_text).text =
                "Menghapus data slot ${state.name}…\nCookie, cache, dan penyimpanan slot ini saja."
            runWipe()
            return
        }

        setContentView(R.layout.activity_slot)
        bindViews()
        buildTabBar()
        createWebView()
        updateAppBar()

        // Tandai slot sedang aktif (untuk hitungan notifikasi keep-alive).
        SlotStore.updateState(this, slotId) {
            it.copy(activeNow = true, lastActiveAt = System.currentTimeMillis())
        }
        KeepAliveService.updateNotification(this)

        onBackPressedDispatcher.addCallback(this) {
            if (webView?.canGoBack() == true) {
                webView?.goBack()
            } else {
                finish()
            }
        }
        loadActiveTab(initial = true)
    }

    // ------------------------------------------------------------------ UI ---

    private fun bindViews() {
        tabContainer = findViewById(R.id.tab_container)
        tabScroll = findViewById(R.id.tab_scroll)
        progressBar = findViewById(R.id.web_progress)
        webErrorView = findViewById(R.id.web_error)
        projectNameView = findViewById(R.id.slot_project_name)
        statusView = findViewById(R.id.slot_status_text)
        findViewById<Button>(R.id.btn_back).setOnClickListener { finish() }
        findViewById<Button>(R.id.btn_add_tab).setOnClickListener { onAddTab() }
        findViewById<Button>(R.id.btn_reload).setOnClickListener {
            webErrorView.visibility = View.GONE
            webView?.reload()
        }
        val avatar = findViewById<TextView>(R.id.slot_avatar)
        avatar.text = state.shortName
        // Warna dihitung DULU di luar apply: di dalam apply, `state` akan
        // tertutup oleh Drawable.state (IntArray) milik GradientDrawable.
        val avatarColor = SlotColors.colorFor(state.colorIndex)
        avatar.background = GradientDrawable().apply {
            setColor(avatarColor)
            setStroke(3, 0xFF000000.toInt())
        }
        findViewById<TextView>(R.id.slot_name).text = state.name
    }

    private fun updateAppBar() {
        state = SlotStore.readState(this, slotId)
        projectNameView.text =
            if (state.activeTabIndex > 0 && state.activeTabIndex <= state.tabs.size) {
                state.tabs[state.activeTabIndex - 1].name
            } else {
                "Utama"
            }
        statusView.text = when (state.status) {
            SlotStatus.MASUK -> "● Masuk"
            SlotStatus.BELUM_LOGIN -> "● Belum login"
            SlotStatus.TIDAK_AKTIF -> "● Tidak aktif"
        }
    }

    // ------------------------------------------------------------------ Tab ---

    /** Bangun ulang baris tab dari keadaan slot (angka saja + "⌂ Utama"). */
    private fun buildTabBar() {
        state = SlotStore.readState(this, slotId)
        tabContainer.removeAllViews()
        addTabChip("⌂ Utama", 0)
        for ((index, tab) in state.tabs.withIndex()) {
            addTabChip((index + 1).toString(), index + 1)
        }
        // Geser baris supaya tab aktif kelihatan.
        tabScroll.post {
            val active = tabContainer.getChildAt(state.activeTabIndex)
            active?.let { tabScroll.smoothScrollTo(it.left - 24, 0) }
        }
        updateAppBar()
    }

    private fun addTabChip(label: String, tabIndex: Int) {
        val chip = TextView(this).apply {
            text = label
            textSize = 15f
            typeface = resources.getFont(R.font.baloo2)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(0xFF000000.toInt())
            gravity = Gravity.CENTER
            setPadding(28, 14, 28, 14)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = 12 }
            background = ContextCompat.getDrawable(
                this@SlotActivity,
                if (tabIndex == state.activeTabIndex) R.drawable.bg_tab_active
                else R.drawable.bg_tab_inactive
            )
            isClickable = true
            isFocusable = true
        }
        chip.setOnClickListener {
            if (tabIndex != state.activeTabIndex) setActiveTab(tabIndex)
        }
        // Tekan-tahan → tooltip nama lengkap proyek (popup overlay di bawah tab).
        chip.setOnLongClickListener {
            showTabTooltip(chip, tabIndex)
            true
        }
        tabContainer.addView(chip)
    }

    private fun showTabTooltip(anchor: View, tabIndex: Int) {
        val view = LayoutInflater.from(this).inflate(R.layout.popup_tab_tooltip, null)
        val popup = PopupWindow(
            view,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
        }
        val nameView = view.findViewById<TextView>(R.id.tooltip_name)
        val deleteButton = view.findViewById<Button>(R.id.btn_delete_tab)
        if (tabIndex == 0) {
            nameView.text = "Utama — layar utama Muse"
            deleteButton.visibility = View.GONE
        } else {
            nameView.text = state.tabs.getOrNull(tabIndex - 1)?.name ?: "Proyek $tabIndex"
            deleteButton.visibility = View.VISIBLE
            deleteButton.setOnClickListener {
                popup.dismiss()
                deleteTab(tabIndex)
            }
        }
        popup.showAsDropDown(anchor, 0, 8)
    }

    private fun setActiveTab(tabIndex: Int) {
        SlotStore.updateState(this, slotId) { it.copy(activeTabIndex = tabIndex) }
        state = SlotStore.readState(this, slotId)
        buildTabBar()
        loadActiveTab(initial = false)
    }

    private fun deleteTab(tabIndex: Int) {
        if (tabIndex <= 0) return
        SlotStore.updateState(this, slotId) { current ->
            val tabs = current.tabs.toMutableList()
            if (tabIndex - 1 >= tabs.size) return@updateState current
            tabs.removeAt(tabIndex - 1)
            var active = current.activeTabIndex
            if (active == tabIndex) active = 0
            if (active > tabIndex) active -= 1
            current.copy(tabs = tabs, activeTabIndex = active)
        }
        state = SlotStore.readState(this, slotId)
        buildTabBar()
        loadActiveTab(initial = false)
        Toast.makeText(this, "Tab dihapus.", Toast.LENGTH_SHORT).show()
    }

    private fun onAddTab() {
        val url = webView?.url
        if (url.isNullOrBlank() || isHomeUrl(url)) {
            Toast.makeText(
                this,
                "Buka dulu proyeknya di dalam slot, baru ketuk + Tambah.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        if (state.tabs.size >= MAX_TABS) {
            Toast.makeText(this, "Maksimal $MAX_TABS tab per slot.", Toast.LENGTH_SHORT).show()
            return
        }
        val suggested = (webView?.title ?: "").trim().ifBlank { "Proyek ${state.tabs.size + 1}" }
        SlotEditDialog.showAddTabDialog(this, suggested) { name ->
            SlotStore.updateState(this, slotId) { current ->
                current.copy(
                    tabs = current.tabs + SlotTab(name, url),
                    activeTabIndex = current.tabs.size + 1
                )
            }
            state = SlotStore.readState(this, slotId)
            buildTabBar()
            Toast.makeText(this, "Tab \"$name\" disimpan.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun isHomeUrl(url: String): Boolean {
        val clean = url.trimEnd('/').lowercase()
        return clean == "https://muse.ai" || clean == "https://www.muse.ai"
    }

    private fun loadActiveTab(initial: Boolean) {
        val url = if (state.activeTabIndex > 0 && state.activeTabIndex <= state.tabs.size) {
            state.tabs[state.activeTabIndex - 1].url
        } else {
            TokenFetcher.MUSE_HOME_URL
        }
        // Hanya memuat alamat — tanpa injeksi, tanpa membaca isi.
        webView?.loadUrl(url)
        if (!initial) updateAppBar()
    }

    // -------------------------------------------------------------- WebView ---

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView() {
        val web = WebView(this)
        val settings = web.settings
        // JavaScript AKTIF karena web Muse membutuhkannya untuk berjalan —
        // itu bukan injeksi: aplikasi tidak pernah menjalankan skripnya sendiri.
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = true
        settings.setSupportZoom(true)
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.safeBrowsingEnabled = true
        settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                val uri = request.url
                val host = uri.host ?: return true
                // Hanya muse.ai yang dimuat di WebView. Tautan keluar dibuka di
                // peramban sistem — aplikasi sendiri tidak menghubungi host lain.
                if (host == "muse.ai" || host.endsWith(".muse.ai")) return false
                openExternal(uri.toString())
                return true
            }

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                progressBar.visibility = View.VISIBLE
                webErrorView.visibility = View.GONE
            }

            override fun onPageFinished(view: WebView, url: String) {
                savePageState(url, view.title ?: "")
                progressBar.visibility = View.GONE
                if (SlotStore.readState(this@SlotActivity, slotId).status == SlotStatus.MASUK) {
                    // Baca token otomatis (di proses slot ini), paling sering 1 menit sekali.
                    TokenFetcher.fetchIfDueInSlotProcessAsync(this@SlotActivity, slotId)
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (request.isForMainFrame) {
                    progressBar.visibility = View.GONE
                    webErrorView.visibility = View.VISIBLE
                }
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: android.webkit.WebResourceResponse
            ) {
                if (request.isForMainFrame && errorResponse.statusCode >= 400) {
                    progressBar.visibility = View.GONE
                    webErrorView.visibility = View.VISIBLE
                }
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(view: WebView, title: String) {
                savePageState(view.url ?: "", title)
            }

            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progressBar.progress = newProgress
                progressBar.visibility = if (newProgress >= 100) View.GONE else View.VISIBLE
            }

            override fun onShowFileChooser(
                view: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                // Pilih berkas → kamera → foto → kembali ke WebView.
                // Izin kamera hanya diminta saat pengguna menekan tombol lampiran/
                // kamera di web Muse (saat itulah chooser ini dipanggil).
                fileChooserCallback?.onReceiveValue(null)
                fileChooserCallback = filePathCallback
                if (ContextCompat.checkSelfPermission(
                        this@SlotActivity,
                        Manifest.permission.CAMERA
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    pendingFileChooser = true
                    ActivityCompat.requestPermissions(
                        this@SlotActivity,
                        arrayOf(Manifest.permission.CAMERA),
                        REQUEST_CAMERA_PERMISSION
                    )
                    return true
                }
                launchFileChooser()
                return true
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                // Mikrofon web Muse: hanya AUDIO_CAPTURE, hanya host muse.ai,
                // dan hanya sesudah izin RECORD_AUDIO diberikan pengguna.
                // Cek HOST (bukan substring) — "muse.ai.evil.com" tidak lolos.
                // (Perbaikan pemeriksa 10 Des 04:54.)
                val originHost = request.origin?.host.orEmpty()
                val isMuse = originHost == "muse.ai" || originHost.endsWith(".muse.ai")
                val wantsAudio = request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                if (!isMuse || !wantsAudio) {
                    request.deny()
                    return
                }
                if (ContextCompat.checkSelfPermission(
                        this@SlotActivity,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    request.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
                } else {
                    pendingPermissionRequest = request
                    ActivityCompat.requestPermissions(
                        this@SlotActivity,
                        arrayOf(Manifest.permission.RECORD_AUDIO),
                        REQUEST_AUDIO_PERMISSION
                    )
                }
            }
        }

        findViewById<FrameLayout>(R.id.web_container).addView(
            web,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        webView = web
    }

    private fun savePageState(url: String, title: String) {
        if (url.isBlank()) return
        SlotStore.updateState(this, slotId) {
            it.copy(
                lastUrl = url,
                lastTitle = title,
                status = SlotState.deriveStatus(url, title)
            )
        }
        updateAppBar()
    }

    private fun openExternal(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "Tidak ada aplikasi untuk membuka tautan itu.", Toast.LENGTH_SHORT).show()
        }
    }

    // ------------------------------------------------- File chooser + kamera ---

    @Suppress("DEPRECATION")
    private fun launchFileChooser() {
        val callback = fileChooserCallback ?: return
        try {
            val photoFile = File(
                File(cacheDir, "camera").apply { mkdirs() },
                "IMG_${System.currentTimeMillis()}.jpg"
            )
            cameraPhotoUri = FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                photoFile
            )
            val captureIntent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(MediaStore.EXTRA_OUTPUT, cameraPhotoUri)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            val pickIntent = Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "*/*"
                addCategory(Intent.CATEGORY_OPENABLE)
            }
            val chooser = Intent.createChooser(pickIntent, "Pilih berkas atau foto").apply {
                putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(captureIntent))
            }
            startActivityForResult(chooser, REQUEST_FILE_CHOOSER)
        } catch (_: Exception) {
            cameraPhotoUri = null
            callback.onReceiveValue(null)
            fileChooserCallback = null
            Toast.makeText(this, "Tidak bisa membuka pemilih berkas.", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Dipakai untuk hasil file chooser standar WebView.")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_FILE_CHOOSER) return
        val callback = fileChooserCallback
        fileChooserCallback = null
        if (callback == null) return
        if (resultCode != Activity.RESULT_OK) {
            callback.onReceiveValue(null)
            cameraPhotoUri = null
            return
        }
        val uris = mutableListOf<Uri>()
        val clip = data?.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i).uri?.let { uris.add(it) }
            }
        } else {
            data?.data?.let { uris.add(it) }
        }
        if (uris.isEmpty()) {
            // Tidak ada berkas dipilih di dialog — berarti foto dari kamera.
            cameraPhotoUri?.let { uris.add(it) }
        }
        cameraPhotoUri = null
        callback.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            REQUEST_CAMERA_PERMISSION -> {
                val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
                if (granted && pendingFileChooser) {
                    launchFileChooser()
                } else if (!granted) {
                    fileChooserCallback?.onReceiveValue(null)
                    fileChooserCallback = null
                    Toast.makeText(
                        this,
                        "Izin kamera ditolak — foto dari kamera tidak bisa dipakai.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                pendingFileChooser = false
            }
            REQUEST_AUDIO_PERMISSION -> {
                val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
                val request = pendingPermissionRequest
                pendingPermissionRequest = null
                if (request == null) return
                if (granted) {
                    request.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
                } else {
                    request.deny()
                    Toast.makeText(
                        this,
                        "Izin mikrofon ditolak — tombol mikrofon web tidak bisa dipakai.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    // --------------------------------------------------------- Hapus data ---

    /**
     * Hapus data slot ini — cookie + cache + storage slot ini saja.
     *
     * Cara yang benar (mengingat tiap slot punya direktori data WebView sendiri):
     * penghapusan dijalankan DI DALAM proses slot ini (:slotN), sesudah
     * setDataDirectorySuffix("slotN") — jadi CookieManager / WebStorage /
     * WebView yang dipanggil di sini menyentuh direktori slot ini, bukan slot
     * lain dan bukan proses utama. Yang dibersihkan: semua cookie, semua
     * WebStorage (localStorage/sessionStorage/IndexedDB), cache disk, data
     * formulir, riwayat, dan HTTP auth. Tab + nama slot + entri token manual
     * TIDAK dihapus (itu data aplikasi, bukan sesi). Setelah penghapusan,
     * status slot kembali "Tidak aktif" dan angka token otomatis dibuang
     * (sudah basi tanpa sesi); angka manual tetap.
     */
    private fun runWipe() {
        try {
            WebStorage.getInstance().deleteAllData()
        } catch (_: Exception) {
        }
        val tempWebView: WebView? = try {
            WebView(this).apply {
                clearCache(true)
                clearFormData()
                clearHistory()
            }
        } catch (_: Exception) {
            null
        }
        try {
            android.webkit.WebViewDatabase.getInstance(this).clearHttpAuthUsernamePassword()
        } catch (_: Exception) {
        }
        try {
            CookieManager.getInstance().removeAllCookies {
                finishWipe(tempWebView)
            }
        } catch (_: Exception) {
            finishWipe(tempWebView)
        }
    }

    private fun finishWipe(tempWebView: WebView?) {
        try {
            tempWebView?.destroy()
        } catch (_: Exception) {
        }
        if (!isDeleteSlot) {
            // Slot tetap ada — hanya sesinya yang dibersihkan.
            SlotStore.updateState(this, slotId) {
                it.copy(
                    lastUrl = "",
                    lastTitle = "",
                    status = SlotStatus.TIDAK_AKTIF,
                    activeTabIndex = 0,
                    activeNow = false,
                    lastActiveAt = 0L,
                    autoFreePercent = -1,
                    autoFreeReset = "",
                    autoExtraPercent = -1,
                    autoExtraRemaining = "",
                    autoFetchedAt = 0L,
                    lastFetchAttemptAt = 0L
                )
            }
            Toast.makeText(this, "Data slot ${state.name} dihapus.", Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    override fun onResume() {
        super.onResume()
        if (!isWipeMode) {
            state = SlotStore.readState(this, slotId)
            updateAppBar()
        }
    }

    override fun onDestroy() {
        if (!isWipeMode) {
            SlotStore.updateState(this, slotId) {
                it.copy(activeNow = false)
            }
            KeepAliveService.updateNotification(this)
        }
        webView?.let { web ->
            (web.parent as? ViewGroup)?.removeView(web)
            web.removeAllViews()
            web.destroy()
        }
        webView = null
        super.onDestroy()
    }
}
