package com.quickpdf.viewer.data

import android.content.Context
import com.quickpdf.viewer.model.NormPoint
import org.json.JSONArray

class SignatureStore(context: Context) {

    data class SavedSignature(
        val strokes: List<List<NormPoint>>,
        val aspectRatio: Float
    )

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun hasSaved(): Boolean = !prefs.getString(KEY_STROKES, null).isNullOrEmpty()

    fun save(strokes: List<List<NormPoint>>, aspectRatio: Float) {
        val outer = JSONArray()
        strokes.forEach { stroke ->
            val inner = JSONArray()
            stroke.forEach { pt ->
                inner.put(pt.x.toDouble())
                inner.put(pt.y.toDouble())
            }
            outer.put(inner)
        }
        prefs.edit()
            .putString(KEY_STROKES, outer.toString())
            .putFloat(KEY_ASPECT, aspectRatio.coerceIn(0.6f, 6f))
            .apply()
    }

    fun load(): SavedSignature? {
        val raw = prefs.getString(KEY_STROKES, null) ?: return null
        return try {
            val outer = JSONArray(raw)
            val result = ArrayList<List<NormPoint>>(outer.length())
            for (i in 0 until outer.length()) {
                val inner = outer.getJSONArray(i)
                val pts = ArrayList<NormPoint>(inner.length() / 2)
                var j = 0
                while (j + 1 < inner.length()) {
                    pts.add(NormPoint(inner.getDouble(j).toFloat(), inner.getDouble(j + 1).toFloat()))
                    j += 2
                }
                if (pts.isNotEmpty()) result.add(pts)
            }
            val strokes = result.takeIf { it.isNotEmpty() } ?: return null
            val aspect = prefs.getFloat(KEY_ASPECT, DEFAULT_ASPECT).coerceIn(0.6f, 6f)
            SavedSignature(strokes, aspect)
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val PREFS_NAME = "quickpdf_signature"
        private const val KEY_STROKES = "saved_strokes_v1"
        private const val KEY_ASPECT = "saved_aspect_v1"
        private const val DEFAULT_ASPECT = 2.6f
    }
}
