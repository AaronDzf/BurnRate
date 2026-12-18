package com.example.data.trips

import com.example.domain.model.LatLngPoint
import java.util.Locale
import kotlin.math.ceil

/**
 * Compact, version-safe serializer for recorded trip routes (GPS breadcrumbs or route polylines).
 * Format: "lat,lon;lat,lon;..." using 5 decimal places (~1.1 m precision) capped to <= 120 vertices
 * so routes stay compact inside both SQLite columns and Firestore documents.
 */
object TripRouteCodec {
    private const val MAX_ENCODED_CHARS = 3800

    fun encode(points: List<LatLngPoint>, maxPoints: Int = 140): String {
        if (points.isEmpty()) return ""
        val sampled = downsample(points, maxPoints)
        val sb = StringBuilder(sampled.size * 22)
        for (i in sampled.indices) {
            val pt = sampled[i]
            val token = String.format(Locale.US, "%.5f,%.5f", pt.lat, pt.lon)
            if (sb.length + token.length + 1 > MAX_ENCODED_CHARS) break
            if (sb.isNotEmpty()) sb.append(';')
            sb.append(token)
        }
        return sb.toString()
    }

    fun decode(encoded: String): List<LatLngPoint> {
        if (encoded.isBlank()) return emptyList()
        val result = ArrayList<LatLngPoint>()
        for (pair in encoded.split(';')) {
            val parts = pair.split(',')
            if (parts.size != 2) continue
            val lat = parts[0].toDoubleOrNull() ?: continue
            val lon = parts[1].toDoubleOrNull() ?: continue
            if (lat in -90.0..90.0 && lon in -180.0..180.0) {
                result.add(LatLngPoint(lat, lon))
            }
        }
        return result
    }

    private fun downsample(points: List<LatLngPoint>, maxPoints: Int): List<LatLngPoint> {
        if (points.size <= maxPoints || maxPoints < 2) return points
        val out = ArrayList<LatLngPoint>(maxPoints)
        val step = ceil((points.size - 1).toDouble() / (maxPoints - 1).toDouble()).toInt().coerceAtLeast(1)
        var idx = 0
        while (idx < points.size - 1) {
            out.add(points[idx])
            idx += step
        }
        out.add(points.last())
        return out
    }
}
