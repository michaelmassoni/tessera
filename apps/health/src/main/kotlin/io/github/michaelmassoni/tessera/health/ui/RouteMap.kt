package io.github.michaelmassoni.tessera.health.ui

import android.content.Context
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.RoutePoint
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The workout's map (docs/health.md, Routes): OpenStreetMap through OpenFreeMap's vector tiles,
 * drawn by MapLibre in the theme's colours, with the route in the primary colour and a dot where you
 * are. It follows the dot until you move the map; then a button brings it back. With [fit] (a past
 * workout) it shows the whole route instead, and the button fits it again.
 */
@Composable
internal fun RouteMap(
    segments: List<List<RoutePoint>>,
    here: RoutePoint?,
    modifier: Modifier = Modifier,
    fit: Boolean = false,
) {
    val description = stringResource(R.string.route_map_description)
    Box(modifier.semantics { contentDescription = description }) {
        var following by rememberSaveable { mutableStateOf(true) }
        if (LocalInspectionMode.current || Build.FINGERPRINT == "robolectric") {
            // Previews and screenshot tests (Robolectric) can't load MapLibre's native code: the route alone.
            RouteSketch(segments, here, Modifier.fillMaxSize())
        } else {
            LiveMap(segments, here, following, fit, onMoved = { following = false }, Modifier.fillMaxSize())
        }
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
        ) {
            Text(
                stringResource(R.string.route_attribution),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        if (!following && (here != null || fit)) {
            FilledTonalIconButton(
                onClick = { following = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
            ) {
                Icon(painterResource(R.drawable.ic_my_location), stringResource(R.string.route_recenter))
            }
        }
    }
}

@Composable
private fun LiveMap(
    segments: List<List<RoutePoint>>,
    here: RoutePoint?,
    following: Boolean,
    fit: Boolean,
    onMoved: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val styleJson = remember(colors) { mapStyle(colors) }
    val mapView = remember { createMapView(context) }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var placed by remember { mutableStateOf(false) }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, mapView) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> mapView.onStart()
                    Lifecycle.Event.ON_RESUME -> mapView.onResume()
                    Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                    Lifecycle.Event.ON_STOP -> mapView.onStop()
                    else -> Unit
                }
            }
        lifecycle.addObserver(observer)
        mapView.getMapAsync { m ->
            m.uiSettings.isLogoEnabled = false
            // Attribution is shown in Compose, readable and in the theme's colours.
            m.uiSettings.isAttributionEnabled = false
            m.uiSettings.isCompassEnabled = false
            m.uiSettings.isRotateGesturesEnabled = false
            m.uiSettings.isTiltGesturesEnabled = false
            m.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) onMoved()
            }
            map = m
        }
        onDispose {
            lifecycle.removeObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
            mapView.onDestroy()
        }
    }

    LaunchedEffect(map, styleJson) {
        val m = map ?: return@LaunchedEffect
        style = null
        m.setStyle(Style.Builder().fromJson(styleJson)) { style = it }
    }
    LaunchedEffect(style, segments, here) {
        val s = style ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>(ROUTE)?.setGeoJson(routeGeoJson(segments))
        s.getSourceAs<GeoJsonSource>(HERE)?.setGeoJson(hereGeoJson(here))
    }
    LaunchedEffect(map, here, following) {
        val m = map ?: return@LaunchedEffect
        if (fit) {
            if (!following) return@LaunchedEffect
            val points = segments.flatten()
            if (points.isEmpty()) return@LaunchedEffect
            // Bounds need the map's size: wait for its first layout.
            while (mapView.width == 0 || mapView.height == 0) kotlinx.coroutines.delay(16)
            val update =
                if (points.size == 1) {
                    CameraUpdateFactory.newLatLngZoom(LatLng(points[0].latitude, points[0].longitude), ZOOM)
                } else {
                    val bounds = LatLngBounds.Builder().includes(points.map { LatLng(it.latitude, it.longitude) }).build()
                    val pad = (FIT_PADDING_DP * mapView.resources.displayMetrics.density).toInt()
                    CameraUpdateFactory.newLatLngBounds(bounds, pad)
                }
            if (placed) m.easeCamera(update, EASE_MS) else m.moveCamera(update)
            placed = true
            return@LaunchedEffect
        }
        val at = here ?: segments.lastOrNull()?.lastOrNull() ?: return@LaunchedEffect
        val target = LatLng(at.latitude, at.longitude)
        if (!placed) {
            m.moveCamera(CameraUpdateFactory.newLatLngZoom(target, ZOOM))
            placed = true
        } else if (following) {
            m.easeCamera(CameraUpdateFactory.newLatLng(target), EASE_MS)
        }
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

private fun createMapView(context: Context): MapView {
    MapLibre.getInstance(context)
    return MapView(context).apply { onCreate(null) }
}

/** What the screenshot tests draw instead of the map: the route scaled to fit, on the surface. */
@Composable
private fun RouteSketch(
    segments: List<List<RoutePoint>>,
    here: RoutePoint?,
    modifier: Modifier = Modifier,
) {
    val background = MaterialTheme.colorScheme.surfaceContainerHigh
    val line = MaterialTheme.colorScheme.primary
    val ring = MaterialTheme.colorScheme.surface
    Canvas(modifier) {
        drawRect(background)
        val all = segments.flatten() + listOfNotNull(here)
        if (all.isEmpty()) return@Canvas
        val minLat = all.minOf { it.latitude }
        val maxLat = all.maxOf { it.latitude }
        val minLon = all.minOf { it.longitude }
        val maxLon = all.maxOf { it.longitude }
        val span = max(max(maxLat - minLat, maxLon - minLon), 1e-4)
        val scale = (minOf(size.width, size.height) - 64.dp.toPx()) / span
        val cx = size.width / 2
        val cy = size.height / 2

        fun at(p: RoutePoint) =
            Offset(
                (cx + (p.longitude - (minLon + maxLon) / 2) * scale).toFloat(),
                (cy - (p.latitude - (minLat + maxLat) / 2) * scale).toFloat(),
            )
        segments.filter { it.size > 1 }.forEach { s ->
            val path = Path()
            s.forEachIndexed { i, p -> at(p).let { o -> if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) } }
            drawPath(path, line, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        here?.let {
            drawCircle(ring, 10.dp.toPx(), at(it))
            drawCircle(line, 7.dp.toPx(), at(it))
        }
    }
}

private const val ROUTE = "route"
private const val HERE = "here"
private const val ZOOM = 16.0
private const val EASE_MS = 600

/** Room around a whole route, so its ends aren't under the attribution or the button. */
private const val FIT_PADDING_DP = 48

internal fun routeGeoJson(segments: List<List<RoutePoint>>): String =
    segments.filter { it.size > 1 }.joinToString(",", """{"type":"MultiLineString","coordinates":[""", "]}") { s ->
        s.joinToString(",", "[", "]") { "[${it.longitude},${it.latitude}]" }
    }

internal fun hereGeoJson(here: RoutePoint?): String =
    if (here == null) {
        """{"type":"FeatureCollection","features":[]}"""
    } else {
        """{"type":"Point","coordinates":[${here.longitude},${here.latitude}]}"""
    }

private fun Color.css(alpha: Float = this.alpha): String =
    "rgba(${(red * 255).roundToInt()},${(green * 255).roundToInt()},${(blue * 255).roundToInt()},$alpha)"

/**
 * A MapLibre style over OpenFreeMap's OpenMapTiles vector tiles, coloured from the theme, so the
 * map follows the wallpaper and dark mode as the rest of the app does. Few labels: street names only.
 */
internal fun mapStyle(c: ColorScheme): String {
    val minorWidth = """["interpolate",["exponential",1.5],["zoom"],13,0.5,18,10]"""
    val majorWidth = """["interpolate",["exponential",1.5],["zoom"],10,1,18,18]"""
    val pathWidth = """["interpolate",["linear"],["zoom"],14,0.5,18,2]"""
    return """
        {
          "version": 8,
          "glyphs": "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
          "sources": {
            "osm": {"type": "vector", "url": "https://tiles.openfreemap.org/planet"},
            "$ROUTE": {"type": "geojson", "data": {"type":"MultiLineString","coordinates":[]}},
            "$HERE": {"type": "geojson", "data": {"type":"FeatureCollection","features":[]}}
          },
          "layers": [
            {"id": "background", "type": "background", "paint": {"background-color": "${c.surfaceContainer.css()}"}},
            {"id": "green", "type": "fill", "source": "osm", "source-layer": "landcover",
             "filter": ["in", ["get", "class"], ["literal", ["grass", "wood"]]],
             "paint": {"fill-color": "${c.tertiaryContainer.css()}", "fill-opacity": 0.45}},
            {"id": "park", "type": "fill", "source": "osm", "source-layer": "park",
             "paint": {"fill-color": "${c.tertiaryContainer.css()}", "fill-opacity": 0.45}},
            {"id": "water", "type": "fill", "source": "osm", "source-layer": "water",
             "paint": {"fill-color": "${c.secondaryContainer.css()}"}},
            {"id": "waterway", "type": "line", "source": "osm", "source-layer": "waterway",
             "paint": {"line-color": "${c.secondaryContainer.css()}", "line-width": $pathWidth}},
            {"id": "building", "type": "fill", "source": "osm", "source-layer": "building", "minzoom": 14,
             "paint": {"fill-color": "${c.surfaceContainerHighest.css()}"}},
            {"id": "path", "type": "line", "source": "osm", "source-layer": "transportation",
             "filter": ["in", ["get", "class"], ["literal", ["path", "track"]]],
             "paint": {"line-color": "${c.outlineVariant.css()}", "line-width": $pathWidth, "line-dasharray": [2, 2]}},
            {"id": "minor", "type": "line", "source": "osm", "source-layer": "transportation",
             "filter": ["in", ["get", "class"], ["literal", ["minor", "service", "tertiary"]]],
             "layout": {"line-cap": "round", "line-join": "round"},
             "paint": {"line-color": "${c.outlineVariant.css()}", "line-width": $minorWidth}},
            {"id": "major", "type": "line", "source": "osm", "source-layer": "transportation",
             "filter": ["in", ["get", "class"], ["literal", ["motorway", "trunk", "primary", "secondary"]]],
             "layout": {"line-cap": "round", "line-join": "round"},
             "paint": {"line-color": "${c.outline.css(0.6f)}", "line-width": $majorWidth}},
            {"id": "street-names", "type": "symbol", "source": "osm", "source-layer": "transportation_name", "minzoom": 15,
             "layout": {"symbol-placement": "line", "text-field": ["get", "name"], "text-font": ["Noto Sans Regular"], "text-size": 12},
             "paint": {"text-color": "${c.onSurfaceVariant.css()}", "text-halo-color": "${c.surfaceContainer.css()}", "text-halo-width": 1.5}},
            {"id": "$ROUTE", "type": "line", "source": "$ROUTE",
             "layout": {"line-cap": "round", "line-join": "round"},
             "paint": {"line-color": "${c.primary.css()}", "line-width": 5}},
            {"id": "$HERE", "type": "circle", "source": "$HERE",
             "paint": {"circle-radius": 7, "circle-color": "${c.primary.css()}", "circle-stroke-width": 3, "circle-stroke-color": "${c.surface.css()}"}}
          ]
        }
        """.trimIndent()
}
