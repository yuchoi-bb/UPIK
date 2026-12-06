package com.yuchoi.upik.data.strava

import android.content.Context
import com.yuchoi.upik.core.crop.CropAspect
import com.yuchoi.upik.core.strava.StickerColor
import com.yuchoi.upik.core.strava.StravaStickerKind
import com.yuchoi.upik.editor.StickerTransform
import com.yuchoi.upik.editor.StravaTemplate
import com.yuchoi.upik.editor.TemplateItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** User-made Strava sticker templates, stored as JSON in app-private storage (layout only). */
class TemplateRepository(context: Context) {

    private val file = File(context.filesDir, "strava_templates.json")
    private val prefs = context.getSharedPreferences("strava_templates", Context.MODE_PRIVATE)

    /**
     * Template picked last time, pre-selected the next time stickers are made.
     * [MANUAL] = stickers picked by hand; null = never chosen.
     */
    var lastUsedId: String?
        get() = prefs.getString(KEY_LAST_USED, null)
        set(value) {
            prefs.edit().apply { if (value == null) remove(KEY_LAST_USED) else putString(KEY_LAST_USED, value) }.apply()
        }

    @Synchronized
    fun list(): List<StravaTemplate> =
        if (file.isFile) runCatching { templatesFromJson(file.readText()) }.getOrDefault(emptyList()) else emptyList()

    @Synchronized
    fun save(template: StravaTemplate) {
        val others = list().filterNot { it.id == template.id }
        file.writeText(templatesToJson(others + template))
    }

    @Synchronized
    fun delete(id: String) {
        file.writeText(templatesToJson(list().filterNot { it.id == id }))
        if (lastUsedId == id) lastUsedId = null
    }

    companion object {
        const val MANUAL = "manual"
        private const val KEY_LAST_USED = "last_used"
    }
}

internal fun templatesToJson(templates: List<StravaTemplate>): String {
    val array = JSONArray()
    for (t in templates) {
        val items = JSONArray()
        for (item in t.items) {
            val entry = JSONObject()
            item.kind?.let { entry.put("kind", it.name) }
            item.assetPath?.let { entry.put("asset", it) }
            items.put(
                entry
                    .put("cx", item.transform.cx.toDouble())
                    .put("cy", item.transform.cy.toDouble())
                    .put("width", item.transform.widthFrac.toDouble())
                    .put("rotation", item.transform.rotation.toDouble())
                    .put("flipped", item.transform.flipped),
            )
            // Stretched graphs keep their shape.
            item.transform.aspect?.let { entry.put("aspect", it.toDouble()) }
        }
        val o = JSONObject()
            .put("id", t.id)
            .put("name", t.name)
            .put("color", t.color.name)
            .put("items", items)
        t.cropAspect?.let { o.put("crop", it.name) }
        array.put(o)
    }
    return array.toString()
}

internal fun templatesFromJson(json: String): List<StravaTemplate> {
    val array = JSONArray(json)
    val out = ArrayList<StravaTemplate>()
    for (i in 0 until array.length()) {
        val o = array.optJSONObject(i) ?: continue
        val itemsJson = o.optJSONArray("items") ?: continue
        val items = ArrayList<TemplateItem>()
        for (j in 0 until itemsJson.length()) {
            val entry = itemsJson.optJSONObject(j) ?: continue
            val kind = enumOrNull<StravaStickerKind>(entry.optString("kind"))
            val asset = entry.optString("asset").takeIf { it.isNotEmpty() }
            // Unknown kinds (from a newer version) and empty entries are skipped.
            if (kind == null && asset == null) continue
            items += TemplateItem(
                kind = kind,
                assetPath = if (kind == null) asset else null,
                transform = StickerTransform(
                    cx = entry.optDouble("cx", 0.5).toFloat(),
                    cy = entry.optDouble("cy", 0.5).toFloat(),
                    widthFrac = entry.optDouble("width", 0.35).toFloat(),
                    rotation = entry.optDouble("rotation", 0.0).toFloat(),
                    flipped = entry.optBoolean("flipped"),
                    aspect = if (entry.has("aspect")) entry.optDouble("aspect").toFloat().takeIf { it > 0f } else null,
                ),
            )
        }
        if (items.isEmpty()) continue
        out += StravaTemplate(
            id = o.optString("id"),
            name = o.optString("name").ifBlank { "내 템플릿" },
            color = enumOrNull<StickerColor>(o.optString("color")) ?: StickerColor.WHITE,
            items = items,
            cropAspect = if (o.has("crop")) enumOrNull<CropAspect>(o.optString("crop")) else null,
        )
    }
    return out
}

private inline fun <reified T : Enum<T>> enumOrNull(name: String): T? =
    enumValues<T>().firstOrNull { it.name == name }
