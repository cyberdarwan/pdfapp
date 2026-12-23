package com.quickpdf.viewer.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.quickpdf.viewer.R
import com.quickpdf.viewer.databinding.ItemPageThumbBinding
import com.quickpdf.viewer.model.PageEntry
import com.quickpdf.viewer.pdf.PdfPageRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class PageOrganizerAdapter(
    private val renderer: PdfPageRenderer,
    private val scope: CoroutineScope,
    private val onJump: (Int) -> Unit,
    private val onRotate: (Int) -> Unit,
    private val onMoveLeft: (Int) -> Unit,
    private val onMoveRight: (Int) -> Unit,
    private val onDelete: (Int) -> Unit
) : RecyclerView.Adapter<PageOrganizerAdapter.ThumbViewHolder>() {

    private var items: List<PageEntry> = emptyList()

    fun submit(newItems: List<PageEntry>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ThumbViewHolder {
        val binding = ItemPageThumbBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ThumbViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ThumbViewHolder, position: Int) {
        holder.bind(items[position], position, items.size)
    }

    override fun onViewRecycled(holder: ThumbViewHolder) {
        holder.cancel()
        super.onViewRecycled(holder)
    }

    inner class ThumbViewHolder(private val binding: ItemPageThumbBinding) :
        RecyclerView.ViewHolder(binding.root) {

        private var job: Job? = null

        fun bind(entry: PageEntry, position: Int, total: Int) {
            binding.tvPageNum.text = binding.root.context.getString(R.string.page_label, position + 1)
            binding.ivThumb.setImageBitmap(null)
            binding.ivThumb.rotation = entry.extraRotationDeg.toFloat()

            job?.cancel()
            job = scope.launch {
                val bmp = renderer.renderPage(entry.originalIndex, 280)
                if (bmp != null && bindingAdapterPosition == position) {
                    binding.ivThumb.setImageBitmap(bmp)
                }
            }

            binding.btnMoveLeft.isEnabled = position > 0
            binding.btnMoveLeft.alpha = if (position > 0) 1f else 0.3f
            binding.btnMoveRight.isEnabled = position < total - 1
            binding.btnMoveRight.alpha = if (position < total - 1) 1f else 0.3f
            binding.btnDelete.isEnabled = total > 1
            binding.btnDelete.alpha = if (total > 1) 1f else 0.3f

            binding.ivThumb.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onJump(pos)
            }
            binding.btnRotate.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onRotate(pos)
            }
            binding.btnMoveLeft.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos > 0) onMoveLeft(pos)
            }
            binding.btnMoveRight.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos in 0 until items.lastIndex) onMoveRight(pos)
            }
            binding.btnDelete.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onDelete(pos)
            }
        }

        fun cancel() {
            job?.cancel()
            job = null
        }
    }
}
