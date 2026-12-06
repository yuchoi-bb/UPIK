package com.yuchoi.upik.data.strava

import com.yuchoi.upik.core.crop.CropAspect
import com.yuchoi.upik.core.strava.StickerColor
import com.yuchoi.upik.core.strava.StravaStickerKind
import com.yuchoi.upik.editor.StickerTransform
import com.yuchoi.upik.editor.StravaTemplate
import com.yuchoi.upik.editor.StravaTemplates
import com.yuchoi.upik.editor.TemplateItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateJsonTest {

    @Test
    fun roundTrip() {
        val t = StravaTemplate(
            id = "user:1",
            name = "주말 러닝",
            color = StickerColor.BLACK,
            items = listOf(
                TemplateItem(StravaStickerKind.ROUTE, StickerTransform(0.7f, 0.2f, 0.3f, 12f, true)),
                TemplateItem(StravaStickerKind.COMBINED, StickerTransform(0.5f, 0.7f, 0.8f, aspect = 0.6f)),
                TemplateItem(null, StickerTransform(0.5f, 0.05f, 0.2f), assetPath = "/data/stickers/logo.png"),
            ),
            cropAspect = CropAspect.FEED_4_5,
        )
        val back = templatesFromJson(templatesToJson(listOf(t, StravaTemplates.builtIns.last())))
        assertEquals(2, back.size)
        val r = back[0]
        assertEquals("주말 러닝", r.name)
        assertEquals(StickerColor.BLACK, r.color)
        assertEquals(CropAspect.FEED_4_5, r.cropAspect)
        assertEquals(StravaStickerKind.ROUTE, r.items[0].kind)
        assertEquals(12f, r.items[0].transform.rotation, 1e-6f)
        assertTrue(r.items[0].transform.flipped)
        assertEquals(0.8f, r.items[1].transform.widthFrac, 1e-6f)
        assertEquals(0.6f, r.items[1].transform.aspect!!, 1e-6f)
        assertEquals(null, r.items[0].transform.aspect)
        assertEquals(null, r.items[2].kind)
        assertEquals("/data/stickers/logo.png", r.items[2].assetPath)
        assertEquals(listOf(StravaStickerKind.ROUTE, StravaStickerKind.COMBINED), r.kinds)
        assertEquals(null, back[1].cropAspect)
    }

    @Test
    fun skipsUnknownKindsAndBrokenEntries() {
        val json = """[{"id":"user:2","name":"x","color":"PURPLE","items":[{"kind":"NOPE"},{"kind":"STATS","cx":0.5,"cy":0.9,"width":0.8}]},{"broken":true}]"""
        val list = templatesFromJson(json)
        assertEquals(1, list.size)
        assertEquals(StickerColor.WHITE, list[0].color)
        assertEquals(listOf(StravaStickerKind.STATS), list[0].kinds)
    }
}
