package com.example.data.fuel

import android.util.Log
import com.example.domain.engine.FuelCostEngine
import com.example.domain.engine.PreferenceLearningEngine
import com.example.domain.model.FuelGrade
import com.example.domain.model.FuelStationQuote
import com.example.domain.model.LatLngPoint
import com.example.domain.provider.FuelPriceProvider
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
import kotlin.math.abs

private const val TAG = "FuelPriceProvider"

class SmartFuelPriceProvider(
    private val client: OkHttpClient,
    private val mapsApiKey: String?
) : FuelPriceProvider {
    override val providerName: String
        get() = if (!mapsApiKey.isNullOrBlank()) "Google Places FuelOptions" else "OpenStreetMap Stations + Regional Prices"

    override val supportsLiveStations: Boolean
        get() = !mapsApiKey.isNullOrBlank()

    override suspend fun fetchNearbyStations(
        center: LatLngPoint,
        fuelGrade: FuelGrade,
        currencyCode: String,
        preferredBrands: List<String>,
        restrictToPreferred: Boolean
    ): Result<List<FuelStationQuote>> = withContext(Dispatchers.IO) {
        if (!mapsApiKey.isNullOrBlank()) {
            val live = fetchFromGooglePlaces(center, fuelGrade, mapsApiKey, preferredBrands, restrictToPreferred)
            if (live.isSuccess && !live.getOrNull().isNullOrEmpty()) {
                return@withContext live
            }
        }

        // Keyless live station discovery via OpenStreetMap Overpass API
        val osmResult = fetchFromOverpassOsm(center, fuelGrade, currencyCode, preferredBrands, restrictToPreferred)
        if (osmResult.isSuccess && !osmResult.getOrNull().isNullOrEmpty()) {
            return@withContext osmResult
        }

        // Fallback: regional benchmark stations around the selected search anchor
        val quotes = buildRegionalReferenceQuotes(center, fuelGrade, currencyCode, preferredBrands, restrictToPreferred)
        Result.success(quotes)
    }

    private fun fetchFromGooglePlaces(
        center: LatLngPoint,
        fuelGrade: FuelGrade,
        apiKey: String,
        preferredBrands: List<String>,
        restrictToPreferred: Boolean
    ): Result<List<FuelStationQuote>> {
        return try {
            val body = JSONObject().apply {
                put("includedTypes", JSONArray().put("gas_station"))
                put("maxResultCount", 12)
                put("locationRestriction", JSONObject().put("circle", JSONObject().apply {
                    put("center", JSONObject().apply {
                        put("latitude", center.lat)
                        put("longitude", center.lon)
                    })
                    put("radius", 8000.0)
                }))
            }
            val req = Request.Builder()
                .url("https://places.googleapis.com/v1/places:searchNearby")
                .header("X-Goog-Api-Key", apiKey)
                .header(
                    "X-Goog-FieldMask",
                    "places.id,places.displayName,places.shortFormattedAddress,places.location,places.fuelOptions"
                )
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("Places fuelOptions HTTP ${resp.code}"))
                }
                val json = JSONObject(resp.body?.string().orEmpty())
                val arr = json.optJSONArray("places") ?: JSONArray()
                val targetTypes = when (fuelGrade) {
                    FuelGrade.REGULAR, FuelGrade.HYBRID -> listOf("REGULAR_UNLEADED")
                    FuelGrade.MID_GRADE -> listOf("MIDGRADE", "MID_GRADE")
                    FuelGrade.PREMIUM -> listOf("PREMIUM")
                    FuelGrade.DIESEL -> listOf("DIESEL")
                }
                val quotes = mutableListOf<FuelStationQuote>()
                for (i in 0 until arr.length()) {
                    val p = arr.getJSONObject(i)
                    val name = p.optJSONObject("displayName")?.optString("text").orEmpty()
                    val addr = p.optString("shortFormattedAddress", "")
                    val loc = p.optJSONObject("location") ?: continue
                    val fuelPrices = p.optJSONObject("fuelOptions")?.optJSONArray("fuelPrices") ?: continue
                    var matchedPrice: Double? = null
                    var matchedCurrency = "CAD"
                    var updateHint = "Live station feed"
                    for (j in 0 until fuelPrices.length()) {
                        val fp = fuelPrices.getJSONObject(j)
                        val type = fp.optString("type", "")
                        if (type in targetTypes || matchedPrice == null) {
                            val priceObj = fp.optJSONObject("price") ?: continue
                            val units = priceObj.optString("units", "0").toDoubleOrNull() ?: 0.0
                            val nanos = priceObj.optLong("nanos", 0L) / 1_000_000_000.0
                            matchedPrice = units + nanos
                            matchedCurrency = priceObj.optString("currencyCode", "CAD")
                            updateHint = fp.optString("updateTime", "").take(10).ifBlank { "Live feed" }
                            if (type in targetTypes) break
                        }
                    }
                    if (matchedPrice != null && matchedPrice > 0.0) {
                        val pt = LatLngPoint(loc.getDouble("latitude"), loc.getDouble("longitude"))
                        val distKm = FuelCostEngine.haversineKm(center, pt)
                        val brand = PreferenceLearningEngine.normalizeStationBrand(name)
                        val isPreferred = preferredBrands.any { it.equals(brand, ignoreCase = true) }
                        quotes.add(
                            FuelStationQuote(
                                stationId = p.optString("id", "st_$i"),
                                stationName = name,
                                normalizedBrand = brand,
                                pricePerLitreLocal = matchedPrice,
                                currencyCode = matchedCurrency,
                                point = pt,
                                updatedHint = "Live • $updateHint",
                                isPreferredBrand = isPreferred,
                                isLiveApiPrice = true,
                                distanceFromSearchKm = distKm,
                                addressSubtitle = addr
                            )
                        )
                    }
                }
                val filtered = if (restrictToPreferred && preferredBrands.isNotEmpty()) {
                    quotes.filter { it.isPreferredBrand }.ifEmpty { quotes }
                } else {
                    quotes
                }
                Result.success(
                    filtered.sortedWith(
                        compareByDescending<FuelStationQuote> { it.isPreferredBrand }
                            .thenBy { it.pricePerLitreLocal }
                            .thenBy { it.distanceFromSearchKm ?: 999.0 }
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Places fuelOptions failed", e)
            Result.failure(e)
        }
    }

    private fun fetchFromOverpassOsm(
        center: LatLngPoint,
        fuelGrade: FuelGrade,
        currencyCode: String,
        preferredBrands: List<String>,
        restrictToPreferred: Boolean
    ): Result<List<FuelStationQuote>> {
        val latStr = String.format(Locale.US, "%.5f", center.lat)
        val lonStr = String.format(Locale.US, "%.5f", center.lon)
        val query = """
            [out:json][timeout:8];
            (
              node["amenity"="fuel"](around:6500,$latStr,$lonStr);
              way["amenity"="fuel"](around:6500,$latStr,$lonStr);
            );
            out center 25;
        """.trimIndent()

        val encoded = "data=" + URLEncoder.encode(query, "UTF-8")
        val endpoints = listOf(
            "https://overpass-api.de/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter"
        )

        var lastError: Exception? = null
        for (url in endpoints) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "BurnRate-Android/1.0")
                    .post(encoded.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
                    .build()

                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        lastError = IllegalStateException("Overpass HTTP ${resp.code}")
                        return@use
                    }
                    val rawBody = resp.body?.string().orEmpty()
                    val elements = JSONObject(rawBody).optJSONArray("elements") ?: JSONArray()
                    val basePrice = basePricePerLitreFor(currencyCode, fuelGrade)
                    val quotes = mutableListOf<FuelStationQuote>()
                    val seenKeys = mutableSetOf<String>()

                    for (i in 0 until elements.length()) {
                        val el = elements.optJSONObject(i) ?: continue
                        val tags = el.optJSONObject("tags") ?: continue
                        val elLat = when {
                            el.has("lat") -> el.optDouble("lat", Double.NaN)
                            el.has("center") -> el.optJSONObject("center")?.optDouble("lat", Double.NaN) ?: Double.NaN
                            else -> Double.NaN
                        }
                        val elLon = when {
                            el.has("lon") -> el.optDouble("lon", Double.NaN)
                            el.has("center") -> el.optJSONObject("center")?.optDouble("lon", Double.NaN) ?: Double.NaN
                            else -> Double.NaN
                        }
                        if (elLat.isNaN() || elLon.isNaN()) continue

                        // Skip stations explicitly tagged as not selling diesel when user asks for diesel
                        if (fuelGrade == FuelGrade.DIESEL && tags.optString("fuel:diesel").equals("no", ignoreCase = true)) {
                            continue
                        }

                        val rawBrand = tags.optString("brand", "").trim()
                        val rawName = tags.optString("name", "").trim()
                        val operator = tags.optString("operator", "").trim()
                        val displayName = when {
                            rawName.isNotBlank() -> rawName
                            rawBrand.isNotBlank() -> rawBrand
                            operator.isNotBlank() -> operator
                            else -> "Local Gas Station"
                        }
                        val street = tags.optString("addr:street", "").trim()
                        val houseNum = tags.optString("addr:housenumber", "").trim()
                        val city = tags.optString("addr:city", "").trim()
                        val addrParts = listOf(
                            listOf(houseNum, street).filter { it.isNotBlank() }.joinToString(" "),
                            city
                        ).filter { it.isNotBlank() }
                        val address = addrParts.joinToString(", ")

                        val pt = LatLngPoint(elLat, elLon)
                        val distKm = FuelCostEngine.haversineKm(center, pt)
                        val dedupKey = "${displayName.lowercase(Locale.US)}_${String.format(Locale.US, "%.3f_%.3f", elLat, elLon)}"
                        if (!seenKeys.add(dedupKey)) continue

                        val normalizedBrand = PreferenceLearningEngine.normalizeStationBrand(
                            rawBrand.ifBlank { displayName }
                        )
                        val isPref = preferredBrands.any { it.equals(normalizedBrand, ignoreCase = true) }
                        val elId = el.optLong("id", i.toLong())
                        val brandOffset = brandPriceOffset(normalizedBrand, currencyCode)
                        val microVariance = (((abs(elId % 7) - 3) * 0.005) * currencyScaleFactor(currencyCode))
                        val estPrice = (basePrice + brandOffset + microVariance).coerceAtLeast(0.10)

                        quotes.add(
                            FuelStationQuote(
                                stationId = "osm_$elId",
                                stationName = displayName,
                                normalizedBrand = normalizedBrand,
                                pricePerLitreLocal = estPrice,
                                currencyCode = currencyCode,
                                point = pt,
                                updatedHint = "OSM station • Est. ${fuelGrade.shortLabel}",
                                isPreferredBrand = isPref,
                                isLiveApiPrice = false,
                                distanceFromSearchKm = distKm,
                                addressSubtitle = address
                            )
                        )
                    }

                    if (quotes.isNotEmpty()) {
                        val filtered = if (restrictToPreferred && preferredBrands.isNotEmpty()) {
                            quotes.filter { it.isPreferredBrand }.ifEmpty { quotes }
                        } else {
                            quotes
                        }
                        val sorted = filtered.sortedWith(
                            compareByDescending<FuelStationQuote> { it.isPreferredBrand }
                                .thenBy { it.distanceFromSearchKm ?: 999.0 }
                                .thenBy { it.pricePerLitreLocal }
                        ).take(15)
                        return Result.success(sorted)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Overpass query failed on $url: ${e.message}")
                lastError = e
            }
        }

        return Result.failure(lastError ?: IllegalStateException("No OpenStreetMap stations returned"))
    }

    private fun buildRegionalReferenceQuotes(
        center: LatLngPoint,
        fuelGrade: FuelGrade,
        currencyCode: String,
        preferredBrands: List<String>,
        restrictToPreferred: Boolean
    ): List<FuelStationQuote> {
        val base = basePricePerLitreFor(currencyCode, fuelGrade)
        val scale = currencyScaleFactor(currencyCode)
        val regionalStations = listOf(
            Triple("Costco Gas", "Costco", -0.09 * scale),
            Triple("Pioneer Energy", "Pioneer", -0.02 * scale),
            Triple("Canadian Tire Gas+", "Canadian Tire", -0.03 * scale),
            Triple("Petro-Canada", "Petro-Canada", 0.00),
            Triple("Shell", "Shell", 0.01 * scale),
            Triple("Esso", "Esso", 0.02 * scale)
        )
        val quotes = regionalStations.mapIndexed { idx, (label, brand, offset) ->
            val isPref = preferredBrands.any { it.equals(brand, ignoreCase = true) }
            val pt = LatLngPoint(center.lat + (idx - 2) * 0.004, center.lon + (idx - 2) * 0.005)
            FuelStationQuote(
                stationId = "ref_${currencyCode}_${fuelGrade.name}_$idx",
                stationName = "$label (Regional Ref)",
                normalizedBrand = brand,
                pricePerLitreLocal = (base + offset).coerceAtLeast(0.10),
                currencyCode = currencyCode,
                point = pt,
                updatedHint = "Regional benchmark • ${fuelGrade.shortLabel}",
                isPreferredBrand = isPref,
                isLiveApiPrice = false,
                distanceFromSearchKm = FuelCostEngine.haversineKm(center, pt),
                addressSubtitle = "Near selected area"
            )
        }
        val filtered = if (restrictToPreferred && preferredBrands.isNotEmpty()) {
            quotes.filter { it.isPreferredBrand }.ifEmpty { quotes }
        } else {
            quotes
        }
        return filtered.sortedWith(
            compareByDescending<FuelStationQuote> { it.isPreferredBrand }
                .thenBy { it.pricePerLitreLocal }
        )
    }

    companion object {
        fun basePricePerLitreFor(currencyCode: String, fuelGrade: FuelGrade): Double {
            val gradeDelta = when (fuelGrade) {
                FuelGrade.REGULAR, FuelGrade.HYBRID -> 0.0
                FuelGrade.MID_GRADE -> 0.14
                FuelGrade.PREMIUM -> 0.28
                FuelGrade.DIESEL -> 0.12
            }
            return when (currencyCode) {
                "CAD" -> 1.559 + gradeDelta
                "USD" -> 0.911 + (gradeDelta * 0.72)
                "EUR" -> 1.78 + gradeDelta
                "GBP" -> 1.42 + gradeDelta
                "MXN" -> 24.20 + (gradeDelta * 12.0)
                "JPY" -> 175.0 + (gradeDelta * 60.0)
                else -> 1.55 + gradeDelta
            }
        }

        private fun currencyScaleFactor(currencyCode: String): Double = when (currencyCode) {
            "JPY" -> 60.0
            "MXN" -> 12.0
            "USD" -> 0.72
            else -> 1.0
        }

        private fun brandPriceOffset(brand: String, currencyCode: String): Double {
            val baseOffset = when {
                brand.equals("Costco", ignoreCase = true) -> -0.09
                brand.equals("Canadian Tire", ignoreCase = true) -> -0.03
                brand.equals("Pioneer", ignoreCase = true) -> -0.02
                brand.equals("Ultramar", ignoreCase = true) -> -0.015
                brand.equals("Petro-Canada", ignoreCase = true) -> 0.00
                brand.equals("Shell", ignoreCase = true) -> 0.015
                brand.equals("Esso", ignoreCase = true) -> 0.02
                brand.equals("Mobil", ignoreCase = true) -> 0.01
                brand.equals("Chevron", ignoreCase = true) -> 0.02
                brand.equals("BP", ignoreCase = true) -> 0.01
                else -> -0.005
            }
            return baseOffset * currencyScaleFactor(currencyCode)
        }
    }
}
