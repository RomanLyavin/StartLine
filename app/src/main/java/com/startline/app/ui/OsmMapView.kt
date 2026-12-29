package com.startline.app.ui

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.startline.app.data.GeoPoint
import com.startline.app.data.Network
import com.startline.app.domain.MapMath
import com.startline.app.domain.MapTileKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

/**
 * Простой статический предпросмотр GPS-трека на тайлах OpenStreetMap.
 * Тайлы грузятся по HTTPS с User-Agent приложения и кэшируются на диске;
 * подпись «© OpenStreetMap contributors» показывается в карточке рядом.
 */
@Composable
fun OsmMapView(
    points: List<GeoPoint>,
    modifier: Modifier = Modifier,
    routeColor: Color = Lime,
) {
    val context = LocalContext.current
    val simplified = remember(points) { MapMath.simplify(points) }

    BoxWithConstraints(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Surface2),
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        if (widthPx <= 0f || heightPx <= 0f || simplified.size < 2) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Нет GPS-трека", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            return@BoxWithConstraints
        }

        val zoom = remember(simplified, widthPx, heightPx) {
            MapMath.chooseZoom(simplified, widthPx, heightPx)
        }
        val center = remember(simplified, zoom) { MapMath.center(simplified, zoom) }
        val tiles = remember(zoom, center.first, center.second, widthPx, heightPx) {
            MapMath.tilesFor(zoom, center.first, center.second, widthPx, heightPx)
        }
        var images by remember { mutableStateOf<Map<MapTileKey, ImageBitmap>>(emptyMap()) }
        var loading by remember { mutableStateOf(true) }

        LaunchedEffect(tiles) {
            loading = true
            val loaded = withContext(Dispatchers.IO) {
                tiles.mapNotNull { key ->
                    OsmTileCache.load(context, key)?.let { key to it }
                }.toMap()
            }
            images = loaded
            loading = false
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            // Тайлы подложки
            for (key in tiles) {
                val x = (key.x * MapMath.TILE_SIZE - center.first + widthPx / 2.0).toFloat()
                val y = (key.y * MapMath.TILE_SIZE - center.second + heightPx / 2.0).toFloat()
                val image = images[key]
                if (image != null) {
                    drawImage(image, topLeft = Offset(x, y))
                } else {
                    drawRect(
                        color = Surface3,
                        topLeft = Offset(x, y),
                        size = Size(MapMath.TILE_SIZE.toFloat(), MapMath.TILE_SIZE.toFloat()),
                    )
                }
            }

            // Маршрут
            val screen = simplified.map { p ->
                MapMath.screenPoint(p, zoom, center.first, center.second, widthPx, heightPx)
            }
            val path = Path()
            screen.forEachIndexed { index, (x, y) ->
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(
                path = path,
                color = Color.Black.copy(alpha = 0.45f),
                style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            drawPath(
                path = path,
                color = routeColor,
                style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            val start = screen.first()
            val finish = screen.last()
            drawCircle(color = Bg, radius = 5.5.dp.toPx(), center = Offset(start.first, start.second))
            drawCircle(color = Lime, radius = 4.dp.toPx(), center = Offset(start.first, start.second))
            drawCircle(color = Bg, radius = 5.5.dp.toPx(), center = Offset(finish.first, finish.second))
            drawCircle(color = Orange, radius = 4.dp.toPx(), center = Offset(finish.first, finish.second))
        }

        if (loading) {
            Surface(
                shape = RoundedCornerShape(50),
                color = Bg.copy(alpha = 0.75f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
            ) {
                Text(
                    "карта…",
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextPrimary,
                )
            }
        }
    }
}

/** Небольшой дисковый+памятный кэш тайлов OSM (без сторонних библиотек). */
private object OsmTileCache {
    private const val USER_AGENT =
        "StartLine/1.0.11 (Android; https://github.com/RomanLyavin/StartLine)"

    private val memory = object : LinkedHashMap<MapTileKey, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<MapTileKey, ImageBitmap>?): Boolean =
            size > 64
    }
    private val lock = Any()

    fun load(context: Context, key: MapTileKey): ImageBitmap? {
        synchronized(lock) {
            memory[key]?.let { return it }
        }
        return runCatching {
            val dir = File(context.cacheDir, "osm_tiles/${key.z}").apply { mkdirs() }
            val file = File(dir, "${key.x}_${key.y}.png")
            val bytes = if (file.exists() && file.length() > 0L) {
                file.readBytes()
            } else {
                download(key)?.also { data -> runCatching { file.writeBytes(data) } }
            }
            if (bytes == null || bytes.isEmpty()) return@runCatching null
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching null
            @Suppress("DEPRECATION")
            val image = bitmap.asImageBitmap()
            synchronized(lock) { memory[key] = image }
            image
        }.getOrNull()
    }

    private fun download(key: MapTileKey): ByteArray? = runCatching {
        val request = Request.Builder()
            .url("https://tile.openstreetmap.org/${key.z}/${key.x}/${key.y}.png")
            .header("User-Agent", USER_AGENT)
            .header("Accept", "image/png,image/*;q=0.8")
            .build()
        Network.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) null else response.body?.bytes()
        }
    }.getOrNull()
}
