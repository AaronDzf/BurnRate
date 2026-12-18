package com.example.data.routing

import android.util.Log
import com.example.domain.model.LatLngPoint
import com.example.domain.model.RawRoute
import com.example.domain.model.RoadPreferences
import com.example.domain.provider.RouteProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt

private const val TAG = "RouteProvider"

class OsrmRouteProvider(
    private val client: OkHttpClient
) : RouteProvider {
    override val providerName: String = "OpenStreetMap (OSRM)"
    override val supportsLiveTraffic: Boolean = false

    override suspend fun fetchRoutes(
        origin: LatLngPoint,
        destination: LatLngPoint,
        roadPreferences: RoadPreferences,
        departureEpochMs: Long?
    ): Result<List<RawRoute>> = withContext(Dispatchers.IO) {
        val excludes = roadPreferences.osrmExcludes()
        if (excludes.isNotEmpty()) {
            val filtered = executeOsrmCall(origin, destination, excludes)
            if (filtered.isSuccess) return@withContext filtered
            Log.w(TAG, "OSRM exclude=${excludes.joinToString(",")} failed; retrying standard route", filtered.exceptionOrNull())
        }
        executeOsrmCall(origin, destination, emptyList())
    }

    private fun executeOsrmCall(
        origin: LatLngPoint,
        destination: LatLngPoint,
        excludes: List<String>
    ): Result<List<RawRoute>> {
        return try {
            val coords = String.format(
                Locale.US,
                "%.6f,%.6f;%.6f,%.6f",
                origin.lon, origin.lat,
                destination.lon, destination.lat
            )
            val excludeParam = if (excludes.isNotEmpty()) {
                "&exclude=${excludes.joinToString(",")}"
            } else {
                ""
            }
            val url = "https://router.project-osrm.org/route/v1/driving/$coords" +
                "?alternatives=true&overview=full&geometries=polyline6&steps=true$excludeParam"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "BurnRate-Android/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("OSRM error ${resp.code}"))
                }
                val bodyStr = resp.body?.string().orEmpty()
                val json = JSONObject(bodyStr)
                if (json.optString("code") != "Ok") {
                    return Result.failure(IllegalStateException("No drivable route found."))
                }
                val routesArr = json.optJSONArray("routes") ?: JSONArray()
                val list = mutableListOf<RawRoute>()
                for (i in 0 until routesArr.length()) {
                    val r = routesArr.getJSONObject(i)
                    val dist = r.optDouble("distance", 0.0).roundToInt()
                    val dur = r.optDouble("duration", 0.0).roundToInt()
                    val geom = r.optString("geometry", "")
                    val points = PolylineDecoder.decode(geom, precision = 1e6)
                    val (label, hwyFrac) = extractSummaryAndHighwayFraction(r, dist, dur, i)
                    list.add(
                        RawRoute(
                            routeId = "osrm_$i",
                            label = label,
                            points = points,
                            distanceMeters = dist,
                            durationSeconds = dur,
                            trafficDelaySeconds = 0,
                            highwayFraction = hwyFrac,
                            providerTag = "OSRM"
                        )
                    )
                }
                if (list.isEmpty()) {
                    Result.failure(IllegalStateException("No routes returned."))
                } else {
                    Result.success(list)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "OSRM route fetch failed", e)
            Result.failure(e)
        }
    }

    private fun extractSummaryAndHighwayFraction(
        routeJson: JSONObject,
        distanceMeters: Int,
        durationSeconds: Int,
        index: Int
    ): Pair<String, Double> {
        val legs = routeJson.optJSONArray("legs")
        var summaryName = ""
        var hwyMeters = 0.0
        if (legs != null && legs.length() > 0) {
            val leg = legs.getJSONObject(0)
            summaryName = leg.optString("summary", "").trim()
            val steps = leg.optJSONArray("steps")
            if (steps != null) {
                for (s in 0 until steps.length()) {
                    val step = steps.getJSONObject(s)
                    val stepDist = step.optDouble("distance", 0.0)
                    val stepDur = step.optDouble("duration", 0.0)
                    val speedKmh = if (stepDur > 1.0) (stepDist / stepDur) * 3.6 else 0.0
                    val ref = step.optString("ref", "")
                    val name = step.optString("name", "").lowercase()
                    val isHighway = speedKmh >= 68.0 ||
                        ref.isNotBlank() ||
                        name.contains("expy") ||
                        name.contains("expressway") ||
                        name.contains("hwy") ||
                        name.contains("highway") ||
                        name.contains("pkwy") ||
                        name.contains("freeway") ||
                        name.contains("turnpike")
                    if (isHighway) {
                        hwyMeters += stepDist
                    }
                }
            }
        }
        val hwyFraction = if (distanceMeters > 0) {
            (hwyMeters / distanceMeters).coerceIn(0.0, 1.0)
        } else {
            val avgKmh = if (durationSeconds > 0) (distanceMeters / 1000.0) / (durationSeconds / 3600.0) else 40.0
            ((avgKmh - 30.0) / 55.0).coerceIn(0.0, 0.85)
        }
        val cleanLabel = when {
            summaryName.isNotBlank() -> "via $summaryName"
            index == 0 -> "Primary Route"
            else -> "Alternative ${index + 1}"
        }
        return cleanLabel to hwyFraction
    }
}

class GoogleRoutesProvider(
    private val client: OkHttpClient,
    private val apiKey: String
) : RouteProvider {
    override val providerName: String = "Google Routes (Live Traffic)"
    override val supportsLiveTraffic: Boolean = true

    override suspend fun fetchRoutes(
        origin: LatLngPoint,
        destination: LatLngPoint,
        roadPreferences: RoadPreferences,
        departureEpochMs: Long?
    ): Result<List<RawRoute>> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().apply {
                put("origin", JSONObject().put("location", JSONObject().put("latLng", JSONObject().apply {
                    put("latitude", origin.lat)
                    put("longitude", origin.lon)
                })))
                put("destination", JSONObject().put("location", JSONObject().put("latLng", JSONObject().apply {
                    put("latitude", destination.lat)
                    put("longitude", destination.lon)
                })))
                put("travelMode", "DRIVE")
                put("routingPreference", "TRAFFIC_AWARE")
                put("computeAlternativeRoutes", true)
                put("polylineQuality", "OVERVIEW")
                if (roadPreferences.hasAnyAvoidance()) {
                    put("routeModifiers", JSONObject().apply {
                        put("avoidTolls", roadPreferences.avoidTolls)
                        put("avoidHighways", roadPreferences.avoidHighways)
                        put("avoidFerries", roadPreferences.avoidFerries)
                    })
                }
                if (departureEpochMs != null && departureEpochMs > System.currentTimeMillis() + 60_000L) {
                    put("departureTime", Instant.ofEpochMilli(departureEpochMs).toString())
                }
            }

            val req = Request.Builder()
                .url("https://routes.googleapis.com/directions/v2:computeRoutes")
                .header("X-Goog-Api-Key", apiKey)
                .header(
                    "X-Goog-FieldMask",
                    "routes.description,routes.distanceMeters,routes.duration,routes.staticDuration,routes.polyline.encodedPolyline"
                )
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Google Routes HTTP ${resp.code}"))
                }
                val body = resp.body?.string().orEmpty()
                val json = JSONObject(body)
                val routesArr = json.optJSONArray("routes") ?: JSONArray()
                val result = mutableListOf<RawRoute>()
                for (i in 0 until routesArr.length()) {
                    val r = routesArr.getJSONObject(i)
                    val dist = r.optInt("distanceMeters", 0)
                    val durSec = parseProtoSeconds(r.optString("duration", "0s"))
                    val staticSec = parseProtoSeconds(r.optString("staticDuration", "${durSec}s"))
                    val delaySec = (durSec - staticSec).coerceAtLeast(0)
                    val desc = r.optString("description", "").trim()
                    val encoded = r.optJSONObject("polyline")?.optString("encodedPolyline").orEmpty()
                    val points = PolylineDecoder.decode(encoded, precision = 1e5)
                    val avgKmh = if (staticSec > 0) (dist / 1000.0) / (staticSec / 3600.0) else 45.0
                    val hwyFrac = ((avgKmh - 32.0) / 55.0).coerceIn(0.05, 0.90)
                    result.add(
                        RawRoute(
                            routeId = "groute_$i",
                            label = if (desc.isNotBlank()) "via $desc" else if (i == 0) "Fastest Traffic Route" else "Alternative ${i + 1}",
                            points = points,
                            distanceMeters = dist,
                            durationSeconds = durSec,
                            trafficDelaySeconds = delaySec,
                            highwayFraction = hwyFrac,
                            providerTag = "Google Traffic"
                        )
                    )
                }
                if (result.isEmpty()) Result.failure(IllegalStateException("No Google routes returned."))
                else Result.success(result)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Google Routes fetch failed", e)
            Result.failure(e)
        }
    }

    private fun parseProtoSeconds(s: String): Int {
        return s.removeSuffix("s").toDoubleOrNull()?.roundToInt() ?: 0
    }
}

class SmartRouteProvider(
    private val googleRoutesProvider: GoogleRoutesProvider?,
    private val osrmRouteProvider: OsrmRouteProvider
) : RouteProvider {
    override val providerName: String
        get() = if (googleRoutesProvider != null) googleRoutesProvider.providerName else osrmRouteProvider.providerName
    override val supportsLiveTraffic: Boolean
        get() = googleRoutesProvider != null

    override suspend fun fetchRoutes(
        origin: LatLngPoint,
        destination: LatLngPoint,
        roadPreferences: RoadPreferences,
        departureEpochMs: Long?
    ): Result<List<RawRoute>> {
        if (googleRoutesProvider != null) {
            val googleRes = googleRoutesProvider.fetchRoutes(origin, destination, roadPreferences, departureEpochMs)
            if (googleRes.isSuccess) return googleRes
            Log.w(TAG, "Google Routes failed; falling back to OSRM", googleRes.exceptionOrNull())
        }
        return osrmRouteProvider.fetchRoutes(origin, destination, roadPreferences, departureEpochMs)
    }
}
