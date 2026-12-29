package com.startline.app.domain

import com.startline.app.data.GeoPoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

/** Ключ растровой тайл-карты OpenStreetMap (z/x/y). */
data class MapTileKey(val z: Int, val x: Int, val y: Int)

/**
 * Чистая математика Web Mercator для простого предпросмотра маршрута на тайлах OSM:
 * проекция координат, выбор масштаба под границы трека, список тайлов и упрощение точек.
 */
object MapMath {

    const val TILE_SIZE = 256.0
    private const val MAX_LAT = 85.05112878

    fun worldSize(zoom: Int): Double = TILE_SIZE * (1 shl zoom)

    fun lonToX(lon: Double, zoom: Int): Double =
        (lon.coerceIn(-180.0, 180.0) + 180.0) / 360.0 * worldSize(zoom)

    fun latToY(lat: Double, zoom: Int): Double {
        val clamped = lat.coerceIn(-MAX_LAT, MAX_LAT)
        val rad = Math.toRadians(clamped)
        val merc = ln(tan(rad) + 1.0 / cos(rad))
        return (1.0 - merc / PI) / 2.0 * worldSize(zoom)
    }

    /** Координаты точки в пикселях мировой карты на данном zoom. */
    fun project(point: GeoPoint, zoom: Int): Pair<Double, Double> =
        lonToX(point.lon, zoom) to latToY(point.lat, zoom)

    /** Центр ограничивающего прямоугольника трека в пикселях мировой карты. */
    fun center(points: List<GeoPoint>, zoom: Int): Pair<Double, Double> {
        if (points.isEmpty()) return 0.0 to 0.0
        var minX = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE
        var minY = Double.MAX_VALUE
        var maxY = -Double.MAX_VALUE
        for (p in points) {
            val (x, y) = project(p, zoom)
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
        return (minX + maxX) / 2.0 to (minY + maxY) / 2.0
    }

    /** Подбирает максимальный zoom, при котором весь трек помещается в область с отступами. */
    fun chooseZoom(
        points: List<GeoPoint>,
        viewWidthPx: Float,
        viewHeightPx: Float,
        paddingFraction: Double = 0.12,
        minZoom: Int = 3,
        maxZoom: Int = 18,
    ): Int {
        if (points.size < 2 || viewWidthPx <= 0f || viewHeightPx <= 0f) return 15
        var minLat = Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        var minLon = Double.MAX_VALUE
        var maxLon = -Double.MAX_VALUE
        for (p in points) {
            if (p.lat < minLat) minLat = p.lat
            if (p.lat > maxLat) maxLat = p.lat
            if (p.lon < minLon) minLon = p.lon
            if (p.lon > maxLon) maxLon = p.lon
        }
        val availW = viewWidthPx * (1.0 - 2.0 * paddingFraction)
        val availH = viewHeightPx * (1.0 - 2.0 * paddingFraction)
        for (z in maxZoom downTo minZoom) {
            val x1 = lonToX(minLon, z)
            val x2 = lonToX(maxLon, z)
            val y1 = latToY(maxLat, z)
            val y2 = latToY(minLat, z)
            if (abs(x2 - x1) <= availW && abs(y2 - y1) <= availH) return z
        }
        return minZoom
    }

    /** Тайлы, покрывающие прямоугольник предпросмотра вокруг центра. */
    fun tilesFor(
        zoom: Int,
        centerX: Double,
        centerY: Double,
        widthPx: Float,
        heightPx: Float,
        tileSize: Double = TILE_SIZE,
    ): List<MapTileKey> {
        if (widthPx <= 0f || heightPx <= 0f || zoom !in 0..22) return emptyList()
        val left = centerX - widthPx / 2.0
        val right = centerX + widthPx / 2.0
        val top = centerY - heightPx / 2.0
        val bottom = centerY + heightPx / 2.0
        val minX = floor(left / tileSize).toInt()
        val maxX = floor((right - 1e-6) / tileSize).toInt()
        val minY = floor(top / tileSize).toInt()
        val maxY = floor((bottom - 1e-6) / tileSize).toInt()
        val n = 1 shl zoom
        val out = ArrayList<MapTileKey>()
        for (y in minY..maxY) {
            if (y !in 0 until n) continue
            for (x in minX..maxX) {
                val wrappedX = ((x % n) + n) % n
                out.add(MapTileKey(zoom, wrappedX, y))
            }
        }
        return out
    }

    /** Экранные координаты точки внутри прямоугольника предпросмотра. */
    fun screenPoint(
        point: GeoPoint,
        zoom: Int,
        centerX: Double,
        centerY: Double,
        widthPx: Float,
        heightPx: Float,
    ): Pair<Float, Float> {
        val (wx, wy) = project(point, zoom)
        return (wx - centerX + widthPx / 2.0).toFloat() to (wy - centerY + heightPx / 2.0).toFloat()
    }

    /** Прореживает длинный GPS-трек для быстрой отрисовки, сохраняя первую и последнюю точки. */
    fun simplify(points: List<GeoPoint>, maxPoints: Int = 700): List<GeoPoint> {
        if (points.size <= maxPoints || maxPoints < 2) return points
        val step = ceil(points.size.toDouble() / maxPoints).toInt().coerceAtLeast(1)
        val out = ArrayList<GeoPoint>(maxPoints + 1)
        var i = 0
        while (i < points.size) {
            out.add(points[i])
            i += step
        }
        if (out.lastOrNull() != points.last()) out.add(points.last())
        return out
    }
}
