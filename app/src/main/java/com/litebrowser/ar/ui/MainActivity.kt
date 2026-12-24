package com.litebrowser.ar.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.GridLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.litebrowser.ar.R
import com.litebrowser.ar.browser.CaptionExtractorJs
import com.litebrowser.ar.data.BrowserPrefs
import com.litebrowser.ar.databinding.ActivityMainBinding
import com.litebrowser.ar.databinding.DialogDataSaverBinding
import com.litebrowser.ar.net.DataSaverBlocker
import com.litebrowser.ar.translate.OfflineTranslator
import com.litebrowser.ar.translate.SubtitleFilter
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

class MainActivity : AppCompatActivity() {

    private data class BrowserTab(
        var webView: WebView? = null,
        var url: String = "",
        var title: String = "صفحة جديدة"
    )

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: BrowserPrefs
    private val translator = OfflineTranslator()

    private val tabs = mutableListOf<BrowserTab>()
    private var activeTabIndex = 0

    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private val subtitleSeq = AtomicLong(0)
    private var activeTranslateJob: Job? = null
    private var lastEnglishClean = ""
    private var lastBlockedDisplay = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = BrowserPrefs(this)

        tabs.add(BrowserTab())
        activeTabIndex = 0

        setupUi()
        renderSpeedDial()
        refreshModelStatus()
        updateSubtitleAppearance()

        val incomingUrl = extractIncomingUrl(intent)
        if (incomingUrl != null) {
            loadUrl(incomingUrl)
        } else {
            showHome()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    customView != null -> hideFullscreen()
                    currentWebView()?.canGoBack() == true -> currentWebView()?.goBack()
                    currentTab().url.isNotEmpty() -> showHome()
                    else -> finish()
                }
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        extractIncomingUrl(intent)?.let { loadUrl(it) }
    }

    private fun setupUi() {
        binding.etUrl.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                loadUrl(binding.etUrl.text.toString())
                hideKeyboard()
                true
            } else false
        }

        binding.btnRefresh.setOnClickListener {
            val wv = currentWebView()
            if (wv != null && currentTab().url.isNotEmpty()) {
                wv.settings.cacheMode = if (isOnline()) WebSettings.LOAD_DEFAULT else WebSettings.LOAD_CACHE_ELSE_NETWORK
                wv.reload()
            } else {
                renderSpeedDial()
            }
        }

        binding.btnShield.setOnClickListener { showDataSaverSheet() }
        binding.cardHomeDataSaver.setOnClickListener { showDataSaverSheet() }
        binding.btnHomeDownloadModel.setOnClickListener { downloadModel() }

        binding.btnTabs.setOnClickListener { showTabsDialog() }
        binding.btnBack.setOnClickListener {
            val wv = currentWebView()
            if (wv?.canGoBack() == true) wv.goBack() else showHome()
        }
        binding.btnForward.setOnClickListener {
            val wv = currentWebView()
            if (wv?.canGoForward() == true) wv.goForward()
        }
        binding.btnHome.setOnClickListener { showHome() }
        binding.btnBookmark.setOnClickListener { toggleBookmark() }
        binding.btnSubtitles.setOnClickListener {
            prefs.subtitlesEnabled = !prefs.subtitlesEnabled
            updateSubtitleAppearance()
            Toast.makeText(
                this,
                if (prefs.subtitlesEnabled) "تم تفعيل شريط ترجمة الفيديو" else "تم إخفاء شريط ترجمة الفيديو",
                Toast.LENGTH_SHORT
            ).show()
        }

        binding.btnMenu.setOnClickListener { showOverflowMenu() }

        // Subtitle bar quick controls
        binding.btnToggleEn.setOnClickListener {
            prefs.showOriginalEnglish = !prefs.showOriginalEnglish
            updateSubtitleAppearance()
        }
        binding.btnFontUp.setOnClickListener {
            prefs.subtitleFontSizeSp = prefs.subtitleFontSizeSp + 2f
            updateSubtitleAppearance()
        }
        binding.btnFontDown.setOnClickListener {
            prefs.subtitleFontSizeSp = prefs.subtitleFontSizeSp - 2f
            updateSubtitleAppearance()
        }
        binding.btnHideSubtitle.setOnClickListener {
            prefs.subtitlesEnabled = false
            updateSubtitleAppearance()
        }
    }

    private fun currentTab(): BrowserTab = tabs[activeTabIndex]

    private fun currentWebView(): WebView? = currentTab().webView

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebView(tab: BrowserTab): WebView {
        tab.webView?.let { return it }

        val wv = WebView(this).apply {
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            applyWebSettings(settings)
            addJavascriptInterface(CaptionBridge(), "LiteArBridge")

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val uri = request?.url ?: return false
                    val scheme = uri.scheme?.lowercase().orEmpty()
                    if (scheme == "http" || scheme == "https") {
                        return false
                    }
                    // Block intent://, market://, and ad redirect popups cleanly to save data and prevent jumps
                    return true
                }

                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val uri = request?.url ?: return null
                    if (prefs.dataSaverEnabled && DataSaverBlocker.shouldBlockHost(uri.host)) {
                        postUpdateBlockedCounter()
                        return DataSaverBlocker.emptyResponse()
                    }
                    if (prefs.blockImages && DataSaverBlocker.isImageUrl(uri.path)) {
                        postUpdateBlockedCounter()
                        return DataSaverBlocker.emptyResponse()
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    val safeUrl = url.orEmpty()
                    tab.url = safeUrl
                    if (tab === currentTab()) {
                        binding.etUrl.setText(safeUrl)
                        binding.progressBar.visibility = View.VISIBLE
                        binding.homeView.visibility = View.GONE
                        lastEnglishClean = ""
                        updateSubtitleAppearance()
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    tab.url = url.orEmpty()
                    tab.title = view?.title?.takeIf { it.isNotBlank() } ?: tab.url
                    if (tab === currentTab()) {
                        binding.progressBar.visibility = View.GONE
                        binding.etUrl.setText(tab.url)
                        postUpdateBlockedCounter()
                    }
                    view?.evaluateJavascript(CaptionExtractorJs.SCRIPT, null)
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (tab === currentTab()) {
                        binding.progressBar.progress = newProgress
                        if (newProgress >= 100) {
                            binding.progressBar.visibility = View.GONE
                        }
                    }
                    if (newProgress >= 85) {
                        view?.evaluateJavascript(CaptionExtractorJs.SCRIPT, null)
                    }
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    if (!title.isNullOrBlank()) {
                        tab.title = title
                    }
                }

                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    if (customView != null) {
                        callback?.onCustomViewHidden()
                        return
                    }
                    customView = view
                    customViewCallback = callback
                    binding.fullscreenContainer.addView(view)
                    binding.fullscreenContainer.visibility = View.VISIBLE
                    binding.topBar.visibility = View.GONE
                    binding.bottomBar.visibility = View.GONE
                    if (prefs.subtitlesEnabled) {
                        binding.subtitleBar.visibility = View.VISIBLE
                        binding.subtitleBar.bringToFront()
                    }
                }

                override fun onHideCustomView() {
                    hideFullscreen()
                }
            }
        }

        tab.webView = wv
        return wv
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun applyWebSettings(ws: WebSettings) {
        ws.javaScriptEnabled = true
        ws.domStorageEnabled = true
        ws.databaseEnabled = false
        ws.loadWithOverviewMode = true
        ws.useWideViewPort = true
        ws.builtInZoomControls = true
        ws.displayZoomControls = false
        ws.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        ws.loadsImagesAutomatically = !prefs.blockImages
        ws.blockNetworkImage = prefs.blockImages
        ws.mediaPlaybackRequiresUserGesture = prefs.blockAutoplay
        ws.cacheMode = if (isOnline()) WebSettings.LOAD_DEFAULT else WebSettings.LOAD_CACHE_ELSE_NETWORK
    }

    private fun mountActiveWebView() {
        binding.webContainer.removeAllViews()
        tabs.forEachIndexed { idx, tab ->
            if (idx != activeTabIndex) {
                tab.webView?.onPause()
            }
        }
        val tab = currentTab()
        binding.btnTabs.text = tabs.size.toString()

        if (tab.url.isEmpty()) {
            binding.homeView.visibility = View.VISIBLE
            binding.etUrl.setText("")
            binding.subtitleBar.visibility = View.GONE
            binding.progressBar.visibility = View.GONE
            renderSpeedDial()
        } else {
            val wv = ensureWebView(tab)
            binding.homeView.visibility = View.GONE
            binding.webContainer.addView(wv)
            wv.onResume()
            binding.etUrl.setText(tab.url)
            updateSubtitleAppearance()
        }
    }

    private fun loadUrl(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return

        val normalized = when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.contains(".") && !trimmed.contains(" ") -> "https://$trimmed"
            else -> "https://www.google.com/search?q=" + Uri.encode(trimmed)
        }

        val tab = currentTab()
        tab.url = normalized
        val wv = ensureWebView(tab)
        applyWebSettings(wv.settings)
        mountActiveWebView()
        wv.loadUrl(normalized)
    }

    private fun showHome() {
        currentTab().webView?.stopLoading()
        currentTab().url = ""
        currentTab().title = "صفحة جديدة"
        binding.webContainer.removeAllViews()
        binding.homeView.visibility = View.VISIBLE
        binding.etUrl.setText("")
        binding.progressBar.visibility = View.GONE
        binding.subtitleBar.visibility = View.GONE
        renderSpeedDial()
        refreshModelStatus()
    }

    private fun renderSpeedDial() {
        val grid = binding.gridBookmarks
        grid.removeAllViews()
        val bookmarks = prefs.getBookmarks()
        val marginPx = (6 * resources.displayMetrics.density).toInt()
        val padPx = (14 * resources.displayMetrics.density).toInt()

        bookmarks.forEach { bm ->
            val card = TextView(this).apply {
                text = bm.title
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                textSize = 13f
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.bg_pill)
                setPadding(padPx, padPx, padPx, padPx)
                maxLines = 1
                setOnClickListener { loadUrl(bm.url) }
                setOnLongClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("حذف المفضلة")
                        .setMessage("هل تريد حذف \"${bm.title}\" من القائمة؟")
                        .setPositiveButton("حذف") { _, _ ->
                            prefs.removeBookmark(bm.url)
                            renderSpeedDial()
                        }
                        .setNegativeButton("إلغاء", null)
                        .show()
                    true
                }
            }
            val lp = GridLayout.LayoutParams().apply {
                width = 0
                height = GridLayout.LayoutParams.WRAP_CONTENT
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(marginPx, marginPx, marginPx, marginPx)
            }
            card.layoutParams = lp
            grid.addView(card)
        }

        val saverParts = buildList {
            if (prefs.dataSaverEnabled) add("حجب الإعلانات")
            if (prefs.blockImages) add("منع الصور")
            if (prefs.blockAutoplay) add("منع التشغيل التلقائي")
        }
        binding.tvHomeDataSaverSummary.text = if (saverParts.isEmpty()) {
            "وضع توفير البيانات متوقف"
        } else {
            "مفعّل: ${saverParts.joinToString(" • ")}"
        }
        binding.tvHomeDataSaverSummary.setTextColor(
            ContextCompat.getColor(this, if (saverParts.isEmpty()) R.color.text_muted else R.color.accent_green)
        )
    }

    private fun toggleBookmark() {
        val tab = currentTab()
        if (tab.url.isEmpty()) {
            Toast.makeText(this, "افتح موقعًا أولًا لإضافته للمفضلة", Toast.LENGTH_SHORT).show()
            return
        }
        val exists = prefs.getBookmarks().any { it.url == tab.url }
        if (exists) {
            prefs.removeBookmark(tab.url)
            Toast.makeText(this, "تمت إزالة الموقع من المفضلة", Toast.LENGTH_SHORT).show()
        } else {
            prefs.addBookmark(tab.title.take(22), tab.url)
            Toast.makeText(this, "تمت الإضافة للمفضلة", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showTabsDialog() {
        val items = tabs.mapIndexed { idx, tab ->
            val prefix = if (idx == activeTabIndex) "● " else ""
            "$prefix${tab.title.take(28)}"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("التبويبات (${tabs.size}/6)")
            .setItems(items) { _, which ->
                activeTabIndex = which
                mountActiveWebView()
            }
            .setPositiveButton("تبويب جديد") { _, _ ->
                if (tabs.size >= 6) {
                    Toast.makeText(this, "الحد الأقصى 6 تبويبات للحفاظ على السرعة", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                tabs.add(BrowserTab())
                activeTabIndex = tabs.lastIndex
                mountActiveWebView()
            }
            .setNeutralButton("إغلاق الحالي") { _, _ ->
                if (tabs.size <= 1) {
                    showHome()
                } else {
                    val removed = tabs.removeAt(activeTabIndex)
                    removed.webView?.apply {
                        removeJavascriptInterface("LiteArBridge")
                        destroy()
                    }
                    activeTabIndex = activeTabIndex.coerceAtMost(tabs.lastIndex)
                    mountActiveWebView()
                }
            }
            .show()
    }

    private fun showOverflowMenu() {
        val items = arrayOf(
            "إعدادات توفير البيانات",
            "نسخ رابط الصفحة",
            "مسح الكاش لتفريغ المساحة",
            "إعادة ضبط عداد الحجب"
        )
        AlertDialog.Builder(this)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> showDataSaverSheet()
                    1 -> {
                        val url = currentTab().url
                        if (url.isNotEmpty()) {
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("url", url))
                            Toast.makeText(this, "تم نسخ الرابط", Toast.LENGTH_SHORT).show()
                        }
                    }
                    2 -> {
                        currentWebView()?.clearCache(true)
                        Toast.makeText(this, "تم مسح الكاش", Toast.LENGTH_SHORT).show()
                    }
                    3 -> {
                        DataSaverBlocker.resetCounter()
                        postUpdateBlockedCounter()
                    }
                }
            }
            .show()
    }

    private fun showDataSaverSheet() {
        val dialog = BottomSheetDialog(this)
        val sb = DialogDataSaverBinding.inflate(layoutInflater)
        dialog.setContentView(sb.root)

        sb.tvDialogBlockedStats.text = "تم حجب ${DataSaverBlocker.blockedCount.get()} إعلان ومتتبع في هذه الجلسة"
        sb.swBlockAds.isChecked = prefs.dataSaverEnabled
        sb.swBlockImages.isChecked = prefs.blockImages
        sb.swBlockAutoplay.isChecked = prefs.blockAutoplay

        sb.swBlockAds.setOnCheckedChangeListener { _, checked ->
            prefs.dataSaverEnabled = checked
            updateShieldTint()
            renderSpeedDial()
        }
        sb.swBlockImages.setOnCheckedChangeListener { _, checked ->
            prefs.blockImages = checked
            tabs.forEach { it.webView?.settings?.let { ws -> applyWebSettings(ws) } }
            renderSpeedDial()
        }
        sb.swBlockAutoplay.setOnCheckedChangeListener { _, checked ->
            prefs.blockAutoplay = checked
            tabs.forEach { it.webView?.settings?.let { ws -> applyWebSettings(ws) } }
            renderSpeedDial()
        }

        lifecycleScope.launch {
            val ready = translator.isModelReady()
            sb.tvDialogModelStatus.text = getString(if (ready) R.string.model_ready else R.string.model_missing)
            sb.btnDialogDownloadModel.visibility = if (ready) View.GONE else View.VISIBLE
        }

        sb.btnDialogDownloadModel.setOnClickListener {
            sb.btnDialogDownloadModel.isEnabled = false
            sb.tvDialogModelStatus.text = getString(R.string.subtitle_downloading)
            lifecycleScope.launch {
                translator.ensureModelDownloaded()
                    .onSuccess {
                        sb.tvDialogModelStatus.text = getString(R.string.model_ready)
                        sb.btnDialogDownloadModel.visibility = View.GONE
                        refreshModelStatus()
                    }
                    .onFailure {
                        sb.btnDialogDownloadModel.isEnabled = true
                        sb.tvDialogModelStatus.text = "فشل التنزيل — تأكد من الاتصال"
                    }
            }
        }

        dialog.show()
    }

    private fun updateShieldTint() {
        val colorRes = if (prefs.dataSaverEnabled) R.color.accent_green else R.color.text_muted
        binding.tvBlockedCount.setTextColor(ContextCompat.getColor(this, colorRes))
        binding.ivShield.alpha = if (prefs.dataSaverEnabled) 1.0f else 0.4f
    }

    private fun postUpdateBlockedCounter() {
        val count = DataSaverBlocker.blockedCount.get()
        if (count == lastBlockedDisplay) return
        lastBlockedDisplay = count
        runOnUiThread {
            binding.tvBlockedCount.text = count.toString()
        }
    }

    private fun updateSubtitleAppearance() {
        val onPage = currentTab().url.isNotEmpty()
        binding.subtitleBar.visibility = if (onPage && prefs.subtitlesEnabled) View.VISIBLE else View.GONE
        binding.tvArabicLine.textSize = prefs.subtitleFontSizeSp
        binding.tvEnglishLine.textSize = (prefs.subtitleFontSizeSp - 4.5f).coerceAtLeast(10f)
        binding.btnToggleEn.alpha = if (prefs.showOriginalEnglish) 1.0f else 0.45f
        binding.tvEnglishLine.visibility =
            if (prefs.showOriginalEnglish && lastEnglishClean.isNotBlank()) View.VISIBLE else View.GONE
        binding.btnSubtitles.alpha = if (prefs.subtitlesEnabled) 1.0f else 0.4f
    }

    private fun refreshModelStatus() {
        lifecycleScope.launch {
            val ready = translator.isModelReady()
            binding.tvHomeModelStatus.text = getString(if (ready) R.string.model_ready else R.string.model_missing)
            binding.tvHomeModelStatus.setTextColor(
                ContextCompat.getColor(this@MainActivity, if (ready) R.color.accent_green else R.color.text_secondary)
            )
            binding.btnHomeDownloadModel.visibility = if (ready) View.GONE else View.VISIBLE
        }
    }

    private fun downloadModel() {
        binding.btnHomeDownloadModel.isEnabled = false
        binding.tvHomeModelStatus.text = getString(R.string.subtitle_downloading)
        lifecycleScope.launch {
            translator.ensureModelDownloaded()
                .onSuccess {
                    refreshModelStatus()
                    Toast.makeText(this@MainActivity, "تم تنزيل نموذج الترجمة بنجاح", Toast.LENGTH_SHORT).show()
                }
                .onFailure {
                    binding.btnHomeDownloadModel.isEnabled = true
                    binding.tvHomeModelStatus.text = "فشل التنزيل — تأكد من الاتصال"
                }
        }
    }

    private fun hideFullscreen() {
        customView?.let { binding.fullscreenContainer.removeView(it) }
        customView = null
        binding.fullscreenContainer.visibility = View.GONE
        binding.topBar.visibility = View.VISIBLE
        binding.bottomBar.visibility = View.VISIBLE
        updateSubtitleAppearance()
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
    }

    private fun extractIncomingUrl(intent: Intent?): String? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return null
                Regex("https?://\\S+").find(text)?.value
            }
            else -> null
        }
    }

    private fun isOnline(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(binding.etUrl.windowToken, 0)
    }

    inner class CaptionBridge {
        @JavascriptInterface
        fun onCaption(rawText: String) {
            if (!prefs.subtitlesEnabled) return
            val cleaned = SubtitleFilter.cleanForTranslation(rawText) ?: return
            if (cleaned == lastEnglishClean) return
            lastEnglishClean = cleaned

            // Sequence Guard prevents older slow translations from overwriting newer lines
            val seq = subtitleSeq.incrementAndGet()
            activeTranslateJob?.cancel()
            activeTranslateJob = lifecycleScope.launch {
                val result = translator.translate(cleaned)
                if (seq != subtitleSeq.get()) return@launch
                runOnUiThread {
                    if (seq != subtitleSeq.get()) return@runOnUiThread
                    result.onSuccess { arabic ->
                        if (arabic.isNotBlank()) {
                            binding.tvArabicLine.text = arabic
                            if (prefs.showOriginalEnglish) {
                                binding.tvEnglishLine.text = cleaned
                                binding.tvEnglishLine.visibility = View.VISIBLE
                            }
                        }
                    }.onFailure {
                        binding.tvArabicLine.text = getString(R.string.subtitle_downloading)
                    }
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        currentWebView()?.onPause()
    }

    override fun onResume() {
        super.onResume()
        currentWebView()?.onResume()
        updateShieldTint()
        postUpdateBlockedCounter()
    }

    override fun onDestroy() {
        activeTranslateJob?.cancel()
        tabs.forEach { tab ->
            tab.webView?.apply {
                removeJavascriptInterface("LiteArBridge")
                stopLoading()
                destroy()
            }
            tab.webView = null
        }
        translator.close()
        super.onDestroy()
    }
}
