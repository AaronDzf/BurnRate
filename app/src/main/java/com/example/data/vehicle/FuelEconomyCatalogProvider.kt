package com.example.data.vehicle

import android.util.Log
import com.example.domain.engine.FuelCostEngine
import com.example.domain.model.FuelGrade
import com.example.domain.model.VehicleOptionSummary
import com.example.domain.model.VehicleProfile
import com.example.domain.model.VehicleRole
import com.example.domain.model.VehicleSpecResult
import com.example.domain.provider.VehicleCatalogProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

private const val TAG = "VehicleCatalog"

private data class CuratedVehicleEntry(
    val id: String,
    val make: String,
    val model: String,
    val trim: String,
    val fuelType: FuelGrade,
    val cityL100: Double,
    val hwyL100: Double,
    val combL100: Double,
    val idleLPerHr: Double,
    val minYear: Int = 2010,
    val maxYear: Int = 2026
)

class FuelEconomyCatalogProvider(
    private val client: OkHttpClient
) : VehicleCatalogProvider {

    @Volatile
    private var remoteCatalogUnavailable = false

    override suspend fun getYears(): Result<List<Int>> = withContext(Dispatchers.IO) {
        if (!remoteCatalogUnavailable) {
            val remote = fetchMenuItems("https://www.fueleconomy.gov/ws/rest/vehicle/menu/year")
                .map { items -> items.mapNotNull { it.first.toIntOrNull() }.sortedDescending() }
            if (remote.isSuccess && !remote.getOrNull().isNullOrEmpty()) {
                return@withContext remote
            }
            remoteCatalogUnavailable = true
        }
        Result.success((2026 downTo 2010).toList())
    }

    override suspend fun getMakes(year: Int): Result<List<String>> = withContext(Dispatchers.IO) {
        if (!remoteCatalogUnavailable) {
            val remote = fetchMenuItems("https://www.fueleconomy.gov/ws/rest/vehicle/menu/make?year=$year")
                .map { items -> items.map { it.first } }
            if (remote.isSuccess && !remote.getOrNull().isNullOrEmpty()) {
                return@withContext remote
            }
            remoteCatalogUnavailable = true
        }
        val fallbackMakes = CURATED_CATALOG
            .filter { year in it.minYear..it.maxYear }
            .ifEmpty { CURATED_CATALOG }
            .map { it.make }
            .distinct()
            .sorted()
        Result.success(fallbackMakes)
    }

    override suspend fun getModels(year: Int, make: String): Result<List<String>> = withContext(Dispatchers.IO) {
        if (!remoteCatalogUnavailable) {
            val encMake = URLEncoder.encode(make, "UTF-8")
            val remote = fetchMenuItems("https://www.fueleconomy.gov/ws/rest/vehicle/menu/model?year=$year&make=$encMake")
                .map { items -> items.map { it.first } }
            if (remote.isSuccess && !remote.getOrNull().isNullOrEmpty()) {
                return@withContext remote
            }
            remoteCatalogUnavailable = true
        }
        val fallbackModels = CURATED_CATALOG
            .filter { it.make.equals(make, ignoreCase = true) && year in it.minYear..it.maxYear }
            .ifEmpty { CURATED_CATALOG.filter { it.make.equals(make, ignoreCase = true) } }
            .map { it.model }
            .distinct()
            .sorted()
        if (fallbackModels.isEmpty()) {
            Result.failure(IllegalStateException("No offline models found for $make. Use Custom Vehicle below."))
        } else {
            Result.success(fallbackModels)
        }
    }

    override suspend fun getOptions(
        year: Int,
        make: String,
        model: String
    ): Result<List<VehicleOptionSummary>> = withContext(Dispatchers.IO) {
        if (!remoteCatalogUnavailable) {
            val encMake = URLEncoder.encode(make, "UTF-8")
            val encModel = URLEncoder.encode(model, "UTF-8")
            val remote = fetchMenuItems("https://www.fueleconomy.gov/ws/rest/vehicle/menu/options?year=$year&make=$encMake&model=$encModel")
                .map { items -> items.map { (text, value) -> VehicleOptionSummary(vehicleId = value, label = text) } }
            if (remote.isSuccess && !remote.getOrNull().isNullOrEmpty()) {
                return@withContext remote
            }
            remoteCatalogUnavailable = true
        }
        val fallbackOpts = CURATED_CATALOG
            .filter { it.make.equals(make, ignoreCase = true) && it.model.equals(model, ignoreCase = true) }
            .map {
                VehicleOptionSummary(
                    vehicleId = "local_${year}_${it.id}",
                    label = "${it.trim} (${String.format(Locale.US, "%.1f", it.combL100)} L/100km)"
                )
            }
        if (fallbackOpts.isEmpty()) {
            Result.failure(IllegalStateException("No offline trim found for $year $make $model. Use Custom Vehicle below."))
        } else {
            Result.success(fallbackOpts)
        }
    }

    override suspend fun getVehicleSpecs(vehicleId: String): Result<VehicleSpecResult> = withContext(Dispatchers.IO) {
        if (vehicleId.startsWith("local_")) {
            val parts = vehicleId.removePrefix("local_").split("_", limit = 2)
            val year = parts.firstOrNull()?.toLongOrNull() ?: 2023L
            val entryId = parts.getOrNull(1).orEmpty()
            val entry = CURATED_CATALOG.firstOrNull { it.id == entryId } ?: CURATED_CATALOG.first()
            return@withContext Result.success(
                VehicleSpecResult(
                    year = year,
                    make = entry.make,
                    model = entry.model,
                    trim = entry.trim,
                    fuelType = entry.fuelType,
                    cityLPer100Km = entry.cityL100,
                    highwayLPer100Km = entry.hwyL100,
                    combinedLPer100Km = entry.combL100,
                    idleBurnLPerHour = entry.idleLPerHr
                )
            )
        }

        try {
            val req = Request.Builder()
                .url("https://www.fueleconomy.gov/ws/rest/vehicle/$vehicleId")
                .header("Accept", "application/json")
                .header("User-Agent", "BurnRate-Android/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Vehicle API HTTP ${resp.code}"))
                }
                val json = JSONObject(resp.body?.string().orEmpty())
                val cityMpg = json.optDouble("city08", 25.0)
                val hwyMpg = json.optDouble("highway08", 34.0)
                val combMpg = json.optDouble("comb08", 28.0)
                val fuelTypeStr = json.optString("fuelType1", "Regular Gasoline").lowercase()
                val atvType = json.optString("atvType", "").lowercase()
                val cyl = json.optInt("cylinders", 4)

                val grade = when {
                    atvType.contains("hybrid") -> FuelGrade.HYBRID
                    fuelTypeStr.contains("diesel") -> FuelGrade.DIESEL
                    fuelTypeStr.contains("premium") -> FuelGrade.PREMIUM
                    fuelTypeStr.contains("midgrade") -> FuelGrade.MID_GRADE
                    else -> FuelGrade.REGULAR
                }
                val idleBurn = when {
                    grade == FuelGrade.HYBRID -> 0.15
                    cyl >= 8 -> 1.25
                    cyl >= 6 -> 0.95
                    else -> 0.70
                }
                Result.success(
                    VehicleSpecResult(
                        year = json.optLong("year", 2023L),
                        make = json.optString("make", ""),
                        model = json.optString("model", ""),
                        trim = json.optString("trany", "").ifBlank { "${cyl}-cyl" },
                        fuelType = grade,
                        cityLPer100Km = FuelCostEngine.mpgToLPer100Km(cityMpg),
                        highwayLPer100Km = FuelCostEngine.mpgToLPer100Km(hwyMpg),
                        combinedLPer100Km = FuelCostEngine.mpgToLPer100Km(combMpg),
                        idleBurnLPerHour = idleBurn
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Vehicle spec fetch failed for $vehicleId: ${e.message}")
            Result.failure(e)
        }
    }

    private fun fetchMenuItems(url: String): Result<List<Pair<String, String>>> {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", "BurnRate-Android/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("Vehicle catalog HTTP ${resp.code}"))
                }
                val json = JSONObject(resp.body?.string().orEmpty())
                val raw = json.opt("menuItem") ?: return Result.success(emptyList())
                val list = mutableListOf<Pair<String, String>>()
                when (raw) {
                    is JSONArray -> {
                        for (i in 0 until raw.length()) {
                            val obj = raw.getJSONObject(i)
                            list.add(obj.optString("text", "") to obj.optString("value", ""))
                        }
                    }
                    is JSONObject -> {
                        list.add(raw.optString("text", "") to raw.optString("value", ""))
                    }
                }
                Result.success(list.filter { it.first.isNotBlank() })
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Remote vehicle catalog unavailable ($url), using built-in catalog: ${e.message}")
            Result.failure(e)
        }
    }

    companion object {
        // Internal neutral baseline used solely in memory before the user selects their own car
        val DEFAULT_BASELINE_VEHICLE = VehicleProfile(
            year = 2023L,
            make = "Standard",
            model = "Car",
            trim = "Default Baseline",
            vehicleRole = VehicleRole.PERSONAL.name,
            fuelType = FuelGrade.REGULAR.name,
            factoryCityLPer100Km = 9.0,
            factoryHwyLPer100Km = 6.8,
            factoryCombinedLPer100Km = 8.0,
            calibratedLPer100Km = 8.0,
            idleBurnLPerHour = 0.75,
            primary = false
        )

        private val CURATED_CATALOG: List<CuratedVehicleEntry> = listOf(
            // Acura
            CuratedVehicleEntry("acura_integra", "Acura", "Integra", "1.5L Turbo CVT", FuelGrade.PREMIUM, 8.0, 6.3, 7.2, 0.70, minYear = 2023),
            CuratedVehicleEntry("acura_rdx", "Acura", "RDX", "2.0L Turbo SH-AWD", FuelGrade.PREMIUM, 11.2, 8.7, 10.1, 0.85),
            CuratedVehicleEntry("acura_mdx", "Acura", "MDX", "3.5L V6 SH-AWD", FuelGrade.PREMIUM, 12.6, 9.4, 11.2, 0.95),

            // Audi
            CuratedVehicleEntry("audi_a4", "Audi", "A4", "2.0T Quattro", FuelGrade.PREMIUM, 9.8, 7.2, 8.6, 0.80),
            CuratedVehicleEntry("audi_q5", "Audi", "Q5", "2.0T Quattro", FuelGrade.PREMIUM, 10.4, 8.2, 9.4, 0.85),

            // BMW
            CuratedVehicleEntry("bmw_330i", "BMW", "330i", "2.0L TwinPower xDrive", FuelGrade.PREMIUM, 9.4, 6.9, 8.3, 0.82),
            CuratedVehicleEntry("bmw_x3", "BMW", "X3", "xDrive30i 2.0L Turbo", FuelGrade.PREMIUM, 10.9, 8.4, 9.8, 0.85),
            CuratedVehicleEntry("bmw_x5", "BMW", "X5", "xDrive40i 3.0L I6", FuelGrade.PREMIUM, 11.2, 8.7, 10.1, 0.95),

            // Buick / Cadillac
            CuratedVehicleEntry("buick_encore_gx", "Buick", "Encore GX", "1.3L Turbo AWD", FuelGrade.REGULAR, 9.0, 8.4, 8.7, 0.72, minYear = 2020),
            CuratedVehicleEntry("cadillac_xt5", "Cadillac", "XT5", "2.0L Turbo AWD", FuelGrade.REGULAR, 11.2, 8.7, 10.1, 0.85, minYear = 2017),

            // Chevrolet
            CuratedVehicleEntry("chevy_equinox", "Chevrolet", "Equinox", "1.5L Turbo AWD", FuelGrade.REGULAR, 9.8, 7.9, 9.0, 0.78),
            CuratedVehicleEntry("chevy_trax", "Chevrolet", "Trax", "1.2L Turbo Auto", FuelGrade.REGULAR, 8.4, 7.3, 7.9, 0.68),
            CuratedVehicleEntry("chevy_silverado", "Chevrolet", "Silverado 1500", "5.3L V8 4WD", FuelGrade.REGULAR, 14.9, 11.8, 13.5, 1.25),
            CuratedVehicleEntry("chevy_malibu", "Chevrolet", "Malibu", "1.5L Turbo CVT", FuelGrade.REGULAR, 8.6, 6.7, 7.7, 0.72),

            // Dodge / Chrysler / Jeep / Ram
            CuratedVehicleEntry("chrysler_pacifica", "Chrysler", "Pacifica", "3.6L V6 Auto", FuelGrade.REGULAR, 12.4, 8.4, 10.6, 0.95, minYear = 2017),
            CuratedVehicleEntry("dodge_durango", "Dodge", "Durango", "3.6L V6 AWD", FuelGrade.REGULAR, 13.1, 9.4, 11.4, 0.98),
            CuratedVehicleEntry("jeep_grand_cherokee", "Jeep", "Grand Cherokee", "3.6L V6 4x4", FuelGrade.REGULAR, 12.6, 9.2, 11.1, 0.96),
            CuratedVehicleEntry("jeep_wrangler", "Jeep", "Wrangler", "2.0L Turbo 4x4", FuelGrade.REGULAR, 11.8, 9.8, 10.9, 0.90),
            CuratedVehicleEntry("ram_1500", "Ram", "1500", "5.7L Hemi eTorque 4x4", FuelGrade.MID_GRADE, 13.8, 10.5, 12.4, 1.20),

            // Ford
            CuratedVehicleEntry("ford_f150_27", "Ford", "F-150", "2.7L EcoBoost 4x4", FuelGrade.REGULAR, 12.6, 9.8, 11.4, 1.05),
            CuratedVehicleEntry("ford_f150_hyb", "Ford", "F-150 PowerBoost", "3.5L Hybrid 4x4", FuelGrade.REGULAR, 9.8, 9.8, 9.8, 0.25, minYear = 2021),
            CuratedVehicleEntry("ford_escape", "Ford", "Escape", "1.5L EcoBoost AWD", FuelGrade.REGULAR, 9.0, 7.3, 8.3, 0.75),
            CuratedVehicleEntry("ford_escape_hyb", "Ford", "Escape Hybrid", "2.5L eCVT", FuelGrade.HYBRID, 5.6, 6.4, 6.0, 0.15, minYear = 2020),
            CuratedVehicleEntry("ford_maverick_hyb", "Ford", "Maverick", "2.5L Hybrid FWD", FuelGrade.HYBRID, 5.6, 7.1, 6.3, 0.15, minYear = 2022),
            CuratedVehicleEntry("ford_bronco_sport", "Ford", "Bronco Sport", "1.5L EcoBoost 4x4", FuelGrade.REGULAR, 9.4, 8.4, 9.0, 0.76, minYear = 2021),

            // GMC
            CuratedVehicleEntry("gmc_terrain", "GMC", "Terrain", "1.5L Turbo AWD", FuelGrade.REGULAR, 9.8, 8.4, 9.2, 0.78),
            CuratedVehicleEntry("gmc_sierra", "GMC", "Sierra 1500", "5.3L V8 4WD", FuelGrade.REGULAR, 14.9, 11.8, 13.5, 1.25),

            // Honda
            CuratedVehicleEntry("honda_civic_20", "Honda", "Civic", "2.0L CVT", FuelGrade.REGULAR, 7.7, 6.0, 6.9, 0.70),
            CuratedVehicleEntry("honda_civic_15t", "Honda", "Civic", "1.5L Turbo CVT", FuelGrade.REGULAR, 7.1, 5.6, 6.5, 0.65),
            CuratedVehicleEntry("honda_accord", "Honda", "Accord", "1.5L Turbo CVT", FuelGrade.REGULAR, 8.0, 6.4, 7.3, 0.72),
            CuratedVehicleEntry("honda_accord_hyb", "Honda", "Accord Hybrid", "2.0L eCVT", FuelGrade.HYBRID, 5.0, 5.3, 5.1, 0.15),
            CuratedVehicleEntry("honda_crv_15t", "Honda", "CR-V", "1.5L Turbo AWD", FuelGrade.REGULAR, 8.7, 7.3, 8.1, 0.75),
            CuratedVehicleEntry("honda_crv_hyb", "Honda", "CR-V Hybrid", "2.0L eCVT AWD", FuelGrade.HYBRID, 5.9, 6.9, 6.4, 0.15, minYear = 2020),
            CuratedVehicleEntry("honda_hrv", "Honda", "HR-V", "2.0L AWD CVT", FuelGrade.REGULAR, 9.4, 7.8, 8.7, 0.74),
            CuratedVehicleEntry("honda_pilot", "Honda", "Pilot", "3.5L V6 AWD", FuelGrade.REGULAR, 12.4, 9.4, 11.1, 0.95),
            CuratedVehicleEntry("honda_odyssey", "Honda", "Odyssey", "3.5L V6 10AT", FuelGrade.REGULAR, 12.2, 8.5, 10.6, 0.95),

            // Hyundai
            CuratedVehicleEntry("hyundai_elantra", "Hyundai", "Elantra", "2.0L IVT", FuelGrade.REGULAR, 7.3, 5.6, 6.5, 0.68),
            CuratedVehicleEntry("hyundai_elantra_hyb", "Hyundai", "Elantra Hybrid", "1.6L DCT", FuelGrade.HYBRID, 4.4, 4.1, 4.3, 0.14, minYear = 2021),
            CuratedVehicleEntry("hyundai_sonata", "Hyundai", "Sonata", "2.5L Auto", FuelGrade.REGULAR, 9.4, 6.5, 8.1, 0.78),
            CuratedVehicleEntry("hyundai_tucson", "Hyundai", "Tucson", "2.5L AWD", FuelGrade.REGULAR, 9.9, 8.1, 9.1, 0.80),
            CuratedVehicleEntry("hyundai_tucson_hyb", "Hyundai", "Tucson Hybrid", "1.6L Turbo AWD", FuelGrade.HYBRID, 6.3, 6.6, 6.4, 0.16, minYear = 2021),
            CuratedVehicleEntry("hyundai_santafe", "Hyundai", "Santa Fe", "2.5L Turbo AWD", FuelGrade.REGULAR, 11.6, 8.4, 10.2, 0.86),
            CuratedVehicleEntry("hyundai_kona", "Hyundai", "Kona", "2.0L AWD IVT", FuelGrade.REGULAR, 8.6, 7.3, 8.0, 0.74),

            // Kia
            CuratedVehicleEntry("kia_forte", "Kia", "Forte", "2.0L IVT", FuelGrade.REGULAR, 8.2, 6.0, 7.2, 0.68),
            CuratedVehicleEntry("kia_sportage", "Kia", "Sportage", "2.5L AWD", FuelGrade.REGULAR, 10.2, 8.4, 9.4, 0.82),
            CuratedVehicleEntry("kia_sportage_hyb", "Kia", "Sportage Hybrid", "1.6L Turbo AWD", FuelGrade.HYBRID, 6.1, 6.2, 6.2, 0.15, minYear = 2023),
            CuratedVehicleEntry("kia_sorento", "Kia", "Sorento", "2.5L Turbo AWD", FuelGrade.REGULAR, 10.7, 8.7, 9.8, 0.85),
            CuratedVehicleEntry("kia_telluride", "Kia", "Telluride", "3.8L V6 AWD", FuelGrade.REGULAR, 12.8, 9.8, 11.4, 0.98, minYear = 2020),

            // Lexus
            CuratedVehicleEntry("lexus_rx350h", "Lexus", "RX 350h", "2.5L Hybrid AWD", FuelGrade.PREMIUM, 6.3, 6.9, 6.5, 0.16, minYear = 2023),
            CuratedVehicleEntry("lexus_nx350h", "Lexus", "NX 350h", "2.5L Hybrid AWD", FuelGrade.PREMIUM, 5.7, 6.4, 6.0, 0.15, minYear = 2022),
            CuratedVehicleEntry("lexus_es300h", "Lexus", "ES 300h", "2.5L Hybrid", FuelGrade.REGULAR, 5.5, 5.3, 5.4, 0.15),

            // Mazda
            CuratedVehicleEntry("mazda3_25", "Mazda", "Mazda3", "2.5L Auto", FuelGrade.REGULAR, 8.9, 6.6, 7.8, 0.78),
            CuratedVehicleEntry("mazda_cx30", "Mazda", "CX-30", "2.5L AWD", FuelGrade.REGULAR, 9.0, 7.1, 8.1, 0.78, minYear = 2020),
            CuratedVehicleEntry("mazda_cx5", "Mazda", "CX-5", "2.5L AWD Auto", FuelGrade.REGULAR, 9.8, 7.9, 9.0, 0.82),
            CuratedVehicleEntry("mazda_cx50", "Mazda", "CX-50", "2.5L AWD Auto", FuelGrade.REGULAR, 9.7, 7.9, 8.9, 0.82, minYear = 2023),
            CuratedVehicleEntry("mazda_cx90", "Mazda", "CX-90", "3.3L Turbo I6 MHEV", FuelGrade.REGULAR, 9.9, 8.4, 9.3, 0.75, minYear = 2024),

            // Mercedes-Benz
            CuratedVehicleEntry("mb_c300", "Mercedes-Benz", "C 300", "2.0L Turbo 4MATIC", FuelGrade.PREMIUM, 9.9, 7.1, 8.6, 0.82),
            CuratedVehicleEntry("mb_glc300", "Mercedes-Benz", "GLC 300", "2.0L Turbo 4MATIC", FuelGrade.PREMIUM, 10.2, 7.6, 9.0, 0.85),

            // Mitsubishi / Mini
            CuratedVehicleEntry("mitsu_outlander", "Mitsubishi", "Outlander", "2.5L AWD CVT", FuelGrade.REGULAR, 9.7, 7.9, 8.9, 0.80),
            CuratedVehicleEntry("mini_cooper", "Mini", "Cooper", "1.5L Turbo Auto", FuelGrade.PREMIUM, 8.1, 6.1, 7.2, 0.65),

            // Nissan
            CuratedVehicleEntry("nissan_sentra", "Nissan", "Sentra", "2.0L CVT", FuelGrade.REGULAR, 8.0, 6.0, 7.1, 0.68),
            CuratedVehicleEntry("nissan_altima", "Nissan", "Altima", "2.5L AWD CVT", FuelGrade.REGULAR, 9.1, 6.5, 7.9, 0.76),
            CuratedVehicleEntry("nissan_rogue", "Nissan", "Rogue", "1.5L VC-Turbo AWD", FuelGrade.REGULAR, 8.3, 6.7, 7.6, 0.72),
            CuratedVehicleEntry("nissan_pathfinder", "Nissan", "Pathfinder", "3.5L V6 4WD", FuelGrade.REGULAR, 11.6, 9.3, 10.6, 0.94),

            // Subaru (complete lineup including 2023 Outback!)
            CuratedVehicleEntry("subaru_outback_25", "Subaru", "Outback", "2.5i Boxer AWD CVT", FuelGrade.REGULAR, 9.2, 7.3, 8.3, 0.80),
            CuratedVehicleEntry("subaru_outback_xt", "Subaru", "Outback", "XT / Wilderness 2.4L Turbo AWD", FuelGrade.REGULAR, 10.6, 8.1, 9.5, 0.88, minYear = 2020),
            CuratedVehicleEntry("subaru_forester", "Subaru", "Forester", "2.5L Boxer AWD CVT", FuelGrade.REGULAR, 9.0, 7.2, 8.2, 0.80),
            CuratedVehicleEntry("subaru_crosstrek_20", "Subaru", "Crosstrek", "2.0L Boxer AWD CVT", FuelGrade.REGULAR, 8.6, 7.0, 7.9, 0.74),
            CuratedVehicleEntry("subaru_crosstrek_25", "Subaru", "Crosstrek", "2.5L Sport / Limited AWD", FuelGrade.REGULAR, 8.9, 7.2, 8.1, 0.78, minYear = 2021),
            CuratedVehicleEntry("subaru_impreza", "Subaru", "Impreza", "2.0L Boxer AWD CVT", FuelGrade.REGULAR, 8.7, 6.9, 7.9, 0.74),
            CuratedVehicleEntry("subaru_legacy", "Subaru", "Legacy", "2.5L Boxer AWD CVT", FuelGrade.REGULAR, 8.7, 6.7, 7.8, 0.76),
            CuratedVehicleEntry("subaru_ascent", "Subaru", "Ascent", "2.4L Turbo AWD CVT", FuelGrade.REGULAR, 11.9, 9.4, 10.8, 0.92, minYear = 2019),
            CuratedVehicleEntry("subaru_wrx", "Subaru", "WRX", "2.4L Turbo AWD 6MT", FuelGrade.PREMIUM, 12.3, 9.0, 10.8, 0.88),

            // Toyota
            CuratedVehicleEntry("toyota_corolla", "Toyota", "Corolla", "2.0L CVT", FuelGrade.REGULAR, 7.4, 5.7, 6.7, 0.68),
            CuratedVehicleEntry("toyota_corolla_hyb", "Toyota", "Corolla Hybrid", "1.8L eCVT", FuelGrade.HYBRID, 4.4, 5.1, 4.7, 0.14, minYear = 2020),
            CuratedVehicleEntry("toyota_camry", "Toyota", "Camry", "2.5L 8AT", FuelGrade.REGULAR, 8.4, 6.1, 7.4, 0.76),
            CuratedVehicleEntry("toyota_camry_hyb", "Toyota", "Camry Hybrid", "2.5L eCVT", FuelGrade.HYBRID, 4.9, 5.0, 4.9, 0.15),
            CuratedVehicleEntry("toyota_prius", "Toyota", "Prius", "2.0L Hybrid eCVT", FuelGrade.HYBRID, 4.1, 4.2, 4.1, 0.12),
            CuratedVehicleEntry("toyota_rav4", "Toyota", "RAV4", "2.5L Auto AWD", FuelGrade.REGULAR, 8.8, 7.1, 8.0, 0.80),
            CuratedVehicleEntry("toyota_rav4_hyb", "Toyota", "RAV4 Hybrid", "2.5L AWD eCVT", FuelGrade.HYBRID, 5.8, 6.3, 6.0, 0.15),
            CuratedVehicleEntry("toyota_highlander_hyb", "Toyota", "Highlander Hybrid", "2.5L AWD eCVT", FuelGrade.HYBRID, 6.7, 6.8, 6.7, 0.18),
            CuratedVehicleEntry("toyota_tacoma", "Toyota", "Tacoma", "3.5L V6 4WD", FuelGrade.REGULAR, 13.0, 10.5, 11.9, 1.02),
            CuratedVehicleEntry("toyota_sienna", "Toyota", "Sienna", "2.5L Hybrid AWD", FuelGrade.HYBRID, 6.7, 6.5, 6.6, 0.18, minYear = 2021),

            // Volkswagen
            CuratedVehicleEntry("vw_jetta", "Volkswagen", "Jetta", "1.5L Turbo Auto", FuelGrade.REGULAR, 7.7, 5.7, 6.8, 0.68),
            CuratedVehicleEntry("vw_golf_gti", "Volkswagen", "Golf GTI", "2.0L Turbo DSG", FuelGrade.PREMIUM, 9.8, 7.0, 8.5, 0.78),
            CuratedVehicleEntry("vw_tiguan", "Volkswagen", "Tiguan", "2.0L Turbo 4MOTION", FuelGrade.REGULAR, 10.6, 8.0, 9.4, 0.84),
            CuratedVehicleEntry("vw_atlas", "Volkswagen", "Atlas", "2.0L Turbo 4MOTION", FuelGrade.REGULAR, 11.8, 9.2, 10.6, 0.92, minYear = 2018),

            // Volvo
            CuratedVehicleEntry("volvo_xc60", "Volvo", "XC60", "B5 Mild Hybrid AWD", FuelGrade.PREMIUM, 10.2, 7.9, 9.2, 0.72),
            CuratedVehicleEntry("volvo_xc90", "Volvo", "XC90", "B6 Mild Hybrid AWD", FuelGrade.PREMIUM, 11.7, 8.9, 10.4, 0.82),

            // Traveler Taxi / Rideshare Reference
            CuratedVehicleEntry("taxi_std", "Taxi / Rideshare", "Standard Sedan", "Traveler Estimator (~9.2 L/100km)", FuelGrade.REGULAR, 10.2, 7.4, 9.2, 0.85)
        )
    }
}
