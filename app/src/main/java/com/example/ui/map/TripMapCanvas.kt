package com.example.ui.map

import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.trips.TripRouteCodec
import com.example.domain.engine.FuelCostEngine
import com.example.domain.model.CompassRotationMode
import com.example.domain.model.FuelStationQuote
import com.example.domain.model.LatLngPoint
import com.example.domain.model.LiveNavigationViewMode
import com.example.domain.model.LiveTripState
import com.example.domain.model.RouteOption
import com.example.domain.model.TripRecord
import com.example.domain.model.UnitConfig
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object CompassMath {
    fun normalizeDegrees(degrees: Float): Float {
        val mod = degrees % 360f
        return if (mod < 0f) mod + 360f else mod
    }

    fun shortestAngleDelta(fromDegrees: Float, toDegrees: Float): Float {
        val from = normalizeDegrees(fromDegrees)
        val to = normalizeDegrees(toDegrees)
        val raw = ((to - from + 540f) % 360f) - 180f
        return if (raw == -180f) 180f else raw
    }

    fun smoothHeadingDegrees(currentDegrees: Float?, targetDegrees: Float, alpha: Float = 0.22f): Float {
        val normTarget = normalizeDegrees(targetDegrees)
        if (currentDegrees == null) return normTarget
        val delta = shortestAngleDelta(currentDegrees, normTarget)
        return normalizeDegrees(currentDegrees + delta * alpha.coerceIn(0.01f, 1.0f))
    }
}

private data class MapRenderSignature(
    val origin: LatLngPoint,
    val destination: LatLngPoint?,
    val currentGps: LatLngPoint?,
    val routeIds: List<String>,
    val selectedRouteId: String?,
    val breadcrumbCount: Int,
    val stationIds: List<String>,
    val inspectedTripId: String?,
    val inspectedPointCount: Int,
    val isDark: Boolean,
    val unitCurrency: String
)

/**
 * Modular Map Canvas backed by OpenStreetMap (osmdroid).
 * Supports North-Up, Gyroscope Auto-Rotation, GPS Course-Up, and zoomed live follow modes.
 */
@Composable
fun TripMapCanvas(
    origin: LatLngPoint,
    destination: LatLngPoint?,
    currentGpsLocation: LatLngPoint?,
    routeOptions: List<RouteOption>,
    selectedRouteId: String?,
    liveTrip: LiveTripState,
    nearbyStations: List<FuelStationQuote>,
    unitConfig: UnitConfig,
    onRouteSelected: (String) -> Unit,
    onStationSelected: (FuelStationQuote) -> Unit,
    recenterTrigger: Int,
    inspectedTrip: TripRecord? = null,
    navViewMode: LiveNavigationViewMode = LiveNavigationViewMode.OVERVIEW,
    compassMode: CompassRotationMode = CompassRotationMode.NORTH_UP,
    gpsBearingDegrees: Float? = null,
    zoomStepTrigger: Pair<Int, Double> = 0 to 0.0,
    onHeadingChanged: (Float) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isDark = isSystemInDarkTheme()

    val emeraldArgb = MaterialTheme.colorScheme.primary.toArgb()
    val cobaltArgb = MaterialTheme.colorScheme.secondary.toArgb()
    val amberArgb = MaterialTheme.colorScheme.tertiary.toArgb()
    val mutedRouteArgb = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f).toArgb()

    val mapView = remember(context) {
        Configuration.getInstance().apply {
            load(context.applicationContext, context.getSharedPreferences("osmdroid_prefs", Context.MODE_PRIVATE))
            userAgentValue = context.packageName
        }
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            controller.setZoom(13.2)
            controller.setCenter(GeoPoint(origin.lat, origin.lon))
        }
    }

    var sensorAzimuthDeg by remember { mutableStateOf<Float?>(null) }
    val shouldUseGyro = liveTrip.isActive &&
        (compassMode == CompassRotationMode.GYRO_AUTO || navViewMode == LiveNavigationViewMode.GYRO_ROTATE)

    DisposableEffect(context, lifecycleOwner, shouldUseGyro) {
        if (!shouldUseGyro) {
            sensorAzimuthDeg = null
            onDispose { }
        } else {
            val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            val rotationSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
                ?: sensorManager?.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
            val rotMatrix = FloatArray(9)
            val orientation = FloatArray(3)
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    if (event.values.size < 3) return
                    SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                    SensorManager.getOrientation(rotMatrix, orientation)
                    val rawAzimuth = Math.toDegrees(orientation[0].toDouble()).toFloat()
                    val smoothed = CompassMath.smoothHeadingDegrees(sensorAzimuthDeg, rawAzimuth, alpha = 0.2f)
                    val prev = sensorAzimuthDeg
                    if (prev == null || abs(CompassMath.shortestAngleDelta(prev, smoothed)) >= 0.8f) {
                        sensorAzimuthDeg = smoothed
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }

            if (sensorManager != null && rotationSensor != null) {
                sensorManager.registerListener(listener, rotationSensor, SensorManager.SENSOR_DELAY_UI)
            }

            val lifecycleObserver = LifecycleEventObserver { _, event ->
                if (sensorManager != null && rotationSensor != null) {
                    when (event) {
                        Lifecycle.Event.ON_RESUME -> {
                            sensorManager.registerListener(listener, rotationSensor, SensorManager.SENSOR_DELAY_UI)
                        }
                        Lifecycle.Event.ON_PAUSE -> {
                            sensorManager.unregisterListener(listener)
                        }
                        else -> Unit
                    }
                }
            }
            lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

            onDispose {
                lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
                sensorManager?.unregisterListener(listener)
            }
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDetach()
        }
    }

    var lastRenderedSig by remember { mutableStateOf<MapRenderSignature?>(null) }
    var lastCameraKey by remember { mutableStateOf<String?>(null) }
    var lastRecenterTrigger by remember { mutableIntStateOf(recenterTrigger) }
    var lastNavViewMode by remember { mutableStateOf(navViewMode) }
    var lastZoomStepSeq by remember { mutableIntStateOf(zoomStepTrigger.first) }
    var lastReportedHeading by remember { mutableFloatStateOf(-1f) }
    var lastFollowPoint by remember { mutableStateOf<LatLngPoint?>(null) }

    val inspectedPoints = remember(inspectedTrip?.id, inspectedTrip?.routePointsEncoded) {
        inspectedTrip?.let { TripRouteCodec.decode(it.routePointsEncoded) }.orEmpty()
    }

    val currentSignature = MapRenderSignature(
        origin = origin,
        destination = destination,
        currentGps = currentGpsLocation,
        routeIds = routeOptions.map { it.routeId },
        selectedRouteId = selectedRouteId,
        breadcrumbCount = liveTrip.breadcrumbs.size,
        stationIds = nearbyStations.map { "${it.stationId}_${it.pricePerLitreLocal}" },
        inspectedTripId = inspectedTrip?.id,
        inspectedPointCount = inspectedPoints.size,
        isDark = isDark,
        unitCurrency = unitConfig.currencyCode
    )

    AndroidView(
        factory = { mapView },
        modifier = modifier
            .fillMaxSize()
            .testTag("trip_map_canvas"),
        update = { view ->
            // Apply dark-cockpit color inversion filter when in dark theme
            val tilesOverlay = view.overlayManager.tilesOverlay
            if (isDark) {
                val matrix = ColorMatrix(
                    floatArrayOf(
                        -0.88f, 0f, 0f, 0f, 238f,
                        0f, -0.88f, 0f, 0f, 242f,
                        0f, 0f, -0.84f, 0f, 250f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                tilesOverlay.setColorFilter(ColorMatrixColorFilter(matrix))
            } else {
                tilesOverlay.setColorFilter(null)
            }

            if (lastRenderedSig != currentSignature) {
                lastRenderedSig = currentSignature
                view.overlays.clear()

                if (inspectedTrip != null && inspectedPoints.isNotEmpty()) {
                    // Historical Trip Route Replay Mode
                    val tripTitle = if (inspectedTrip.tripNumber > 0L) "Trip #${inspectedTrip.tripNumber}" else "Saved Trip"
                    if (inspectedPoints.size >= 2) {
                        val replayLine = Polyline(view).apply {
                            setPoints(inspectedPoints.map { GeoPoint(it.lat, it.lon) })
                            outlinePaint.color = emeraldArgb
                            outlinePaint.strokeWidth = 14f
                            outlinePaint.strokeCap = Paint.Cap.ROUND
                            outlinePaint.strokeJoin = Paint.Join.ROUND
                        }
                        view.overlays.add(replayLine)
                    }

                    val startPt = inspectedPoints.first()
                    val startMarker = Marker(view).apply {
                        position = GeoPoint(startPt.lat, startPt.lon)
                        title = "$tripTitle Start"
                        snippet = inspectedTrip.originLabel
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    }
                    view.overlays.add(startMarker)

                    if (inspectedPoints.size >= 2) {
                        val endPt = inspectedPoints.last()
                        val endMarker = Marker(view).apply {
                            position = GeoPoint(endPt.lat, endPt.lon)
                            title = "$tripTitle End"
                            snippet = inspectedTrip.destinationLabel
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                        }
                        view.overlays.add(endMarker)
                    }
                } else {
                    // 1. Draw unselected routes first so selected route renders cleanly on top
                    val unselected = routeOptions.filter { it.routeId != selectedRouteId }
                    val selected = routeOptions.firstOrNull { it.routeId == selectedRouteId }

                    unselected.forEach { route ->
                        val poly = Polyline(view).apply {
                            setPoints(route.points.map { GeoPoint(it.lat, it.lon) })
                            outlinePaint.color = mutedRouteArgb
                            outlinePaint.strokeWidth = 10f
                            outlinePaint.strokeCap = Paint.Cap.ROUND
                            outlinePaint.strokeJoin = Paint.Join.ROUND
                            setOnClickListener { _, _, _ ->
                                onRouteSelected(route.routeId)
                                true
                            }
                        }
                        view.overlays.add(poly)
                    }

                    selected?.let { route ->
                        val poly = Polyline(view).apply {
                            setPoints(route.points.map { GeoPoint(it.lat, it.lon) })
                            outlinePaint.color = if (route.isCheapest) emeraldArgb else cobaltArgb
                            outlinePaint.strokeWidth = 14f
                            outlinePaint.strokeCap = Paint.Cap.ROUND
                            outlinePaint.strokeJoin = Paint.Join.ROUND
                            setOnClickListener { _, _, _ ->
                                onRouteSelected(route.routeId)
                                true
                            }
                        }
                        view.overlays.add(poly)
                    }

                    // 2. Live GPS breadcrumbs while driving
                    if (liveTrip.isActive && liveTrip.breadcrumbs.size >= 2) {
                        val liveLine = Polyline(view).apply {
                            setPoints(liveTrip.breadcrumbs.map { GeoPoint(it.lat, it.lon) })
                            outlinePaint.color = amberArgb
                            outlinePaint.strokeWidth = 12f
                            outlinePaint.strokeCap = Paint.Cap.ROUND
                        }
                        view.overlays.add(liveLine)
                    }

                    // 3. Nearby station price pins (max 6 to keep map uncluttered)
                    nearbyStations.take(6).forEach { station ->
                        val priceLabel = FuelCostEngine.formatFuelUnitPrice(station.pricePerLitreLocal, unitConfig)
                        val marker = Marker(view).apply {
                            position = GeoPoint(station.point.lat, station.point.lon)
                            title = "${station.stationName} • $priceLabel"
                            snippet = station.updatedHint
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                            setOnMarkerClickListener { m, _ ->
                                m.showInfoWindow()
                                onStationSelected(station)
                                true
                            }
                        }
                        view.overlays.add(marker)
                    }

                    // 4. Origin marker
                    val originMarker = Marker(view).apply {
                        position = GeoPoint(origin.lat, origin.lon)
                        title = "Origin (Point A)"
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    }
                    view.overlays.add(originMarker)

                    // 5. Destination marker
                    destination?.let { dest ->
                        val destMarker = Marker(view).apply {
                            position = GeoPoint(dest.lat, dest.lon)
                            title = "Destination (Point B)"
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                        }
                        view.overlays.add(destMarker)
                    }

                    // 6. Live GPS puck marker if distinct from origin
                    currentGpsLocation?.let { gps ->
                        val puck = Marker(view).apply {
                            position = GeoPoint(gps.lat, gps.lon)
                            title = "Live GPS"
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        }
                        view.overlays.add(puck)
                    }
                }

                view.invalidate()
            }

            // Handle manual +/- zoom triggers
            if (zoomStepTrigger.first != lastZoomStepSeq) {
                lastZoomStepSeq = zoomStepTrigger.first
                val nextZoom = (view.zoomLevelDouble + zoomStepTrigger.second).coerceIn(4.0, 20.0)
                view.controller.setZoom(nextZoom)
            }

            // Apply Compass / Gyroscope / Course-Up map orientation when live tracking
            val desiredHeading = when {
                !liveTrip.isActive -> 0f
                compassMode == CompassRotationMode.NORTH_UP -> 0f
                compassMode == CompassRotationMode.GYRO_AUTO -> sensorAzimuthDeg ?: gpsBearingDegrees ?: 0f
                compassMode == CompassRotationMode.COURSE_UP -> gpsBearingDegrees ?: sensorAzimuthDeg ?: 0f
                else -> 0f
            }
            val targetOrientation = if (liveTrip.isActive && compassMode != CompassRotationMode.NORTH_UP) {
                -desiredHeading
            } else {
                0f
            }
            if (abs(CompassMath.shortestAngleDelta(view.mapOrientation, targetOrientation)) >= 0.8f) {
                view.mapOrientation = targetOrientation
                view.invalidate()
            }
            if (abs(CompassMath.shortestAngleDelta(lastReportedHeading, desiredHeading)) >= 1.0f || lastReportedHeading < 0f) {
                lastReportedHeading = desiredHeading
                onHeadingChanged(desiredHeading)
            }

            // Camera tracking: Live follow/zoomed modes vs Pre-trip / Replay bounding box
            val cameraKey = "${inspectedTrip?.id}_${origin.lat}_${origin.lon}_${destination?.lat}_${destination?.lon}_${routeOptions.size}_${liveTrip.isActive}"
            val forceRecenter = recenterTrigger != lastRecenterTrigger
            val modeChanged = navViewMode != lastNavViewMode

            if (liveTrip.isActive && (navViewMode == LiveNavigationViewMode.ZOOMED_FOLLOW || navViewMode == LiveNavigationViewMode.GYRO_ROTATE)) {
                val followTarget = currentGpsLocation ?: origin
                val movedEnough = lastFollowPoint?.let { prev ->
                    FuelCostEngine.haversineKm(prev, followTarget) >= 0.008
                } ?: true
                if (forceRecenter || modeChanged || lastCameraKey != cameraKey || movedEnough) {
                    lastRecenterTrigger = recenterTrigger
                    lastNavViewMode = navViewMode
                    lastCameraKey = cameraKey
                    lastFollowPoint = followTarget
                    val zoomTarget = if (modeChanged || forceRecenter || view.zoomLevelDouble < 15.8) {
                        navViewMode.targetZoom
                    } else {
                        view.zoomLevelDouble
                    }
                    view.controller.animateTo(GeoPoint(followTarget.lat, followTarget.lon), zoomTarget, 380L)
                }
            } else if (forceRecenter || modeChanged || lastCameraKey != cameraKey) {
                lastRecenterTrigger = recenterTrigger
                lastNavViewMode = navViewMode
                lastCameraKey = cameraKey

                if (inspectedTrip != null && inspectedPoints.isNotEmpty()) {
                    fitBoundingBox(view, inspectedPoints)
                } else if (liveTrip.isActive && navViewMode == LiveNavigationViewMode.OVERVIEW) {
                    val pts = (liveTrip.plannedRoute?.points ?: emptyList()) +
                        listOfNotNull(origin, currentGpsLocation, destination)
                    if (pts.size >= 2) {
                        fitBoundingBox(view, pts)
                    } else {
                        val target = currentGpsLocation ?: origin
                        view.controller.animateTo(GeoPoint(target.lat, target.lon), LiveNavigationViewMode.OVERVIEW.targetZoom, 450L)
                    }
                } else if (forceRecenter && currentGpsLocation != null && destination == null) {
                    view.controller.animateTo(GeoPoint(currentGpsLocation.lat, currentGpsLocation.lon), 14.0, 450L)
                } else if (routeOptions.isNotEmpty()) {
                    val allPts = routeOptions.flatMap { it.points } + listOfNotNull(origin, destination)
                    fitBoundingBox(view, allPts)
                } else if (destination != null) {
                    fitBoundingBox(view, listOf(origin, destination))
                } else {
                    val target = currentGpsLocation ?: origin
                    view.controller.animateTo(GeoPoint(target.lat, target.lon), 13.5, 450L)
                }
            }
        }
    )
}

private fun fitBoundingBox(mapView: MapView, points: List<LatLngPoint>) {
    if (points.isEmpty()) return
    if (points.size == 1) {
        mapView.controller.animateTo(GeoPoint(points.first().lat, points.first().lon), 14.0, 450L)
        return
    }
    var north = -90.0
    var south = 90.0
    var east = -180.0
    var west = 180.0
    for (p in points) {
        north = max(north, p.lat)
        south = min(south, p.lat)
        east = max(east, p.lon)
        west = min(west, p.lon)
    }
    if ((north - south) < 0.005) {
        north += 0.004
        south -= 0.004
    }
    if ((east - west) < 0.005) {
        east += 0.004
        west -= 0.004
    }
    val box = BoundingBox(north, east, south, west)
    mapView.post {
        runCatching { mapView.zoomToBoundingBox(box, true, 120) }
    }
}
