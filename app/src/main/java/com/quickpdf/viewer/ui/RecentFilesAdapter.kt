package com.quickpdf.viewer.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.quickpdf.viewer.databinding.ItemRecentPdfBinding
import com.quickpdf.viewer.model.RecentPdf
import com.quickpdf.viewer.pdf.PdfFileUtils

class RecentFilesAdapter(
    private val onClick: (RecentPdf) -> Unit,
    private val onRemove: (RecentPdf) -> Unit
) : ListAdapter<RecentPdf, RecentFilesAdapter.ViewHolder>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemRecentPdfBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(private val binding: ItemRecentPdfBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: RecentPdf) {
            binding.tvFileName.text = item.name
            val parts = ArrayList<String>(3)
            if (item.pageCount > 0) {
                parts.add(if (item.pageCount == 1) "1 page" else "${item.pageCount} pages")
            }
            val sizeStr = PdfFileUtils.formatFileSize(item.sizeBytes)
            if (sizeStr.isNotEmpty()) parts.add(sizeStr)
            val dateStr = PdfFileUtils.formatDate(item.lastOpenedMs)
            if (dateStr.isNotEmpty()) parts.add(dateStr)
            binding.tvFileMeta.text = parts.joinToString(" • ")

            binding.root.setOnClickListener { onClick(item) }
            binding.btnRemove.setOnClickListener { onRemove(item) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<RecentPdf>() {
            override fun areItemsTheSame(oldItem: RecentPdf, newItem: RecentPdf): Boolean =
                oldItem.uriString == newItem.uriString

            override fun areContentsTheSame(oldItem: RecentPdf, newItem: RecentPdf): Boolean =
                oldItem == newItem
        }
    }
}
