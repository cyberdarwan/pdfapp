package com.quickpdf.viewer

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.quickpdf.viewer.data.RecentFilesStore
import com.quickpdf.viewer.databinding.ActivityMainBinding
import com.quickpdf.viewer.pdf.InternalLaunchRegistry
import com.quickpdf.viewer.pdf.PdfFileUtils
import com.quickpdf.viewer.ui.RecentFilesAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var recentStore: RecentFilesStore
    private lateinit var adapter: RecentFilesAdapter

    private val openPdfLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            // Least privilege: request read-only access since saves write to a user-chosen document.
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
            }
            launchViewer(uri, startPage = 0, fromRecents = false)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootMain) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        binding.btnOpenPdf.filterTouchesWhenObscured = true
        recentStore = RecentFilesStore(this)
        lifecycleScope.launch(Dispatchers.IO) {
            PdfFileUtils.cleanupOldCache(applicationContext)
        }

        adapter = RecentFilesAdapter(
            onClick = { item ->
                launchViewer(Uri.parse(item.uriString), startPage = item.lastPage, fromRecents = true)
            },
            onRemove = { item ->
                recentStore.remove(item.uriString)
                refreshRecents()
            }
        )

        binding.rvRecents.layoutManager = LinearLayoutManager(this)
        binding.rvRecents.adapter = adapter

        binding.btnOpenPdf.setOnClickListener {
            openPdfLauncher.launch(arrayOf("application/pdf"))
        }

        binding.btnClearRecents.setOnClickListener {
            recentStore.clear()
            refreshRecents()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshRecents()
    }

    private fun refreshRecents() {
        val items = recentStore.load()
        adapter.submitList(items)
        val hasItems = items.isNotEmpty()
        binding.layoutRecentHeader.visibility = if (hasItems) View.VISIBLE else View.GONE
        binding.rvRecents.visibility = if (hasItems) View.VISIBLE else View.GONE
        binding.layoutEmpty.visibility = if (hasItems) View.GONE else View.VISIBLE
    }

    private fun launchViewer(uri: Uri, startPage: Int, fromRecents: Boolean) {
        val token = InternalLaunchRegistry.issue(uri.toString(), startPage, fromRecents)
        val intent = Intent(this, ViewerActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = uri
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(ViewerActivity.EXTRA_LAUNCH_TOKEN, token)
        }
        startActivity(intent)
    }
}
