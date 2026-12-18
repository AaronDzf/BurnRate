package com.example.data.search

import android.content.Context
import android.location.Geocoder
import android.util.Log
import com.example.domain.model.LatLngPoint
import com.example.domain.model.PlaceSuggestion
import com.example.domain.provider.PlaceSearchProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

private const val TAG = "PlaceSearch"

class PhotonPlaceSearchProvider(
    private val client: OkHttpClient,
    private val appContext: Context? = null
) : PlaceSearchProvider {
    override val providerName: String = "Photon (OpenStreetMap)"

    override suspend fun searchPlaces(
        query: String,
        biasCenter: LatLngPoint
    ): Result<List<PlaceSuggestion>> = withContext(Dispatchers.IO) {
        if (query.trim().length < 2) return@withContext Result.success(emptyList())
        try {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val url = String.format(
                Locale.US,
                "https://photon.komoot.io/api/?q=%s&lat=%.4f&lon=%.4f&limit=6",
                encoded,
                biasCenter.lat,
                biasCenter.lon
            )
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "BurnRate-Android/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Search HTTP ${resp.code}"))
                }
                val json = JSONObject(resp.body?.string().orEmpty())
                val features = json.optJSONArray("features") ?: JSONArray()
                val results = mutableListOf<PlaceSuggestion>()
                for (i in 0 until features.length()) {
                    val f = features.getJSONObject(i)
                    val coords = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
                    if (coords.length() < 2) continue
                    val lon = coords.getDouble(0)
                    val lat = coords.getDouble(1)
                    val props = f.optJSONObject("properties") ?: JSONObject()
                    val name = props.optString("name", "").ifBlank {
                        listOfNotNull(
                            props.optString("housenumber", "").takeIf { it.isNotBlank() },
                            props.optString("street", "").takeIf { it.isNotBlank() }
                        ).joinToString(" ")
                    }.ifBlank { query.trim() }

                    val subtitle = listOfNotNull(
                        props.optString("street", "").takeIf { it.isNotBlank() && it != name },
                        props.optString("city", "").takeIf { it.isNotBlank() }
                            ?: props.optString("county", "").takeIf { it.isNotBlank() },
                        props.optString("state", "").takeIf { it.isNotBlank() },
                        props.optString("country", "").takeIf { it.isNotBlank() }
                    ).distinct().joinToString(", ")

                    results.add(
                        PlaceSuggestion(
                            id = "photon_${i}_${lat}_${lon}",
                            title = name,
                            subtitle = subtitle,
                            point = LatLngPoint(lat, lon)
                        )
                    )
                }
                Result.success(results)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Photon search failed", e)
            Result.failure(e)
        }
    }

    @Suppress("DEPRECATION")
    override suspend fun reverseGeocode(point: LatLngPoint): Result<String> = withContext(Dispatchers.IO) {
        // 1. Try Photon OSM reverse geocoding
        try {
            val url = String.format(
                Locale.US,
                "https://photon.komoot.io/reverse?lat=%.6f&lon=%.6f",
                point.lat,
                point.lon
            )
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "BurnRate-Android/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val json = JSONObject(resp.body?.string().orEmpty())
                    val features = json.optJSONArray("features")
                    if (features != null && features.length() > 0) {
                        val props = features.getJSONObject(0).optJSONObject("properties") ?: JSONObject()
                        val streetLine = listOfNotNull(
                            props.optString("housenumber", "").takeIf { it.isNotBlank() },
                            props.optString("street", "").takeIf { it.isNotBlank() }
                        ).joinToString(" ").ifBlank {
                            props.optString("name", "").trim()
                        }
                        val city = props.optString("city", "").takeIf { it.isNotBlank() }
                            ?: props.optString("town", "").takeIf { it.isNotBlank() }
                            ?: props.optString("county", "").takeIf { it.isNotBlank() }
                        val state = props.optString("state", "").takeIf { it.isNotBlank() }
                        val formatted = listOfNotNull(
                            streetLine.takeIf { it.isNotBlank() },
                            city,
                            state.takeIf { streetLine.isBlank() }
                        ).distinct().joinToString(", ")
                        if (formatted.isNotBlank()) {
                            return@withContext Result.success(formatted)
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Photon reverse geocode failed: ${e.message}")
        }

        // 2. Fallback to Android platform Geocoder
        val ctx = appContext
        if (ctx != null && Geocoder.isPresent()) {
            try {
                val geocoder = Geocoder(ctx, Locale.getDefault())
                val addresses = geocoder.getFromLocation(point.lat, point.lon, 1)
                val addr = addresses?.firstOrNull()
                if (addr != null) {
                    val streetPart = addr.thoroughfare?.let { street ->
                        listOfNotNull(addr.subThoroughfare?.takeIf { it.isNotBlank() }, street)
                            .joinToString(" ")
                    }.orEmpty().ifBlank { addr.featureName.orEmpty() }
                    val locality = addr.locality ?: addr.subAdminArea ?: ""
                    val combined = listOf(streetPart, locality)
                        .filter { it.isNotBlank() }
                        .distinct()
                        .joinToString(", ")
                    if (combined.isNotBlank()) {
                        return@withContext Result.success(combined)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Android Geocoder fallback failed: ${e.message}")
            }
        }

        Result.failure(IllegalStateException("Unable to resolve street address"))
    }
}

class GooglePlacesSearchProvider(
    private val client: OkHttpClient,
    private val apiKey: String
) : PlaceSearchProvider {
    override val providerName: String = "Google Places"

    override suspend fun searchPlaces(
        query: String,
        biasCenter: LatLngPoint
    ): Result<List<PlaceSuggestion>> = withContext(Dispatchers.IO) {
        if (query.trim().length < 2) return@withContext Result.success(emptyList())
        try {
            val body = JSONObject().apply {
                put("textQuery", query.trim())
                put("maxResultCount", 6)
                put("locationBias", JSONObject().put("circle", JSONObject().apply {
                    put("center", JSONObject().apply {
                        put("latitude", biasCenter.lat)
                        put("longitude", biasCenter.lon)
                    })
                    put("radius", 35000.0)
                }))
            }
            val req = Request.Builder()
                .url("https://places.googleapis.com/v1/places:searchText")
                .header("X-Goog-Api-Key", apiKey)
                .header("X-Goog-FieldMask", "places.id,places.displayName,places.formattedAddress,places.location")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Google Places HTTP ${resp.code}"))
                }
                val json = JSONObject(resp.body?.string().orEmpty())
                val arr = json.optJSONArray("places") ?: JSONArray()
                val out = mutableListOf<PlaceSuggestion>()
                for (i in 0 until arr.length()) {
                    val p = arr.getJSONObject(i)
                    val loc = p.optJSONObject("location") ?: continue
                    val title = p.optJSONObject("displayName")?.optString("text").orEmpty()
                    val addr = p.optString("formattedAddress", "")
                    out.add(
                        PlaceSuggestion(
                            id = p.optString("id", "gp_$i"),
                            title = title.ifBlank { addr },
                            subtitle = addr,
                            point = LatLngPoint(loc.getDouble("latitude"), loc.getDouble("longitude"))
                        )
                    )
                }
                Result.success(out)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Google Places search failed", e)
            Result.failure(e)
        }
    }

    override suspend fun reverseGeocode(point: LatLngPoint): Result<String> {
        return Result.failure(UnsupportedOperationException("Use Photon/Geocoder reverse lookup"))
    }
}

class SmartPlaceSearchProvider(
    private val googlePlacesSearchProvider: GooglePlacesSearchProvider?,
    private val photonPlaceSearchProvider: PhotonPlaceSearchProvider
) : PlaceSearchProvider {
    override val providerName: String
        get() = googlePlacesSearchProvider?.providerName ?: photonPlaceSearchProvider.providerName

    override suspend fun searchPlaces(
        query: String,
        biasCenter: LatLngPoint
    ): Result<List<PlaceSuggestion>> {
        if (googlePlacesSearchProvider != null) {
            val gRes = googlePlacesSearchProvider.searchPlaces(query, biasCenter)
            if (gRes.isSuccess && gRes.getOrNull()?.isNotEmpty() == true) return gRes
        }
        return photonPlaceSearchProvider.searchPlaces(query, biasCenter)
    }

    override suspend fun reverseGeocode(point: LatLngPoint): Result<String> {
        return photonPlaceSearchProvider.reverseGeocode(point)
    }
}
