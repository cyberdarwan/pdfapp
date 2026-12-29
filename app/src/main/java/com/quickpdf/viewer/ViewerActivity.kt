package com.quickpdf.viewer

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.quickpdf.viewer.data.RecentFilesStore
import com.quickpdf.viewer.data.SignatureStore
import com.quickpdf.viewer.databinding.ActivityViewerBinding
import com.quickpdf.viewer.databinding.DialogSignatureBinding
import com.quickpdf.viewer.databinding.DialogTextAnnotationBinding
import com.quickpdf.viewer.model.EditorTool
import com.quickpdf.viewer.model.NormPoint
import com.quickpdf.viewer.model.PageEntry
import com.quickpdf.viewer.model.PdfAnnotation
import com.quickpdf.viewer.model.ReadingMode
import com.quickpdf.viewer.model.RecentPdf
import com.quickpdf.viewer.pdf.DocumentHistory
import com.quickpdf.viewer.pdf.InternalLaunchRegistry
import com.quickpdf.viewer.pdf.PdfEditorSaver
import com.quickpdf.viewer.pdf.PdfFileUtils
import com.quickpdf.viewer.pdf.PdfOpenException
import com.quickpdf.viewer.pdf.PdfPageRenderer
import com.quickpdf.viewer.pdf.PdfTextSearcher
import com.quickpdf.viewer.pdf.PdfUriValidator
import com.quickpdf.viewer.pdf.SearchResult
import com.quickpdf.viewer.ui.PageOrganizerSheet
import com.quickpdf.viewer.ui.PdfPageView
import com.quickpdf.viewer.ui.PdfPagesAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections

class ViewerActivity : AppCompatActivity(), PdfPageView.Listener {

    private lateinit var binding: ActivityViewerBinding
    private lateinit var renderer: PdfPageRenderer
    private lateinit var recentStore: RecentFilesStore
    private lateinit var signatureStore: SignatureStore
    private lateinit var adapter: PdfPagesAdapter
    private lateinit var layoutManager: LinearLayoutManager

    private val history = DocumentHistory()
    private var pages: List<PageEntry> = emptyList()
    private var initialPageCount: Int = 0

    private var sourceUri: Uri? = null
    private var documentName: String = "Document.pdf"
    private var documentSizeBytes: Long = -1L
    private var currentPageIndex: Int = 0
    private var startPageRequested: Int = 0
    private var openedFromRecents: Boolean = false
    private var trackInRecents: Boolean = false

    private var isEditMode: Boolean = false
    private var activeTool: EditorTool = EditorTool.VIEW
    private var readingMode: ReadingMode = ReadingMode.NORMAL
    private var chromeVisible: Boolean = true
    private var isSeeking: Boolean = false
    private var finishAfterSave: Boolean = false

    // Tool configuration
    private val penColors by lazy {
        intArrayOf(
            ContextCompat.getColor(this, R.color.ink_black),
            ContextCompat.getColor(this, R.color.ink_blue),
            ContextCompat.getColor(this, R.color.ink_red),
            ContextCompat.getColor(this, R.color.ink_green),
            ContextCompat.getColor(this, R.color.ink_orange),
            ContextCompat.getColor(this, R.color.ink_white)
        )
    }
    private val highlightColors by lazy {
        intArrayOf(
            ContextCompat.getColor(this, R.color.hl_yellow),
            ContextCompat.getColor(this, R.color.hl_green),
            ContextCompat.getColor(this, R.color.hl_pink),
            ContextCompat.getColor(this, R.color.hl_blue),
            ContextCompat.getColor(this, R.color.hl_orange)
        )
    }
    private val penWidths = floatArrayOf(0.0026f, 0.0048f, 0.009f)
    private val highlightWidths = floatArrayOf(0.018f, 0.028f, 0.044f)
    private val textSizes = floatArrayOf(0.016f, 0.022f, 0.032f)

    private var selectedPenColorIdx = 0
    private var selectedPenWidthIdx = 1
    private var selectedHlColorIdx = 0
    private var selectedHlWidthIdx = 1
    private var selectedTextColorIdx = 0
    private var selectedTextSizeIdx = 1
    private var selectedSigColorIdx = 0

    // Search state
    private var searchJob: Job? = null
    private var searchMatchOriginalPages: List<Int> = emptyList()
    private var searchMatchCursor: Int = -1

    private var lastTopInset = 0
    private var lastBottomInset = 0

    private val saveAsLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri: Uri? ->
        if (uri != null) {
            performSave(uri)
        } else {
            finishAfterSave = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        applyScreenSecurity(isScreenshotBlocked())
        binding = ActivityViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnSave.filterTouchesWhenObscured = true
        binding.btnToggleEdit.filterTouchesWhenObscured = true
        binding.btnDoneEdit.filterTouchesWhenObscured = true
        binding.btnMore.filterTouchesWhenObscured = true

        renderer = PdfPageRenderer(this)
        recentStore = RecentFilesStore(this)
        signatureStore = SignatureStore(this)

        setupInsets()
        setupViewer()
        setupToolbar()
        setupSearch()
        setupEditToolbar()
        setupBackNavigation()

        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (history.hasUnsavedChanges) {
            showUnsavedDialog(onDiscard = {
                setIntent(intent)
                handleIncomingIntent(intent)
            })
        } else {
            setIntent(intent)
            handleIncomingIntent(intent)
        }
    }

    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootViewer) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            lastTopInset = bars.top
            lastBottomInset = bars.bottom
            binding.topChrome.setPadding(0, bars.top, 0, 0)
            binding.bottomViewBar.setPadding(0, 0, 0, bars.bottom)
            binding.bottomEditBar.setPadding(0, 0, 0, bars.bottom)
            updateRecyclerPadding()
            insets
        }
    }

    private fun updateRecyclerPadding() {
        val d = resources.displayMetrics.density
        val topPad = lastTopInset + (64 * d).toInt()
        val bottomPad = lastBottomInset + (if (isEditMode) 140 else 78) * d.toInt()
        binding.rvPages.setPadding(0, topPad, 0, bottomPad)
    }

    private fun setupViewer() {
        layoutManager = LinearLayoutManager(this)
        adapter = PdfPagesAdapter(renderer, lifecycleScope, this).apply {
            viewportWidthPx = resources.displayMetrics.widthPixels
        }

        binding.rvPages.layoutManager = layoutManager
        binding.rvPages.adapter = adapter
        binding.rvPages.itemAnimator = null

        binding.rvPages.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (pages.isEmpty() || isSeeking) return
                val first = layoutManager.findFirstVisibleItemPosition()
                val last = layoutManager.findLastVisibleItemPosition()
                if (first == RecyclerView.NO_POSITION) return
                val mid = (first + last) / 2
                if (mid != currentPageIndex && mid in pages.indices) {
                    currentPageIndex = mid
                    updatePageIndicator()
                }
            }
        })

        binding.zoomContainer.onSingleTap = {
            if (!isEditMode && binding.searchBar.visibility != View.VISIBLE) {
                toggleChrome()
            }
        }

        binding.zoomContainer.onZoomSettled = { scale ->
            val targetScale = if (scale > 1.55f) scale.coerceAtMost(2.4f) else 1.4f
            if (kotlin.math.abs(adapter.renderScale - targetScale) > 0.25f) {
                adapter.renderScale = targetScale
                val first = layoutManager.findFirstVisibleItemPosition().coerceAtLeast(0)
                val last = layoutManager.findLastVisibleItemPosition().coerceAtMost(pages.lastIndex)
                if (first <= last) {
                    adapter.notifyItemRangeChanged(first, last - first + 1)
                }
            }
        }

        binding.rootViewer.post {
            val w = binding.rvPages.width
            if (w > 0 && w != adapter.viewportWidthPx) {
                adapter.viewportWidthPx = w
                adapter.notifyDataSetChanged()
            }
        }
    }

    private fun setupToolbar() {
        binding.btnBack.setOnClickListener { onBackPressedDispatcher.onBackPressed() }

        binding.btnReadingMode.setOnClickListener {
            readingMode = readingMode.next()
            adapter.readingMode = readingMode
            adapter.notifyDataSetChanged()
            val label = when (readingMode) {
                ReadingMode.NORMAL -> getString(R.string.reading_mode_normal)
                ReadingMode.DARK -> getString(R.string.reading_mode_dark)
                ReadingMode.SEPIA -> getString(R.string.reading_mode_sepia)
            }
            binding.rootViewer.setBackgroundColor(
                when (readingMode) {
                    ReadingMode.DARK -> Color.parseColor("#0A0A0C")
                    ReadingMode.SEPIA -> Color.parseColor("#DDD3BE")
                    ReadingMode.NORMAL -> ContextCompat.getColor(this, R.color.canvas_bg)
                }
            )
            Toast.makeText(this, label, Toast.LENGTH_SHORT).show()
        }

        binding.btnUndo.setOnClickListener {
            val prev = history.undo(pages) ?: return@setOnClickListener
            applyPages(prev)
        }

        binding.btnRedo.setOnClickListener {
            val next = history.redo(pages) ?: return@setOnClickListener
            applyPages(next)
        }

        binding.btnSave.setOnClickListener {
            finishAfterSave = false
            launchSaveAs()
        }

        binding.btnDoneEdit.setOnClickListener {
            setEditMode(false)
        }

        binding.btnMore.setOnClickListener { anchor ->
            val popup = PopupMenu(this, anchor)
            popup.menuInflater.inflate(R.menu.menu_viewer, popup.menu)
            popup.menu.findItem(R.id.action_block_screenshots)?.isChecked = isScreenshotBlocked()
            popup.setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    R.id.action_search -> {
                        openSearchBar()
                        true
                    }
                    R.id.action_go_to_page -> {
                        showGoToPageDialog()
                        true
                    }
                    R.id.action_organize -> {
                        openPageOrganizer()
                        true
                    }
                    R.id.action_share -> {
                        sharePdf()
                        true
                    }
                    R.id.action_block_screenshots -> {
                        val blocked = !isScreenshotBlocked()
                        setScreenshotBlocked(blocked)
                        applyScreenSecurity(blocked)
                        item.isChecked = blocked
                        true
                    }
                    R.id.action_info -> {
                        showDocInfoDialog()
                        true
                    }
                    else -> false
                }
            }
            popup.show()
        }

        binding.tvPageIndicator.setOnClickListener { showGoToPageDialog() }
        binding.tvPagePill.setOnClickListener { showGoToPageDialog() }

        binding.seekPage.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && progress in pages.indices) {
                    currentPageIndex = progress
                    val label = "${progress + 1} / ${pages.size}"
                    binding.tvPageIndicator.text = label
                    binding.tvPagePill.text = label
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isSeeking = true
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isSeeking = false
                if (currentPageIndex in pages.indices) {
                    layoutManager.scrollToPositionWithOffset(currentPageIndex, 0)
                }
            }
        })

        binding.btnToggleEdit.setOnClickListener {
            if (pages.isEmpty()) return@setOnClickListener
            setEditMode(true)
        }
    }

    private fun setupSearch() {
        binding.etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                runSearch(binding.etSearch.text?.toString().orEmpty())
                hideKeyboard(binding.etSearch)
                true
            } else false
        }
        binding.btnSearchPrev.setOnClickListener { navigateSearchMatch(-1) }
        binding.btnSearchNext.setOnClickListener { navigateSearchMatch(1) }
        binding.btnSearchClose.setOnClickListener { closeSearchBar() }
    }

    private fun openSearchBar() {
        if (!chromeVisible) setChromeVisible(true)
        binding.searchBar.visibility = View.VISIBLE
        binding.etSearch.requestFocus()
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(binding.etSearch, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun closeSearchBar() {
        searchJob?.cancel()
        searchMatchOriginalPages = emptyList()
        searchMatchCursor = -1
        binding.tvSearchCount.text = ""
        binding.etSearch.setText("")
        hideKeyboard(binding.etSearch)
        binding.searchBar.visibility = View.GONE
    }

    private fun runSearch(query: String) {
        val file = renderer.workingFile ?: return
        searchJob?.cancel()
        if (query.isBlank()) {
            searchMatchOriginalPages = emptyList()
            searchMatchCursor = -1
            binding.tvSearchCount.text = ""
            return
        }
        binding.tvSearchCount.text = getString(R.string.searching)
        searchJob = lifecycleScope.launch {
            when (val result = PdfTextSearcher.searchOriginalPages(this@ViewerActivity, file, query)) {
                is SearchResult.Error -> {
                    searchMatchOriginalPages = emptyList()
                    searchMatchCursor = -1
                    binding.tvSearchCount.text = getString(R.string.search_error)
                }
                is SearchResult.Success -> {
                    val hitSet = result.originalPages.toHashSet()
                    // Sort matches in current display order (respects reordered pages)
                    val ordered = pages.map { it.originalIndex }.filter { it in hitSet }
                    searchMatchOriginalPages = ordered
                    if (ordered.isEmpty()) {
                        searchMatchCursor = -1
                        binding.tvSearchCount.text = getString(R.string.no_matches)
                    } else {
                        searchMatchCursor = 0
                        jumpToSearchMatch()
                    }
                }
            }
        }
    }

    private fun navigateSearchMatch(delta: Int) {
        if (searchMatchOriginalPages.isEmpty()) return
        val size = searchMatchOriginalPages.size
        searchMatchCursor = ((searchMatchCursor + delta) % size + size) % size
        jumpToSearchMatch()
    }

    private fun jumpToSearchMatch() {
        if (searchMatchCursor !in searchMatchOriginalPages.indices) return
        val origIdx = searchMatchOriginalPages[searchMatchCursor]
        val adapterPos = pages.indexOfFirst { it.originalIndex == origIdx }
        binding.tvSearchCount.text = getString(
            R.string.match_status,
            searchMatchCursor + 1,
            searchMatchOriginalPages.size
        )
        if (adapterPos >= 0) {
            jumpToPage(adapterPos)
        }
    }

    private fun setupEditToolbar() {
        binding.toolPan.setOnClickListener { selectTool(EditorTool.VIEW) }
        binding.toolPen.setOnClickListener { selectTool(EditorTool.PEN) }
        binding.toolHighlight.setOnClickListener { selectTool(EditorTool.HIGHLIGHT) }
        binding.toolText.setOnClickListener { selectTool(EditorTool.TEXT) }
        binding.toolSign.setOnClickListener {
            val wasSign = activeTool == EditorTool.SIGN
            selectTool(EditorTool.SIGN)
            if (!wasSign && currentPageIndex in pages.indices) {
                val page = pages[currentPageIndex]
                showSignatureDialog(page.id, 0.5f, 0.72f)
            }
        }
        binding.toolErase.setOnClickListener { selectTool(EditorTool.ERASE) }
        binding.toolPages.setOnClickListener { openPageOrganizer() }
        syncToolStyleToAdapter()
    }

    private fun setEditMode(enabled: Boolean) {
        isEditMode = enabled
        if (enabled) {
            closeSearchBar()
            if (!chromeVisible) setChromeVisible(true)
            binding.bottomViewBar.visibility = View.GONE
            binding.bottomEditBar.visibility = View.VISIBLE
            binding.tvPagePill.visibility = View.GONE
            selectTool(if (activeTool == EditorTool.VIEW) EditorTool.PEN else activeTool)
        } else {
            activeTool = EditorTool.VIEW
            binding.zoomContainer.isDrawingMode = false
            adapter.activeTool = EditorTool.VIEW
            binding.bottomEditBar.visibility = View.GONE
            binding.bottomViewBar.visibility = View.VISIBLE
            adapter.notifyDataSetChanged()
        }
        updateTopBarButtons()
        updateRecyclerPadding()
    }

    private fun selectTool(tool: EditorTool) {
        activeTool = tool
        binding.zoomContainer.isDrawingMode = tool != EditorTool.VIEW
        adapter.activeTool = tool

        binding.toolPan.isSelected = tool == EditorTool.VIEW
        binding.toolPen.isSelected = tool == EditorTool.PEN
        binding.toolHighlight.isSelected = tool == EditorTool.HIGHLIGHT
        binding.toolText.isSelected = tool == EditorTool.TEXT
        binding.toolSign.isSelected = tool == EditorTool.SIGN
        binding.toolErase.isSelected = tool == EditorTool.ERASE

        binding.tvEditHint.visibility = if (tool != EditorTool.VIEW) View.VISIBLE else View.GONE
        rebuildToolOptionsBar()
        syncToolStyleToAdapter()
        adapter.notifyDataSetChanged()
    }

    private fun rebuildToolOptionsBar() {
        val showOptions = activeTool == EditorTool.PEN || activeTool == EditorTool.HIGHLIGHT
        binding.toolOptionsBar.visibility = if (showOptions) View.VISIBLE else View.GONE
        if (!showOptions) return

        val colors = if (activeTool == EditorTool.PEN) penColors else highlightColors
        val selectedColor = if (activeTool == EditorTool.PEN) selectedPenColorIdx else selectedHlColorIdx
        populateColorSwatches(binding.colorSwatchContainer, colors, selectedColor) { idx ->
            if (activeTool == EditorTool.PEN) selectedPenColorIdx = idx else selectedHlColorIdx = idx
            syncToolStyleToAdapter()
            rebuildToolOptionsBar()
        }

        val labels = arrayOf("S", "M", "L")
        val selectedSize = if (activeTool == EditorTool.PEN) selectedPenWidthIdx else selectedHlWidthIdx
        populateSizePills(binding.sizeContainer, labels, selectedSize) { idx ->
            if (activeTool == EditorTool.PEN) selectedPenWidthIdx = idx else selectedHlWidthIdx = idx
            syncToolStyleToAdapter()
            rebuildToolOptionsBar()
        }
    }

    private fun populateColorSwatches(
        container: LinearLayout,
        colors: IntArray,
        selectedIdx: Int,
        onSelect: (Int) -> Unit
    ) {
        container.removeAllViews()
        val d = resources.displayMetrics.density
        val size = (28 * d).toInt()
        val margin = (8 * d).toInt()
        colors.forEachIndexed { idx, color ->
            val wrapper = FrameLayout(this).apply {
                val lp = LinearLayout.LayoutParams(size, size).apply { marginEnd = margin }
                layoutParams = lp
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    val isSelected = idx == selectedIdx
                    val strokeW = if (isSelected) (2.5f * d).toInt() else (1f * d).toInt()
                    val strokeColor = if (isSelected) {
                        ContextCompat.getColor(this@ViewerActivity, R.color.brand_primary)
                    } else {
                        ContextCompat.getColor(this@ViewerActivity, R.color.divider)
                    }
                    setStroke(strokeW, strokeColor)
                }
                setOnClickListener { onSelect(idx) }
            }
            container.addView(wrapper)
        }
    }

    private fun populateSizePills(
        container: LinearLayout,
        labels: Array<String>,
        selectedIdx: Int,
        onSelect: (Int) -> Unit
    ) {
        container.removeAllViews()
        val d = resources.displayMetrics.density
        val size = (30 * d).toInt()
        labels.forEachIndexed { idx, label ->
            val selected = idx == selectedIdx
            val tv = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    marginStart = (4 * d).toInt()
                }
                gravity = Gravity.CENTER
                text = label
                textSize = 12f
                setTextColor(
                    ContextCompat.getColor(
                        this@ViewerActivity,
                        if (selected) R.color.brand_on_primary else R.color.text_secondary
                    )
                )
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(
                        ContextCompat.getColor(
                            this@ViewerActivity,
                            if (selected) R.color.brand_primary else R.color.surface_variant
                        )
                    )
                }
                setOnClickListener { onSelect(idx) }
            }
            container.addView(tv)
        }
    }

    private fun syncToolStyleToAdapter() {
        adapter.strokeColor = penColors[selectedPenColorIdx]
        adapter.strokeWidthRatio = penWidths[selectedPenWidthIdx]
        adapter.highlightColor = highlightColors[selectedHlColorIdx]
        adapter.highlightWidthRatio = highlightWidths[selectedHlWidthIdx]
    }

    private fun updateTopBarButtons() {
        binding.btnUndo.visibility = if (isEditMode) View.VISIBLE else View.GONE
        binding.btnRedo.visibility = if (isEditMode) View.VISIBLE else View.GONE
        binding.btnUndo.isEnabled = history.canUndo
        binding.btnRedo.isEnabled = history.canRedo
        binding.btnUndo.alpha = if (history.canUndo) 1f else 0.32f
        binding.btnRedo.alpha = if (history.canRedo) 1f else 0.32f

        binding.btnDoneEdit.visibility = if (isEditMode) View.VISIBLE else View.GONE
        binding.btnReadingMode.visibility = if (isEditMode) View.GONE else View.VISIBLE
        binding.btnMore.visibility = if (isEditMode) View.GONE else View.VISIBLE

        val dirty = history.hasUnsavedChanges
        binding.btnSave.visibility = if (dirty) View.VISIBLE else View.GONE
        binding.unsavedDot.visibility = if (dirty) View.VISIBLE else View.GONE
    }

    private fun toggleChrome() = setChromeVisible(!chromeVisible)

    private fun setChromeVisible(visible: Boolean) {
        chromeVisible = visible
        val topOffset = if (visible) 0f else -binding.topChrome.height.toFloat().coerceAtLeast(240f)
        val botOffset = if (visible) 0f else binding.bottomViewBar.height.toFloat().coerceAtLeast(200f)
        binding.topChrome.animate().translationY(topOffset).setDuration(180).start()
        binding.bottomViewBar.animate().translationY(botOffset).setDuration(180).start()
        if (!isEditMode && pages.isNotEmpty()) {
            binding.tvPagePill.visibility = if (visible) View.GONE else View.VISIBLE
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    binding.searchBar.visibility == View.VISIBLE -> closeSearchBar()
                    isEditMode -> setEditMode(false)
                    history.hasUnsavedChanges -> showUnsavedDialog()
                    else -> finish()
                }
            }
        })
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) {
            finish()
            return
        }
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> intent.data
        }
        if (uri == null) {
            Toast.makeText(this, R.string.error_open_pdf, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        if (!PdfUriValidator.isAllowedExternalUri(uri.scheme, uri.authority, packageName)) {
            Toast.makeText(this, R.string.error_unsupported_uri, Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val token = intent.getStringExtra(EXTRA_LAUNCH_TOKEN)
        val internal = InternalLaunchRegistry.consume(token, uri.toString())
        trackInRecents = internal != null
        openedFromRecents = internal?.fromRecents == true
        startPageRequested = internal?.startPage ?: 0
        sourceUri = uri
        openDocument(uri)
    }

    private fun openDocument(uri: Uri) {
        showLoading(true, getString(R.string.app_name) + "…")
        lifecycleScope.launch {
            try {
                val meta = withContext(Dispatchers.IO) { PdfFileUtils.queryMeta(this@ViewerActivity, uri) }
                documentName = meta.name
                documentSizeBytes = meta.sizeBytes
                binding.tvTitle.text = documentName

                val sizes = renderer.open(uri)
                if (sizes.isEmpty()) {
                    Toast.makeText(this@ViewerActivity, R.string.error_empty_pdf, Toast.LENGTH_LONG).show()
                    finish()
                    return@launch
                }

                initialPageCount = sizes.size
                pages = sizes.mapIndexed { idx, sz ->
                    PageEntry(
                        id = idx.toLong() + 1L,
                        originalIndex = idx,
                        originalWidth = sz.width,
                        originalHeight = sz.height
                    )
                }
                history.reset()
                if (documentSizeBytes < 0) {
                    documentSizeBytes = renderer.workingFile?.length() ?: -1L
                }

                adapter.submitList(pages) {
                    val target = startPageRequested.coerceIn(0, pages.lastIndex)
                    currentPageIndex = target
                    layoutManager.scrollToPositionWithOffset(target, 0)
                    updatePageIndicator()
                }

                if (trackInRecents) {
                    recentStore.upsert(
                        RecentPdf(
                            uriString = uri.toString(),
                            name = documentName,
                            sizeBytes = documentSizeBytes,
                            pageCount = pages.size,
                            lastOpenedMs = System.currentTimeMillis(),
                            lastPage = startPageRequested.coerceIn(0, pages.lastIndex)
                        )
                    )
                }

                val activeFile = renderer.workingFile
                launch(Dispatchers.IO) {
                    PdfFileUtils.cleanupOldCache(applicationContext, activeWorkFile = activeFile)
                }

                updatePageIndicator()
                updateTopBarButtons()
            } catch (e: PdfOpenException) {
                val msgRes = when (e) {
                    is PdfOpenException.PasswordProtected -> R.string.error_password_pdf
                    is PdfOpenException.PermissionDenied -> R.string.error_permission_pdf
                    is PdfOpenException.TooLarge -> R.string.error_too_large_pdf
                    is PdfOpenException.InvalidPdf -> R.string.error_invalid_pdf
                    is PdfOpenException.EmptyPdf -> R.string.error_empty_pdf
                    is PdfOpenException.IoError -> R.string.error_open_pdf
                }
                Toast.makeText(this@ViewerActivity, msgRes, Toast.LENGTH_LONG).show()
                if (openedFromRecents) recentStore.remove(uri.toString())
                finish()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(this@ViewerActivity, R.string.error_open_pdf, Toast.LENGTH_LONG).show()
                if (openedFromRecents) recentStore.remove(uri.toString())
                finish()
            } finally {
                showLoading(false)
            }
        }
    }

    private fun updatePageIndicator() {
        val total = pages.size
        if (total == 0) return
        val clamped = currentPageIndex.coerceIn(0, total - 1)
        currentPageIndex = clamped
        val label = "${clamped + 1} / $total"
        binding.tvPageIndicator.text = label
        binding.tvPagePill.text = label
        binding.seekPage.max = (total - 1).coerceAtLeast(1)
        binding.seekPage.isEnabled = total > 1
        if (!isSeeking) {
            binding.seekPage.progress = clamped
        }
    }

    private fun jumpToPage(index: Int) {
        if (pages.isEmpty()) return
        val target = index.coerceIn(0, pages.lastIndex)
        currentPageIndex = target
        binding.zoomContainer.resetZoom(animate = false)
        layoutManager.scrollToPositionWithOffset(target, 0)
        updatePageIndicator()
    }

    private fun mutatePages(transform: (List<PageEntry>) -> List<PageEntry>): List<PageEntry> {
        val updated = transform(pages)
        if (updated == pages) return pages
        history.recordBeforeChange(pages)
        applyPages(updated)
        return updated
    }

    private fun applyPages(updated: List<PageEntry>) {
        pages = updated
        if (pages.isNotEmpty()) {
            currentPageIndex = currentPageIndex.coerceIn(0, pages.lastIndex)
        }
        adapter.submitList(pages)
        updatePageIndicator()
        updateTopBarButtons()
    }

    // ---- PdfPageView.Listener ----

    override fun onAddAnnotation(pageId: Long, annotation: PdfAnnotation) {
        mutatePages { list ->
            list.map { entry ->
                if (entry.id == pageId) entry.copy(annotations = entry.annotations + annotation) else entry
            }
        }
    }

    override fun onUpdateAnnotation(pageId: Long, annotation: PdfAnnotation) {
        mutatePages { list ->
            list.map { entry ->
                if (entry.id == pageId) {
                    entry.copy(annotations = entry.annotations.map { if (it.id == annotation.id) annotation else it })
                } else entry
            }
        }
    }

    override fun onRemoveAnnotation(pageId: Long, annotationId: String) {
        mutatePages { list ->
            list.map { entry ->
                if (entry.id == pageId) {
                    entry.copy(annotations = entry.annotations.filterNot { it.id == annotationId })
                } else entry
            }
        }
    }

    override fun onRequestAddText(pageId: Long, baseX: Float, baseY: Float) {
        showTextDialog(pageId, baseX, baseY, existing = null)
    }

    override fun onRequestEditText(pageId: Long, annotation: PdfAnnotation.Text) {
        showTextDialog(pageId, annotation.x, annotation.y, existing = annotation)
    }

    override fun onRequestPlaceSignature(pageId: Long, baseX: Float, baseY: Float) {
        showSignatureDialog(pageId, baseX, baseY)
    }

    // ---- Dialogs ----

    private fun showTextDialog(pageId: Long, baseX: Float, baseY: Float, existing: PdfAnnotation.Text?) {
        val dialogBinding = DialogTextAnnotationBinding.inflate(layoutInflater)
        var colorIdx = existing?.let { ann -> penColors.indexOfFirst { it == ann.color }.takeIf { it >= 0 } }
            ?: selectedTextColorIdx
        var sizeIdx = existing?.let { ann -> textSizes.indices.minByOrNull { kotlin.math.abs(textSizes[it] - ann.fontSizeRatio) } }
            ?: selectedTextSizeIdx

        if (existing != null) {
            dialogBinding.etAnnotationText.setText(existing.text)
            dialogBinding.etAnnotationText.setSelection(existing.text.length)
        }

        fun refreshPickers() {
            populateColorSwatches(dialogBinding.textColorRow, penColors.copyOfRange(0, 5), colorIdx.coerceIn(0, 4)) {
                colorIdx = it
                selectedTextColorIdx = it
                refreshPickers()
            }
            populateSizePills(dialogBinding.textSizeRow, arrayOf("S", "M", "L"), sizeIdx) {
                sizeIdx = it
                selectedTextSizeIdx = it
                refreshPickers()
            }
        }
        refreshPickers()

        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(if (existing == null) R.string.add_text_title else R.string.edit_text_title)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                val text = dialogBinding.etAnnotationText.text?.toString()?.trimEnd().orEmpty()
                if (text.isBlank()) {
                    if (existing != null) onRemoveAnnotation(pageId, existing.id)
                    return@setPositiveButton
                }
                if (existing == null) {
                    val pageRot = pages.firstOrNull { it.id == pageId }?.extraRotationDeg ?: 0
                    onAddAnnotation(
                        pageId,
                        PdfAnnotation.Text(
                            x = baseX,
                            y = baseY,
                            text = text,
                            color = penColors[colorIdx.coerceIn(0, 4)],
                            fontSizeRatio = textSizes[sizeIdx],
                            rotationDeg = pageRot
                        )
                    )
                } else {
                    onUpdateAnnotation(
                        pageId,
                        existing.copy(
                            text = text,
                            color = penColors[colorIdx.coerceIn(0, 4)],
                            fontSizeRatio = textSizes[sizeIdx]
                        )
                    )
                }
            }

        if (existing != null) {
            builder.setNeutralButton(R.string.delete) { _, _ ->
                onRemoveAnnotation(pageId, existing.id)
            }
        }
        val dlg = builder.create()
        dlg.show()
        dialogBinding.etAnnotationText.requestFocus()
    }

    private fun showSignatureDialog(pageId: Long, centerBaseX: Float, centerBaseY: Float) {
        val dialogBinding = DialogSignatureBinding.inflate(layoutInflater)
        val sigPalette = penColors.copyOfRange(0, 3) // Black, Blue, Red
        var colorIdx = selectedSigColorIdx.coerceIn(0, 2)
        dialogBinding.signaturePad.inkColor = sigPalette[colorIdx]

        fun refreshColors() {
            populateColorSwatches(dialogBinding.sigColorRow, sigPalette, colorIdx) {
                colorIdx = it
                selectedSigColorIdx = it
                dialogBinding.signaturePad.inkColor = sigPalette[it]
                refreshColors()
            }
        }
        refreshColors()

        dialogBinding.btnClearSig.setOnClickListener { dialogBinding.signaturePad.clear() }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.signature_title)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok, null)
            .create()

        if (signatureStore.hasSaved()) {
            dialogBinding.btnUseSavedSig.visibility = View.VISIBLE
            dialogBinding.btnUseSavedSig.setOnClickListener {
                val saved = signatureStore.load()
                if (saved != null) {
                    placeSignature(pageId, centerBaseX, centerBaseY, saved.strokes, saved.aspectRatio, sigPalette[colorIdx])
                    dialog.dismiss()
                }
            }
        }

        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val exported = dialogBinding.signaturePad.exportNormalized()
                if (exported == null) {
                    Toast.makeText(this, R.string.signature_empty, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (dialogBinding.cbSaveSignature.isChecked) {
                    signatureStore.save(exported.strokes, exported.aspectRatio)
                }
                placeSignature(pageId, centerBaseX, centerBaseY, exported.strokes, exported.aspectRatio, sigPalette[colorIdx])
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun placeSignature(
        pageId: Long,
        centerX: Float,
        centerY: Float,
        strokes: List<List<NormPoint>>,
        aspectRatio: Float,
        color: Int
    ) {
        val page = pages.firstOrNull { it.id == pageId } ?: return
        val pageAspect = page.originalWidth.coerceAtLeast(1).toFloat() / page.originalHeight.coerceAtLeast(1).toFloat()
        val sigW = 0.34f
        val sigH = ((sigW * pageAspect) / aspectRatio).coerceIn(0.05f, 0.25f)
        val x = (centerX - sigW / 2f).coerceIn(0.03f, 1f - sigW - 0.03f)
        val y = (centerY - sigH / 2f).coerceIn(0.03f, 1f - sigH - 0.03f)
        val sig = PdfAnnotation.Signature(
            x = x,
            y = y,
            width = sigW,
            height = sigH,
            strokes = strokes,
            color = color
        )
        adapter.selectAnnotationOnNextBind(pageId, sig.id)
        onAddAnnotation(pageId, sig)
    }

    private fun openPageOrganizer() {
        if (pages.isEmpty()) return
        PageOrganizerSheet(
            context = this,
            renderer = renderer,
            scope = lifecycleScope,
            initialPages = pages,
            onJumpToPage = { pos -> jumpToPage(pos) },
            onRotatePage = { pos ->
                mutatePages { list ->
                    list.mapIndexed { i, entry ->
                        if (i == pos) entry.copy(extraRotationDeg = (entry.extraRotationDeg + 90) % 360) else entry
                    }
                }
            },
            onMovePage = { from, to ->
                if (from in pages.indices && to in pages.indices) {
                    mutatePages { list ->
                        list.toMutableList().also { Collections.swap(it, from, to) }
                    }
                } else pages
            },
            onDeletePage = { pos ->
                if (pages.size <= 1) {
                    Toast.makeText(this, R.string.cannot_delete_last_page, Toast.LENGTH_SHORT).show()
                    pages
                } else {
                    mutatePages { list -> list.filterIndexed { i, _ -> i != pos } }
                }
            }
        ).show()
    }

    private fun showGoToPageDialog() {
        if (pages.isEmpty()) return
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = getString(R.string.page_number_hint, pages.size)
            setText((currentPageIndex + 1).toString())
            selectAll()
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.go_to_page)
            .setView(input)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                val num = input.text?.toString()?.toIntOrNull() ?: return@setPositiveButton
                jumpToPage((num - 1).coerceIn(0, pages.lastIndex))
            }
            .show()
    }

    private fun showDocInfoDialog() {
        val sizeStr = PdfFileUtils.formatFileSize(documentSizeBytes).ifEmpty { "Unknown" }
        val annCount = pages.sumOf { it.annotations.size }
        val msg = buildString {
            append("Name: ").append(documentName).append('\n')
            append("Pages: ").append(pages.size).append('\n')
            append("Size: ").append(sizeStr)
            if (annCount > 0) append("\nAnnotations added: ").append(annCount)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.doc_info)
            .setMessage(msg)
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private fun launchSaveAs() {
        saveAsLauncher.launch(PdfFileUtils.suggestedEditedName(documentName))
    }

    private fun showUnsavedDialog(onDiscard: () -> Unit = { finish() }) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.unsaved_title)
            .setMessage(R.string.unsaved_message)
            .setPositiveButton(R.string.save) { _, _ ->
                finishAfterSave = true
                launchSaveAs()
            }
            .setNegativeButton(R.string.discard) { _, _ -> onDiscard() }
            .setNeutralButton(R.string.cancel, null)
            .show()
    }

    private fun performSave(destinationUri: Uri) {
        val src = renderer.workingFile ?: return
        showLoading(true, getString(R.string.saving_pdf))
        lifecycleScope.launch {
            try {
                PdfEditorSaver.saveToUri(this@ViewerActivity, src, pages, destinationUri)

                try {
                    contentResolver.takePersistableUriPermission(
                        destinationUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: SecurityException) {
                }

                sourceUri = destinationUri
                trackInRecents = true
                val meta = withContext(Dispatchers.IO) { PdfFileUtils.queryMeta(this@ViewerActivity, destinationUri) }
                documentName = meta.name
                if (meta.sizeBytes > 0) documentSizeBytes = meta.sizeBytes
                binding.tvTitle.text = documentName

                history.markSaved()
                updateTopBarButtons()

                recentStore.upsert(
                    RecentPdf(
                        uriString = destinationUri.toString(),
                        name = documentName,
                        sizeBytes = documentSizeBytes,
                        pageCount = pages.size,
                        lastOpenedMs = System.currentTimeMillis(),
                        lastPage = currentPageIndex
                    )
                )

                Toast.makeText(this@ViewerActivity, R.string.saved_success, Toast.LENGTH_SHORT).show()
                if (finishAfterSave) finish()
            } catch (_: Exception) {
                finishAfterSave = false
                Toast.makeText(this@ViewerActivity, R.string.save_failed, Toast.LENGTH_LONG).show()
            } finally {
                showLoading(false)
            }
        }
    }

    private fun isModifiedFromSource(): Boolean {
        if (pages.size != initialPageCount) return true
        return pages.withIndex().any { (i, e) ->
            e.originalIndex != i || e.extraRotationDeg != 0 || e.annotations.isNotEmpty()
        }
    }

    private fun sharePdf() {
        val src = renderer.workingFile ?: return
        showLoading(true, getString(R.string.saving_pdf))
        lifecycleScope.launch {
            try {
                val shareDir = File(cacheDir, "share").apply { mkdirs() }
                val safeName = PdfUriValidator.sanitizeShareFilename(documentName)
                val shareFile = File(shareDir, safeName)

                if (isModifiedFromSource()) {
                    PdfEditorSaver.saveToFile(this@ViewerActivity, src, pages, shareFile)
                } else {
                    withContext(Dispatchers.IO) { src.copyTo(shareFile, overwrite = true) }
                }

                val shareUri = FileProvider.getUriForFile(
                    this@ViewerActivity,
                    "${applicationIdOrPackage()}.fileprovider",
                    shareFile
                )
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "application/pdf"
                    putExtra(Intent.EXTRA_STREAM, shareUri)
                    clipData = ClipData.newUri(contentResolver, "PDF", shareUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(send, getString(R.string.share_pdf)))
            } catch (_: Exception) {
                Toast.makeText(this@ViewerActivity, R.string.save_failed, Toast.LENGTH_SHORT).show()
            } finally {
                showLoading(false)
            }
        }
    }

    private fun applicationIdOrPackage(): String = applicationContext.packageName

    private fun showLoading(show: Boolean, label: String = "") {
        binding.tvLoadingLabel.text = label
        binding.loadingOverlay.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun hideKeyboard(view: View) {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(view.windowToken, 0)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        binding.zoomContainer.resetZoom(animate = false)
        binding.rootViewer.post {
            val w = binding.rvPages.width
            if (w > 0) {
                adapter.viewportWidthPx = w
                adapter.notifyDataSetChanged()
            }
        }
    }

    override fun onPause() {
        super.onPause()
        if (trackInRecents) {
            sourceUri?.let { recentStore.updateLastPage(it.toString(), currentPageIndex) }
        }
    }

    override fun onDestroy() {
        searchJob?.cancel()
        if (::renderer.isInitialized) {
            val r = renderer
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                r.close()
            }
        }
        super.onDestroy()
    }

    private fun isScreenshotBlocked(): Boolean =
        getSharedPreferences(PREFS_VIEWER, Context.MODE_PRIVATE)
            .getBoolean(KEY_BLOCK_SCREENSHOTS, true)

    private fun setScreenshotBlocked(blocked: Boolean) {
        getSharedPreferences(PREFS_VIEWER, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_BLOCK_SCREENSHOTS, blocked)
            .apply()
    }

    private fun applyScreenSecurity(blocked: Boolean) {
        if (blocked) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    companion object {
        const val EXTRA_LAUNCH_TOKEN = "extra_launch_token"
        private const val PREFS_VIEWER = "quickpdf_viewer_prefs"
        private const val KEY_BLOCK_SCREENSHOTS = "block_screenshots"
    }
}
