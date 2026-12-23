package com.quickpdf.viewer.ui

import android.content.Context
import android.view.LayoutInflater
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.quickpdf.viewer.R
import com.quickpdf.viewer.databinding.SheetOrganizePagesBinding
import com.quickpdf.viewer.model.PageEntry
import com.quickpdf.viewer.pdf.PdfPageRenderer
import kotlinx.coroutines.CoroutineScope

class PageOrganizerSheet(
    context: Context,
    renderer: PdfPageRenderer,
    scope: CoroutineScope,
    initialPages: List<PageEntry>,
    onJumpToPage: (Int) -> Unit,
    onRotatePage: (Int) -> List<PageEntry>,
    onMovePage: (Int, Int) -> List<PageEntry>,
    onDeletePage: (Int) -> List<PageEntry>
) {
    private val dialog = BottomSheetDialog(context)
    private val binding = SheetOrganizePagesBinding.inflate(LayoutInflater.from(context))
    private lateinit var adapter: PageOrganizerAdapter

    init {
        dialog.setContentView(binding.root)
        adapter = PageOrganizerAdapter(
            renderer = renderer,
            scope = scope,
            onJump = { pos ->
                onJumpToPage(pos)
                dialog.dismiss()
            },
            onRotate = { pos ->
                val updated = onRotatePage(pos)
                refresh(updated)
            },
            onMoveLeft = { pos ->
                val updated = onMovePage(pos, pos - 1)
                refresh(updated)
            },
            onMoveRight = { pos ->
                val updated = onMovePage(pos, pos + 1)
                refresh(updated)
            },
            onDelete = { pos ->
                val updated = onDeletePage(pos)
                refresh(updated)
            }
        )

        binding.rvThumbs.layoutManager = GridLayoutManager(context, 2)
        binding.rvThumbs.adapter = adapter
        binding.btnCloseSheet.setOnClickListener { dialog.dismiss() }
        refresh(initialPages)

        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
    }

    private fun refresh(pages: List<PageEntry>) {
        binding.tvSheetTitle.text = "${dialog.context.getString(R.string.organize_pages)} (${pages.size})"
        adapter.submit(pages)
    }

    fun show() = dialog.show()
}
