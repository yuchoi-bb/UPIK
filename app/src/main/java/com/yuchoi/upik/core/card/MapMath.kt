package com.yuchoi.upik.core.card

import com.yuchoi.upik.core.strava.LatLng
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan

/** One web map tile (256 px at its zoom, "slippy map" numbering). */
data class TileKey(val z: Int, val x: Int, val y: Int)

/**
 * Where the map sits on a card: page pixel = world pixel at [zoom] − ([originX], [originY]).
 * [zoom] may be fractional; tiles of the integer [tileZoom] below it are scaled up (×1–2).
 */
data class MapView(val zoom: Double, val originX: Double, val originY: Double) {
    val tileZoom: Int get() = floor(zoom).toInt()

    fun x(p: LatLng): Float = (MapMath.worldX(p.lng, zoom) - originX).toFloat()
    fun y(p: LatLng): Float = (MapMath.worldY(p.lat, zoom) - originY).toFloat()
}

/** Web Mercator maths for the map card (pure Kotlin, unit-tested). */
object MapMath {

    const val TILE = 256.0
    const val MAX_LAT = 85.05112878
    const val MAX_ZOOM = 16.0

    private fun scale(z: Double) = TILE * 2.0.pow(z)

    fun worldX(lng: Double, z: Double): Double = (lng + 180.0) / 360.0 * scale(z)

    fun worldY(lat: Double, z: Double): Double {
        val r = Math.toRadians(lat.coerceIn(-MAX_LAT, MAX_LAT))
        return (1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 * scale(z)
    }

    /**
     * Fits [points] into the frame ([left], [top], [width] × [height]) of the page, centred,
     * as big as possible up to [maxZoom].
     */
    fun fit(points: List<LatLng>, left: Double, top: Double, width: Double, height: Double, maxZoom: Double = MAX_ZOOM): MapView? {
        if (points.isEmpty() || width <= 0 || height <= 0) return null
        var x0 = Double.MAX_VALUE
        var x1 = -Double.MAX_VALUE
        var y0 = Double.MAX_VALUE
        var y1 = -Double.MAX_VALUE
        for (p in points) {
            val x = worldX(p.lng, 0.0)
            val y = worldY(p.lat, 0.0)
            x0 = min(x0, x); x1 = max(x1, x)
            y0 = min(y0, y); y1 = max(y1, y)
        }
        val dx = x1 - x0
        val dy = y1 - y0
        val zx = if (dx > 1e-12) log2(width / dx) else maxZoom
        val zy = if (dy > 1e-12) log2(height / dy) else maxZoom
        val z = min(min(zx, zy), maxZoom).coerceAtLeast(0.0)
        val s = 2.0.pow(z)
        val cx = (x0 + x1) / 2 * s
        val cy = (y0 + y1) / 2 * s
        return MapView(z, cx - (left + width / 2), cy - (top + height / 2))
    }

    /** Tiles at [MapView.tileZoom] covering a [width] × [height] page (x wraps around). */
    fun tiles(view: MapView, width: Int, height: Int): List<TileKey> {
        val z = view.tileZoom
        val k = 2.0.pow(view.zoom - z) // world px at tile zoom → page px
        val n = 1 shl z
        val tx0 = floor(view.originX / (TILE * k)).toInt()
        val tx1 = floor((view.originX + width) / (TILE * k)).toInt()
        val ty0 = max(0, floor(view.originY / (TILE * k)).toInt())
        val ty1 = min(n - 1, floor((view.originY + height) / (TILE * k)).toInt())
        val out = ArrayList<TileKey>()
        for (ty in ty0..ty1) for (tx in tx0..tx1) out += TileKey(z, Math.floorMod(tx, n), ty)
        return out
    }

    /** Page rectangle (left, top, size) of the tile at column [tx] / row [ty] of [view]'s tile zoom. */
    fun tileRect(view: MapView, tx: Int, ty: Int): DoubleArray {
        val k = 2.0.pow(view.zoom - view.tileZoom)
        val size = TILE * k
        return doubleArrayOf(tx * size - view.originX, ty * size - view.originY, size)
    }

    /** Unwrapped tile columns/rows to draw (pairs of column, row), matching [tiles]. */
    fun tileGrid(view: MapView, width: Int, height: Int): List<Pair<Int, Int>> {
        val z = view.tileZoom
        val k = 2.0.pow(view.zoom - z)
        val n = 1 shl z
        val tx0 = floor(view.originX / (TILE * k)).toInt()
        val tx1 = floor((view.originX + width) / (TILE * k)).toInt()
        val ty0 = max(0, floor(view.originY / (TILE * k)).toInt())
        val ty1 = min(n - 1, floor((view.originY + height) / (TILE * k)).toInt())
        val out = ArrayList<Pair<Int, Int>>()
        for (ty in ty0..ty1) for (tx in tx0..tx1) out += tx to ty
        return out
    }
}
