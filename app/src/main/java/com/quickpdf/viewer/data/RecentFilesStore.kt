package com.quickpdf.viewer.data

import android.content.Context
import com.quickpdf.viewer.model.RecentPdf
import org.json.JSONArray
import org.json.JSONObject

class RecentFilesStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): List<RecentPdf> {
        val raw = prefs.getString(KEY_ITEMS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        RecentPdf(
                            uriString = obj.getString("uri"),
                            name = obj.optString("name", "Document.pdf"),
                            sizeBytes = obj.optLong("size", -1L),
                            pageCount = obj.optInt("pages", 0),
                            lastOpenedMs = obj.optLong("opened", 0L),
                            lastPage = obj.optInt("lastPage", 0)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun upsert(item: RecentPdf) {
        val existing = load().toMutableList()
        existing.removeAll { it.uriString == item.uriString }
        existing.add(0, item)
        save(existing.take(MAX_ITEMS))
    }

    fun updateLastPage(uriString: String, pageIndex: Int) {
        val existing = load().toMutableList()
        val idx = existing.indexOfFirst { it.uriString == uriString }
        if (idx >= 0) {
            existing[idx] = existing[idx].copy(lastPage = pageIndex.coerceAtLeast(0))
            save(existing)
        }
    }

    fun remove(uriString: String) {
        save(load().filterNot { it.uriString == uriString })
    }

    fun clear() {
        prefs.edit().remove(KEY_ITEMS).apply()
    }

    private fun save(items: List<RecentPdf>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject()
                    .put("uri", item.uriString)
                    .put("name", item.name)
                    .put("size", item.sizeBytes)
                    .put("pages", item.pageCount)
                    .put("opened", item.lastOpenedMs)
                    .put("lastPage", item.lastPage)
            )
        }
        prefs.edit().putString(KEY_ITEMS, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "quickpdf_recents"
        private const val KEY_ITEMS = "items_v1"
        private const val MAX_ITEMS = 20
    }
}
