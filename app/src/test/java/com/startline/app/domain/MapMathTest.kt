package com.startline.app.domain

import com.startline.app.data.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MapMathTest {

    @Test
    fun zeroCoordinatesProjectToWorldCenterAtZoomZero() {
        val x = MapMath.lonToX(0.0, 0)
        val y = MapMath.latToY(0.0, 0)
        assertEquals(128.0, x, 1e-6)
        assertEquals(128.0, y, 1e-6)
    }

    @Test
    fun projectionScalesWithZoom() {
        val p = GeoPoint(45.0, 39.0)
        val z10 = MapMath.project(p, 10)
        val z11 = MapMath.project(p, 11)
        assertEquals(z10.first * 2.0, z11.first, 1e-6)
        assertEquals(z10.second * 2.0, z11.second, 1e-6)
        // Широта растёт вверх, значит Y уменьшается.
        val north = MapMath.latToY(46.0, 12)
        val south = MapMath.latToY(44.0, 12)
        assertTrue(north < south)
    }

    @Test
    fun chooseZoomFitsShortAndLongRoutesDifferently() {
        val shortTrack = listOf(
            GeoPoint(45.0090, 38.9700),
            GeoPoint(45.0100, 38.9710),
        )
        val longTrack = listOf(
            GeoPoint(44.60, 40.10),
            GeoPoint(44.75, 40.20),
        )
        val zShort = MapMath.chooseZoom(shortTrack, 900f, 500f)
        val zLong = MapMath.chooseZoom(longTrack, 900f, 500f)
        assertTrue("short track should zoom closer ($zShort vs $zLong)", zShort > zLong)
        assertTrue(zShort in 3..18)
        assertTrue(zLong in 3..18)
    }

    @Test
    fun tilesCoverViewportAndStayInWorldBounds() {
        val zoom = 12
        val center = MapMath.project(GeoPoint(45.0, 39.0), zoom)
        val tiles = MapMath.tilesFor(zoom, center.first, center.second, 900f, 500f)
        assertFalse(tiles.isEmpty())
        val n = 1 shl zoom
        assertTrue(tiles.all { it.z == zoom && it.x in 0 until n && it.y in 0 until n })
        val centerTileX = (center.first / MapMath.TILE_SIZE).toInt()
        val centerTileY = (center.second / MapMath.TILE_SIZE).toInt()
        assertTrue(tiles.any { it.x == centerTileX && it.y == centerTileY })
    }

    @Test
    fun screenPointCentersBoundingBox() {
        val zoom = 15
        val pts = listOf(GeoPoint(45.0, 39.0), GeoPoint(45.01, 39.01))
        val center = MapMath.center(pts, zoom)
        val first = MapMath.screenPoint(pts[0], zoom, center.first, center.second, 600f, 300f)
        val second = MapMath.screenPoint(pts[1], zoom, center.first, center.second, 600f, 300f)
        // Точки симметричны относительно центра области.
        assertTrue(abs((first.first + second.first) / 2f - 300f) < 0.01f)
        assertTrue(abs((first.second + second.second) / 2f - 150f) < 0.01f)
    }

    @Test
    fun simplifyKeepsEndpointsAndLimitsSize() {
        val points = (0 until 5000).map { GeoPoint(45.0 + it * 0.00001, 39.0 + it * 0.00001) }
        val simplified = MapMath.simplify(points, maxPoints = 500)
        assertTrue(simplified.size <= 501)
        assertEquals(points.first(), simplified.first())
        assertEquals(points.last(), simplified.last())
        // Короткий трек не меняется.
        val tiny = points.take(10)
        assertEquals(tiny, MapMath.simplify(tiny, maxPoints = 500))
    }
}
