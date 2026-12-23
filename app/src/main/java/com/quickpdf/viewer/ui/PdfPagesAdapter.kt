package com.quickpdf.viewer.ui

import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.quickpdf.viewer.databinding.ItemPdfPageBinding
import com.quickpdf.viewer.model.EditorTool
import com.quickpdf.viewer.model.PageEntry
import com.quickpdf.viewer.model.ReadingMode
import com.quickpdf.viewer.pdf.PdfPageRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class PdfPagesAdapter(
    private val renderer: PdfPageRenderer,
    private val scope: CoroutineScope,
    private val pageListener: PdfPageView.Listener
) : ListAdapter<PageEntry, PdfPagesAdapter.PageViewHolder>(DIFF) {

    var viewportWidthPx: Int = 1080
    var renderScale: Float = 1.4f
    var readingMode: ReadingMode = ReadingMode.NORMAL
    var activeTool: EditorTool = EditorTool.VIEW
    var strokeColor: Int = Color.parseColor("#111111")
    var strokeWidthRatio: Float = 0.0045f
    var highlightColor: Int = Color.parseColor("#FFE600")
    var highlightWidthRatio: Float = 0.026f

    private var pendingSelectAnnotationId: String? = null
    private var pendingSelectPageId: Long = -1L

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long = getItem(position).id

    fun selectAnnotationOnNextBind(pageId: Long, annotationId: String) {
        pendingSelectPageId = pageId
        pendingSelectAnnotationId = annotationId
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageViewHolder {
        val binding = ItemPdfPageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return PageViewHolder(binding)
    }

    override fun onBindViewHolder(holder: PageViewHolder, position: Int) {
        holder.bind(getItem(position), position)
    }

    override fun onViewRecycled(holder: PageViewHolder) {
        holder.cancelRender()
        super.onViewRecycled(holder)
    }

    inner class PageViewHolder(private val binding: ItemPdfPageBinding) :
        RecyclerView.ViewHolder(binding.root) {

        private var renderJob: Job? = null
        private var boundOriginalIndex: Int = -1
        private var boundRenderWidth: Int = -1

        fun bind(entry: PageEntry, position: Int) {
            val horizontalPad = binding.root.paddingLeft + binding.root.paddingRight
            val cardWidth = (viewportWidthPx - horizontalPad).coerceAtLeast(320)
            val cardHeight = (cardWidth / entry.displayWidthRatio()).toInt().coerceIn(180, 4800)

            val lp = binding.pageCard.layoutParams
            if (lp.width != cardWidth || lp.height != cardHeight) {
                lp.width = cardWidth
                lp.height = cardHeight
                binding.pageCard.layoutParams = lp
            }

            // Compute desired bitmap width in the page's *original* orientation
            val targetBaseWidth = if (entry.isQuarterTurn()) {
                (cardHeight * renderScale).toInt().coerceIn(480, 2400)
            } else {
                (cardWidth * renderScale).toInt().coerceIn(480, 2400)
            }

            val pageView = binding.pdfPageView
            pageView.listener = pageListener
            pageView.activeTool = activeTool
            pageView.strokeColor = strokeColor
            pageView.strokeWidthRatio = strokeWidthRatio
            pageView.highlightColor = highlightColor
            pageView.highlightWidthRatio = highlightWidthRatio

            val cached = renderer.getCachedPage(entry.originalIndex, targetBaseWidth)
                ?: renderer.getCachedPage(entry.originalIndex, (cardWidth * 1.4f).toInt())

            pageView.bind(
                pageId = entry.id,
                pageNumber = position + 1,
                extraRotationDeg = entry.extraRotationDeg,
                annotations = entry.annotations,
                readingMode = readingMode,
                bitmap = cached
            )

            if (pendingSelectPageId == entry.id && pendingSelectAnnotationId != null) {
                pageView.selectAnnotation(pendingSelectAnnotationId)
                pendingSelectPageId = -1L
                pendingSelectAnnotationId = null
            }

            val needsRender = boundOriginalIndex != entry.originalIndex ||
                boundRenderWidth < targetBaseWidth - 64 ||
                cached == null

            if (needsRender) {
                boundOriginalIndex = entry.originalIndex
                boundRenderWidth = targetBaseWidth
                renderJob?.cancel()
                renderJob = scope.launch {
                    val bmp = renderer.renderPage(entry.originalIndex, targetBaseWidth)
                    if (bmp != null && bindingAdapterPosition != RecyclerView.NO_POSITION) {
                        val current = currentList.getOrNull(bindingAdapterPosition)
                        if (current?.originalIndex == entry.originalIndex) {
                            pageView.setBitmap(bmp)
                        }
                    }
                }
            }
        }

        fun cancelRender() {
            renderJob?.cancel()
            renderJob = null
            boundOriginalIndex = -1
            boundRenderWidth = -1
            binding.pdfPageView.setBitmap(null)
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<PageEntry>() {
            override fun areItemsTheSame(oldItem: PageEntry, newItem: PageEntry): Boolean =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: PageEntry, newItem: PageEntry): Boolean =
                oldItem == newItem
        }
    }
}
