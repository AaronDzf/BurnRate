package com.example.data.trips

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.domain.model.FuelReceipt
import com.example.domain.model.SavedRoute
import com.example.domain.model.TripRecord
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject

/**
 * Relational table storing BurnRate trips, receipts, and saved routes across app versions.
 * Explicit column names + schema_version + extra_metadata_json allow non-destructive migrations
 * as future analytics and features are added.
 */
@Entity(
    tableName = "trips_table",
    indices = [
        Index(value = ["user_id", "created_at_epoch_ms"]),
        Index(value = ["user_id", "trip_number"])
    ]
)
data class TripEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "trip_number")
    val tripNumber: Long,
    @ColumnInfo(name = "schema_version")
    val schemaVersion: Int = TripRecord.CURRENT_SCHEMA_VERSION,
    @ColumnInfo(name = "user_id")
    val userId: String,
    @ColumnInfo(name = "vehicle_id")
    val vehicleId: String,
    @ColumnInfo(name = "vehicle_label")
    val vehicleLabel: String,
    @ColumnInfo(name = "origin_label")
    val originLabel: String,
    @ColumnInfo(name = "destination_label")
    val destinationLabel: String,
    @ColumnInfo(name = "distance_km")
    val distanceKm: Double,
    @ColumnInfo(name = "duration_seconds")
    val durationSeconds: Long,
    @ColumnInfo(name = "idle_seconds")
    val idleSeconds: Long,
    @ColumnInfo(name = "fuel_used_litres")
    val fuelUsedLitres: Double,
    @ColumnInfo(name = "idle_fuel_litres")
    val idleFuelLitres: Double,
    @ColumnInfo(name = "fuel_price_per_litre_local")
    val fuelPricePerLitreLocal: Double,
    @ColumnInfo(name = "currency_code")
    val currencyCode: String,
    @ColumnInfo(name = "total_cost_local")
    val totalCostLocal: Double,
    @ColumnInfo(name = "effective_l_per_100km")
    val effectiveLPer100Km: Double,
    @ColumnInfo(name = "planned_route_label")
    val plannedRouteLabel: String = "",
    @ColumnInfo(name = "estimated_distance_km")
    val estimatedDistanceKm: Double? = null,
    @ColumnInfo(name = "estimated_duration_seconds")
    val estimatedDurationSeconds: Long? = null,
    @ColumnInfo(name = "estimated_cost_local")
    val estimatedCostLocal: Double? = null,
    @ColumnInfo(name = "route_points_encoded")
    val routePointsEncoded: String = "",
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "extra_metadata_json")
    val extraMetadataJson: String = "{}"
) {
    fun toDomain(): TripRecord {
        val meta = runCatching { JSONObject(extraMetadataJson.ifBlank { "{}" }) }.getOrNull()
        return TripRecord(
            id = id,
            tripNumber = tripNumber,
            schemaVersion = schemaVersion,
            userId = userId,
            vehicleId = vehicleId,
            vehicleLabel = vehicleLabel,
            originLabel = originLabel,
            destinationLabel = destinationLabel,
            distanceKm = distanceKm,
            durationSeconds = durationSeconds,
            idleSeconds = idleSeconds,
            fuelUsedLitres = fuelUsedLitres,
            idleFuelLitres = idleFuelLitres,
            fuelPricePerLitreLocal = fuelPricePerLitreLocal,
            currencyCode = currencyCode,
            totalCostLocal = totalCostLocal,
            effectiveLPer100Km = effectiveLPer100Km,
            plannedRouteLabel = plannedRouteLabel,
            estimatedDistanceKm = estimatedDistanceKm,
            estimatedDurationSeconds = estimatedDurationSeconds,
            estimatedCostLocal = estimatedCostLocal,
            routePointsEncoded = routePointsEncoded,
            createdAtEpochMs = createdAtEpochMs,
            startedAtEpochMs = meta?.optLong("startedAtEpochMs", 0L) ?: 0L,
            endedAtEpochMs = meta?.optLong("endedAtEpochMs", 0L) ?: 0L,
            plannedDepartureEpochMs = meta?.optLong("plannedDepartureEpochMs", -1L)?.takeIf { it > 0L },
            plannedArrivalEpochMs = meta?.optLong("plannedArrivalEpochMs", -1L)?.takeIf { it > 0L },
            failSafeNote = meta?.optString("failSafeNote", "").orEmpty(),
            wasFailSafeAdjusted = meta?.optBoolean("wasFailSafeAdjusted", false) ?: false
        )
    }

    companion object {
        fun fromDomain(record: TripRecord, ownerKey: String, assignedTripNumber: Long): TripEntity {
            val metaJson = JSONObject().apply {
                if (record.startedAtEpochMs > 0L) put("startedAtEpochMs", record.startedAtEpochMs)
                if (record.endedAtEpochMs > 0L) put("endedAtEpochMs", record.endedAtEpochMs)
                record.plannedDepartureEpochMs?.takeIf { it > 0L }?.let { put("plannedDepartureEpochMs", it) }
                record.plannedArrivalEpochMs?.takeIf { it > 0L }?.let { put("plannedArrivalEpochMs", it) }
                if (record.failSafeNote.isNotBlank()) put("failSafeNote", record.failSafeNote.take(300))
                if (record.wasFailSafeAdjusted) put("wasFailSafeAdjusted", true)
            }.toString()
            return TripEntity(
                id = record.id,
                tripNumber = if (record.tripNumber > 0L) record.tripNumber else assignedTripNumber,
                schemaVersion = record.schemaVersion.coerceAtLeast(1),
                userId = ownerKey,
                vehicleId = record.vehicleId,
                vehicleLabel = record.vehicleLabel,
                originLabel = record.originLabel,
                destinationLabel = record.destinationLabel,
                distanceKm = record.distanceKm,
                durationSeconds = record.durationSeconds,
                idleSeconds = record.idleSeconds,
                fuelUsedLitres = record.fuelUsedLitres,
                idleFuelLitres = record.idleFuelLitres,
                fuelPricePerLitreLocal = record.fuelPricePerLitreLocal,
                currencyCode = record.currencyCode,
                totalCostLocal = record.totalCostLocal,
                effectiveLPer100Km = record.effectiveLPer100Km,
                plannedRouteLabel = record.plannedRouteLabel,
                estimatedDistanceKm = record.estimatedDistanceKm,
                estimatedDurationSeconds = record.estimatedDurationSeconds,
                estimatedCostLocal = record.estimatedCostLocal,
                routePointsEncoded = record.routePointsEncoded,
                createdAtEpochMs = record.effectiveTimestampMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                extraMetadataJson = metaJson
            )
        }
    }
}

@Dao
interface TripDao {
    @Query("SELECT * FROM trips_table WHERE user_id = :userId ORDER BY created_at_epoch_ms DESC, trip_number DESC")
    fun observeTripsForUser(userId: String): Flow<List<TripEntity>>

    @Query("SELECT MAX(trip_number) FROM trips_table WHERE user_id = :userId")
    suspend fun getMaxTripNumber(userId: String): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrip(trip: TripEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrips(trips: List<TripEntity>)

    @Query("DELETE FROM trips_table WHERE user_id = :userId AND id = :tripId")
    suspend fun deleteTripById(userId: String, tripId: String)

    @Query("DELETE FROM trips_table WHERE user_id = :userId AND id NOT IN (:retainedIds)")
    suspend fun pruneMissingTrips(userId: String, retainedIds: List<String>)

    @Query("DELETE FROM trips_table WHERE user_id = :userId")
    suspend fun deleteAllForUser(userId: String)
}

@Entity(
    tableName = "receipts_table",
    indices = [
        Index(value = ["user_id", "receipt_date_epoch_ms"])
    ]
)
data class ReceiptEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "user_id")
    val userId: String,
    @ColumnInfo(name = "station_name")
    val stationName: String,
    @ColumnInfo(name = "normalized_station_brand")
    val normalizedStationBrand: String,
    @ColumnInfo(name = "price_per_litre_local")
    val pricePerLitreLocal: Double,
    @ColumnInfo(name = "display_unit_price")
    val displayUnitPrice: Double,
    @ColumnInfo(name = "volume_unit")
    val volumeUnit: String,
    @ColumnInfo(name = "fuel_volume_litres")
    val fuelVolumeLitres: Double? = null,
    @ColumnInfo(name = "total_paid_local")
    val totalPaidLocal: Double? = null,
    @ColumnInfo(name = "currency_code")
    val currencyCode: String,
    @ColumnInfo(name = "receipt_date_epoch_ms")
    val receiptDateEpochMs: Long,
    @ColumnInfo(name = "applied_from_epoch_ms")
    val appliedFromEpochMs: Long? = null,
    @ColumnInfo(name = "applied_to_epoch_ms")
    val appliedToEpochMs: Long? = null,
    @ColumnInfo(name = "applied_trip_count")
    val appliedTripCount: Int = 0,
    @ColumnInfo(name = "source")
    val source: String,
    @ColumnInfo(name = "notes")
    val notes: String = ""
) {
    fun toDomain(): FuelReceipt = FuelReceipt(
        id = id,
        userId = userId,
        stationName = stationName,
        normalizedStationBrand = normalizedStationBrand,
        pricePerLitreLocal = pricePerLitreLocal,
        displayUnitPrice = displayUnitPrice,
        volumeUnit = volumeUnit,
        fuelVolumeLitres = fuelVolumeLitres,
        totalPaidLocal = totalPaidLocal,
        currencyCode = currencyCode,
        receiptDateEpochMs = receiptDateEpochMs,
        appliedFromEpochMs = appliedFromEpochMs,
        appliedToEpochMs = appliedToEpochMs,
        appliedTripCount = appliedTripCount,
        source = source,
        notes = notes
    )

    companion object {
        fun fromDomain(receipt: FuelReceipt, ownerKey: String): ReceiptEntity = ReceiptEntity(
            id = receipt.id,
            userId = ownerKey,
            stationName = receipt.stationName,
            normalizedStationBrand = receipt.normalizedStationBrand,
            pricePerLitreLocal = receipt.pricePerLitreLocal,
            displayUnitPrice = receipt.displayUnitPrice,
            volumeUnit = receipt.volumeUnit,
            fuelVolumeLitres = receipt.fuelVolumeLitres,
            totalPaidLocal = receipt.totalPaidLocal,
            currencyCode = receipt.currencyCode,
            receiptDateEpochMs = receipt.effectiveReceiptDateMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
            appliedFromEpochMs = receipt.appliedFromEpochMs,
            appliedToEpochMs = receipt.appliedToEpochMs,
            appliedTripCount = receipt.appliedTripCount,
            source = receipt.source,
            notes = receipt.notes
        )
    }
}

@Dao
interface ReceiptDao {
    @Query("SELECT * FROM receipts_table WHERE user_id = :userId ORDER BY receipt_date_epoch_ms DESC")
    fun observeReceiptsForUser(userId: String): Flow<List<ReceiptEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReceipt(receipt: ReceiptEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReceipts(receipts: List<ReceiptEntity>)

    @Query("DELETE FROM receipts_table WHERE user_id = :userId AND id = :receiptId")
    suspend fun deleteReceiptById(userId: String, receiptId: String)

    @Query("DELETE FROM receipts_table WHERE user_id = :userId AND id NOT IN (:retainedIds)")
    suspend fun pruneMissingReceipts(userId: String, retainedIds: List<String>)

    @Query("DELETE FROM receipts_table WHERE user_id = :userId")
    suspend fun deleteAllForUser(userId: String)
}

@Entity(
    tableName = "saved_routes_table",
    indices = [
        Index(value = ["user_id", "created_at_epoch_ms"])
    ]
)
data class SavedRouteEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "user_id")
    val userId: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "origin_label")
    val originLabel: String,
    @ColumnInfo(name = "origin_lat")
    val originLat: Double,
    @ColumnInfo(name = "origin_lon")
    val originLon: Double,
    @ColumnInfo(name = "destination_label")
    val destinationLabel: String,
    @ColumnInfo(name = "destination_lat")
    val destinationLat: Double,
    @ColumnInfo(name = "destination_lon")
    val destinationLon: Double,
    @ColumnInfo(name = "avoid_tolls")
    val avoidTolls: Boolean = false,
    @ColumnInfo(name = "avoid_highways")
    val avoidHighways: Boolean = false,
    @ColumnInfo(name = "avoid_ferries")
    val avoidFerries: Boolean = false,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long = 0L
) {
    fun toDomain(): SavedRoute = SavedRoute(
        id = id,
        userId = userId,
        name = name,
        originLabel = originLabel,
        originLat = originLat,
        originLon = originLon,
        destinationLabel = destinationLabel,
        destinationLat = destinationLat,
        destinationLon = destinationLon,
        avoidTolls = avoidTolls,
        avoidHighways = avoidHighways,
        avoidFerries = avoidFerries,
        createdAtEpochMs = createdAtEpochMs
    )

    companion object {
        fun fromDomain(route: SavedRoute, ownerKey: String): SavedRouteEntity = SavedRouteEntity(
            id = route.id,
            userId = ownerKey,
            name = route.name,
            originLabel = route.originLabel,
            originLat = route.originLat,
            originLon = route.originLon,
            destinationLabel = route.destinationLabel,
            destinationLat = route.destinationLat,
            destinationLon = route.destinationLon,
            avoidTolls = route.avoidTolls,
            avoidHighways = route.avoidHighways,
            avoidFerries = route.avoidFerries,
            createdAtEpochMs = route.createdAtEpochMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        )
    }
}

@Dao
interface SavedRouteDao {
    @Query("SELECT * FROM saved_routes_table WHERE user_id = :userId ORDER BY created_at_epoch_ms DESC")
    fun observeSavedRoutesForUser(userId: String): Flow<List<SavedRouteEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSavedRoute(route: SavedRouteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSavedRoutes(routes: List<SavedRouteEntity>)

    @Query("DELETE FROM saved_routes_table WHERE user_id = :userId AND id = :routeId")
    suspend fun deleteSavedRouteById(userId: String, routeId: String)

    @Query("DELETE FROM saved_routes_table WHERE user_id = :userId AND id NOT IN (:retainedIds)")
    suspend fun pruneMissingSavedRoutes(userId: String, retainedIds: List<String>)

    @Query("DELETE FROM saved_routes_table WHERE user_id = :userId")
    suspend fun deleteAllForUser(userId: String)
}

@Database(
    entities = [TripEntity::class, ReceiptEntity::class, SavedRouteEntity::class],
    version = 3,
    exportSchema = false
)
abstract class FuelLensLocalDatabase : RoomDatabase() {
    abstract fun tripDao(): TripDao
    abstract fun receiptDao(): ReceiptDao
    abstract fun savedRouteDao(): SavedRouteDao

    companion object {
        private const val DB_NAME = "fuellens_trips_v1.db"

        /**
         * Explicit non-destructive Room migration adding receipts_table while preserving all saved trips.
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `receipts_table` (
                        `id` TEXT NOT NULL,
                        `user_id` TEXT NOT NULL,
                        `station_name` TEXT NOT NULL,
                        `normalized_station_brand` TEXT NOT NULL,
                        `price_per_litre_local` REAL NOT NULL,
                        `display_unit_price` REAL NOT NULL,
                        `volume_unit` TEXT NOT NULL,
                        `fuel_volume_litres` REAL,
                        `total_paid_local` REAL,
                        `currency_code` TEXT NOT NULL,
                        `receipt_date_epoch_ms` INTEGER NOT NULL,
                        `applied_from_epoch_ms` INTEGER,
                        `applied_to_epoch_ms` INTEGER,
                        `applied_trip_count` INTEGER NOT NULL,
                        `source` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_receipts_table_user_id_receipt_date_epoch_ms` ON `receipts_table` (`user_id`, `receipt_date_epoch_ms`)"
                )
            }
        }

        /**
         * Explicit non-destructive Room migration adding saved_routes_table while preserving trips & receipts.
         */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_routes_table` (
                        `id` TEXT NOT NULL,
                        `user_id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `origin_label` TEXT NOT NULL,
                        `origin_lat` REAL NOT NULL,
                        `origin_lon` REAL NOT NULL,
                        `destination_label` TEXT NOT NULL,
                        `destination_lat` REAL NOT NULL,
                        `destination_lon` REAL NOT NULL,
                        `avoid_tolls` INTEGER NOT NULL DEFAULT 0,
                        `avoid_highways` INTEGER NOT NULL DEFAULT 0,
                        `avoid_ferries` INTEGER NOT NULL DEFAULT 0,
                        `created_at_epoch_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_saved_routes_table_user_id_created_at_epoch_ms` ON `saved_routes_table` (`user_id`, `created_at_epoch_ms`)"
                )
            }
        }

        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3)

        @Volatile
        private var instance: FuelLensLocalDatabase? = null

        fun getInstance(context: Context): FuelLensLocalDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    FuelLensLocalDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(*MIGRATIONS)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
