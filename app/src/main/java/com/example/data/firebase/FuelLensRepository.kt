package com.example.data.firebase

import android.content.Context
import com.example.R
import com.example.domain.model.FillUpCalibration
import com.example.domain.model.FuelReceipt
import com.example.domain.model.SavedRoute
import com.example.domain.model.TripRecord
import com.example.domain.model.UserPreferences
import com.example.domain.model.VehicleProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class FuelLensRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    fun observeVehicles(userId: String): Flow<List<VehicleProfile>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val path = "users/$uid/vehicles"
        emitAll(
            db.collection("users").document(uid).collection("vehicles")
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        VehicleProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.primary }
                }
                .catch { error ->
                    logIfSignedInFirestoreError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observeTrips(userId: String): Flow<List<TripRecord>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val path = "users/$uid/trips"
        emitAll(
            db.collection("users").document(uid).collection("trips")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        TripRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logIfSignedInFirestoreError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observeFillUps(userId: String): Flow<List<FillUpCalibration>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val path = "users/$uid/fillups"
        emitAll(
            db.collection("users").document(uid).collection("fillups")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        FillUpCalibration::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logIfSignedInFirestoreError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observeReceipts(userId: String): Flow<List<FuelReceipt>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val path = "users/$uid/receipts"
        emitAll(
            db.collection("users").document(uid).collection("receipts")
                .orderBy("receiptDateEpochMs", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        FuelReceipt::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logIfSignedInFirestoreError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observePreferences(userId: String): Flow<UserPreferences?> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val path = "users/$uid/preferences/profile"
        emitAll(
            db.collection("users").document(uid).collection("preferences").document("profile")
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) null
                    else snap.toObject(
                        UserPreferences::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logIfSignedInFirestoreError(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    suspend fun ensureDefaultPreferences(userId: String): Result<Unit> {
        val path = "users/$userId/preferences/profile"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val docRef = db.collection("users").document(uid).collection("preferences").document("profile")
            val existing = docRef.get().await()
            if (!existing.exists()) {
                val defaults = UserPreferences(userId = uid)
                docRef.set(preferencesCreateMap(uid, defaults)).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun savePreferences(userId: String, prefs: UserPreferences): Result<Unit> {
        val path = "users/$userId/preferences/profile"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val docRef = db.collection("users").document(uid).collection("preferences").document("profile")
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) {
                docRef.set(preferencesCreateMap(uid, prefs)).await()
            } else {
                val updateMap = mapOf(
                    "accountType" to prefs.accountType,
                    "regionProfileId" to prefs.regionProfileId,
                    "distanceUnit" to prefs.distanceUnit,
                    "efficiencyUnit" to prefs.efficiencyUnit,
                    "fuelVolumeUnit" to prefs.fuelVolumeUnit,
                    "currencyCode" to prefs.currencyCode.take(6),
                    "currencySymbol" to prefs.currencySymbol.take(6),
                    "defaultFuelPricePerLitreLocal" to prefs.defaultFuelPricePerLitreLocal.coerceIn(0.0, 1000.0),
                    "preferredFuelGrade" to prefs.preferredFuelGrade,
                    "routePriority" to prefs.routePriority,
                    "avoidTolls" to prefs.avoidTolls,
                    "avoidHighways" to prefs.avoidHighways,
                    "avoidFerries" to prefs.avoidFerries,
                    "pinnedStationBrands" to prefs.pinnedStationBrands.take(15),
                    "brandFillCounts" to prefs.brandFillCounts,
                    "restrictToPreferredBrands" to prefs.restrictToPreferredBrands,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updateMap).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeSavedRoutes(userId: String): Flow<List<SavedRoute>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val path = "users/$uid/saved_routes"
        emitAll(
            db.collection("users").document(uid).collection("saved_routes")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        SavedRoute::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logIfSignedInFirestoreError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    suspend fun saveSavedRoute(userId: String, route: SavedRoute): Result<Unit> {
        val path = "users/$userId/saved_routes"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val colRef = db.collection("users").document(uid).collection("saved_routes")
            val validCustomId = route.id.takeIf { it.matches(Regex("^[a-zA-Z0-9_\\-]{1,128}$")) }
            val docRef = if (validCustomId != null) colRef.document(validCustomId) else colRef.document()
            val payload = mapOf(
                "userId" to uid,
                "name" to route.name.trim().ifBlank { "${route.originLabel} -> ${route.destinationLabel}" }.take(80),
                "originLabel" to route.originLabel.trim().ifBlank { "Origin" }.take(200),
                "originLat" to route.originLat.coerceIn(-90.0, 90.0),
                "originLon" to route.originLon.coerceIn(-180.0, 180.0),
                "destinationLabel" to route.destinationLabel.trim().ifBlank { "Destination" }.take(200),
                "destinationLat" to route.destinationLat.coerceIn(-90.0, 90.0),
                "destinationLon" to route.destinationLon.coerceIn(-180.0, 180.0),
                "avoidTolls" to route.avoidTolls,
                "avoidHighways" to route.avoidHighways,
                "avoidFerries" to route.avoidFerries,
                "createdAtEpochMs" to (route.createdAtEpochMs.takeIf { it > 0L } ?: System.currentTimeMillis()),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteSavedRoute(userId: String, routeId: String): Result<Unit> {
        val path = "users/$userId/saved_routes/$routeId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            require(routeId.isNotBlank()) { "Saved route ID must not be blank" }
            db.collection("users").document(uid).collection("saved_routes").document(routeId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun addVehicle(
        userId: String,
        vehicle: VehicleProfile,
        existingVehicles: List<VehicleProfile>
    ): Result<String> {
        val path = "users/$userId/vehicles"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val colRef = db.collection("users").document(uid).collection("vehicles")
            val newDocRef = colRef.document()
            val batch = db.batch()
            if (vehicle.primary) {
                existingVehicles.filter { it.primary && it.id.isNotBlank() }.forEach { old ->
                    batch.update(
                        colRef.document(old.id),
                        mapOf("primary" to false, "updatedAt" to FieldValue.serverTimestamp())
                    )
                }
            }
            val payload = mapOf(
                "userId" to uid,
                "year" to vehicle.year.coerceIn(1980L, 2035L),
                "make" to vehicle.make.trim().take(60).ifBlank { "Custom" },
                "model" to vehicle.model.trim().take(80).ifBlank { "Vehicle" },
                "trim" to vehicle.trim.trim().take(100),
                "nickname" to vehicle.nickname.trim().take(50),
                "vehicleRole" to vehicle.vehicleRole,
                "fuelType" to vehicle.fuelType,
                "factoryCityLPer100Km" to vehicle.factoryCityLPer100Km.coerceIn(0.0, 50.0),
                "factoryHwyLPer100Km" to vehicle.factoryHwyLPer100Km.coerceIn(0.0, 50.0),
                "factoryCombinedLPer100Km" to vehicle.factoryCombinedLPer100Km.coerceIn(0.0, 50.0),
                "calibratedLPer100Km" to vehicle.calibratedLPer100Km.coerceIn(0.0, 50.0),
                "idleBurnLPerHour" to vehicle.idleBurnLPerHour.coerceIn(0.0, 10.0),
                "lastOdometerKm" to vehicle.lastOdometerKm.coerceIn(0.0, 2000000.0),
                "primary" to vehicle.primary,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            batch.set(newDocRef, payload)
            batch.commit().await()
            Result.success(newDocRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun setPrimaryVehicle(
        userId: String,
        targetVehicleId: String,
        allVehicles: List<VehicleProfile>
    ): Result<Unit> {
        val path = "users/$userId/vehicles/$targetVehicleId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val colRef = db.collection("users").document(uid).collection("vehicles")
            val batch = db.batch()
            allVehicles.filter { it.id.isNotBlank() }.forEach { v ->
                val shouldBePrimary = v.id == targetVehicleId
                if (v.primary != shouldBePrimary) {
                    batch.update(
                        colRef.document(v.id),
                        mapOf("primary" to shouldBePrimary, "updatedAt" to FieldValue.serverTimestamp())
                    )
                }
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateVehicleSpecs(
        userId: String,
        vehicleId: String,
        nickname: String,
        cityLPer100Km: Double,
        hwyLPer100Km: Double,
        calibratedLPer100Km: Double,
        idleBurnLPerHour: Double
    ): Result<Unit> {
        val path = "users/$userId/vehicles/$vehicleId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            require(vehicleId.isNotBlank()) { "Vehicle ID must not be blank" }
            db.collection("users").document(uid).collection("vehicles").document(vehicleId)
                .update(
                    mapOf(
                        "nickname" to nickname.trim().take(50),
                        "factoryCityLPer100Km" to cityLPer100Km.coerceIn(0.5, 50.0),
                        "factoryHwyLPer100Km" to hwyLPer100Km.coerceIn(0.5, 50.0),
                        "factoryCombinedLPer100Km" to calibratedLPer100Km.coerceIn(0.5, 50.0),
                        "calibratedLPer100Km" to calibratedLPer100Km.coerceIn(0.5, 50.0),
                        "idleBurnLPerHour" to idleBurnLPerHour.coerceIn(0.0, 10.0),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteVehicle(userId: String, vehicleId: String): Result<Unit> {
        val path = "users/$userId/vehicles/$vehicleId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("users").document(uid).collection("vehicles").document(vehicleId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun saveTrip(userId: String, trip: TripRecord): Result<Unit> {
        val path = "users/$userId/trips"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val colRef = db.collection("users").document(uid).collection("trips")
            val validCustomId = trip.id.takeIf { it.matches(Regex("^[a-zA-Z0-9_\\-]{1,128}$")) }
            val docRef = if (validCustomId != null) colRef.document(validCustomId) else colRef.document()
            val payload = mutableMapOf<String, Any>(
                "userId" to uid,
                "vehicleId" to trip.vehicleId.take(128).ifBlank { "default" },
                "vehicleLabel" to trip.vehicleLabel.take(140).ifBlank { "Vehicle" },
                "originLabel" to trip.originLabel.take(200).ifBlank { "Origin" },
                "destinationLabel" to trip.destinationLabel.take(200).ifBlank { "Destination" },
                "distanceKm" to trip.distanceKm.coerceIn(0.0, 50000.0),
                "durationSeconds" to trip.durationSeconds.coerceIn(0L, 864000L),
                "idleSeconds" to trip.idleSeconds.coerceIn(0L, 864000L),
                "fuelUsedLitres" to trip.fuelUsedLitres.coerceIn(0.0, 5000.0),
                "idleFuelLitres" to trip.idleFuelLitres.coerceIn(0.0, 1000.0),
                "fuelPricePerLitreLocal" to trip.fuelPricePerLitreLocal.coerceIn(0.0, 1000.0),
                "currencyCode" to trip.currencyCode.take(6).ifBlank { "CAD" },
                "totalCostLocal" to trip.totalCostLocal.coerceIn(0.0, 1000000.0),
                "effectiveLPer100Km" to trip.effectiveLPer100Km.coerceIn(0.0, 100.0),
                "tripNumber" to trip.tripNumber.coerceIn(0L, 1000000L),
                "schemaVersion" to trip.schemaVersion.coerceIn(1, 100),
                "createdAtEpochMs" to (trip.effectiveTimestampMs.takeIf { it > 0L } ?: System.currentTimeMillis()),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (trip.plannedRouteLabel.isNotBlank()) {
                payload["plannedRouteLabel"] = trip.plannedRouteLabel.take(140)
            }
            trip.estimatedDistanceKm?.let {
                payload["estimatedDistanceKm"] = it.coerceIn(0.0, 50000.0)
            }
            trip.estimatedDurationSeconds?.let {
                payload["estimatedDurationSeconds"] = it.coerceIn(0L, 864000L)
            }
            trip.estimatedCostLocal?.let {
                payload["estimatedCostLocal"] = it.coerceIn(0.0, 1000000.0)
            }
            if (trip.routePointsEncoded.isNotBlank()) {
                payload["routePointsEncoded"] = trip.routePointsEncoded.take(4000)
            }
            if (trip.startedAtEpochMs > 0L) {
                payload["startedAtEpochMs"] = trip.startedAtEpochMs
            }
            if (trip.endedAtEpochMs > 0L) {
                payload["endedAtEpochMs"] = trip.endedAtEpochMs
            }
            trip.plannedDepartureEpochMs?.takeIf { it > 0L }?.let {
                payload["plannedDepartureEpochMs"] = it
            }
            trip.plannedArrivalEpochMs?.takeIf { it > 0L }?.let {
                payload["plannedArrivalEpochMs"] = it
            }
            if (trip.failSafeNote.isNotBlank()) {
                payload["failSafeNote"] = trip.failSafeNote.take(300)
            }
            if (trip.wasFailSafeAdjusted) {
                payload["wasFailSafeAdjusted"] = true
            }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteTrip(userId: String, tripId: String): Result<Unit> {
        val path = "users/$userId/trips/$tripId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            require(tripId.isNotBlank()) { "Trip ID must not be blank" }
            db.collection("users").document(uid).collection("trips").document(tripId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun updateTripsFuelRate(userId: String, updatedTrips: List<TripRecord>): Result<Unit> {
        if (updatedTrips.isEmpty()) return Result.success(Unit)
        val path = "users/$userId/trips"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val colRef = db.collection("users").document(uid).collection("trips")
            // Firestore batches support up to 500 writes; chunk defensively at 400.
            updatedTrips.filter { it.id.isNotBlank() }.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { trip ->
                    val updatePayload = mutableMapOf<String, Any>(
                        "fuelPricePerLitreLocal" to trip.fuelPricePerLitreLocal.coerceIn(0.0, 1000.0),
                        "totalCostLocal" to trip.totalCostLocal.coerceIn(0.0, 1000000.0),
                        "currencyCode" to trip.currencyCode.take(6).ifBlank { "CAD" },
                        "wasFailSafeAdjusted" to trip.wasFailSafeAdjusted,
                        "failSafeNote" to trip.failSafeNote.take(300),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    batch.update(colRef.document(trip.id), updatePayload)
                }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun saveReceipt(userId: String, receipt: FuelReceipt): Result<Unit> {
        val path = "users/$userId/receipts"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val colRef = db.collection("users").document(uid).collection("receipts")
            val validCustomId = receipt.id.takeIf { it.matches(Regex("^[a-zA-Z0-9_\\-]{1,128}$")) }
            val docRef = if (validCustomId != null) colRef.document(validCustomId) else colRef.document()
            val payload = mutableMapOf<String, Any>(
                "userId" to uid,
                "stationName" to receipt.stationName.trim().take(120),
                "normalizedStationBrand" to receipt.normalizedStationBrand.trim().take(60),
                "pricePerLitreLocal" to receipt.pricePerLitreLocal.coerceIn(0.01, 1000.0),
                "displayUnitPrice" to receipt.displayUnitPrice.coerceIn(0.01, 4000.0),
                "volumeUnit" to receipt.volumeUnit,
                "currencyCode" to receipt.currencyCode.take(6).ifBlank { "CAD" },
                "receiptDateEpochMs" to (receipt.effectiveReceiptDateMs.takeIf { it > 0L } ?: System.currentTimeMillis()),
                "appliedTripCount" to receipt.appliedTripCount.coerceIn(0, 100000),
                "source" to receipt.source,
                "notes" to receipt.notes.trim().take(300),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            receipt.fuelVolumeLitres?.let {
                payload["fuelVolumeLitres"] = it.coerceIn(0.0, 500.0)
            }
            receipt.totalPaidLocal?.let {
                payload["totalPaidLocal"] = it.coerceIn(0.0, 1000000.0)
            }
            receipt.appliedFromEpochMs?.let {
                payload["appliedFromEpochMs"] = it.coerceAtLeast(0L)
            }
            receipt.appliedToEpochMs?.let {
                payload["appliedToEpochMs"] = it.coerceAtLeast(0L)
            }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateReceiptAppliedRange(
        userId: String,
        receiptId: String,
        appliedFromEpochMs: Long,
        appliedToEpochMs: Long,
        appliedTripCount: Int
    ): Result<Unit> {
        val path = "users/$userId/receipts/$receiptId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            require(receiptId.isNotBlank()) { "Receipt ID must not be blank" }
            db.collection("users").document(uid).collection("receipts").document(receiptId)
                .update(
                    mapOf(
                        "appliedFromEpochMs" to appliedFromEpochMs.coerceAtLeast(0L),
                        "appliedToEpochMs" to appliedToEpochMs.coerceAtLeast(0L),
                        "appliedTripCount" to appliedTripCount.coerceIn(0, 100000),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteReceipt(userId: String, receiptId: String): Result<Unit> {
        val path = "users/$userId/receipts/$receiptId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            require(receiptId.isNotBlank()) { "Receipt ID must not be blank" }
            db.collection("users").document(uid).collection("receipts").document(receiptId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun saveFillUpAndUpdateVehicle(
        userId: String,
        fillUp: FillUpCalibration,
        updatedCalibratedLPer100Km: Double,
        updatedOdometerKm: Double
    ): Result<Unit> {
        val path = "users/$userId/fillups"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val userDoc = db.collection("users").document(uid)
            val fillDoc = userDoc.collection("fillups").document()
            val vehDoc = userDoc.collection("vehicles").document(fillUp.vehicleId)

            val batch = db.batch()
            val fillPayload = mapOf(
                "userId" to uid,
                "vehicleId" to fillUp.vehicleId.take(128),
                "odometerKm" to fillUp.odometerKm.coerceIn(0.0, 2000000.0),
                "litres" to fillUp.litres.coerceIn(0.1, 500.0),
                "pricePerLitreLocal" to fillUp.pricePerLitreLocal.coerceIn(0.0, 1000.0),
                "currencyCode" to fillUp.currencyCode.take(6).ifBlank { "CAD" },
                "totalPaidLocal" to fillUp.totalPaidLocal.coerceIn(0.0, 1000000.0),
                "stationName" to fillUp.stationName.take(120),
                "normalizedStationBrand" to fillUp.normalizedStationBrand.take(60),
                "computedLPer100Km" to fillUp.computedLPer100Km.coerceIn(0.0, 60.0),
                "source" to fillUp.source,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            batch.set(fillDoc, fillPayload)
            batch.update(
                vehDoc,
                mapOf(
                    "calibratedLPer100Km" to updatedCalibratedLPer100Km.coerceIn(0.0, 50.0),
                    "lastOdometerKm" to updatedOdometerKm.coerceIn(0.0, 2000000.0),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private fun preferencesCreateMap(uid: String, prefs: UserPreferences): Map<String, Any> = mapOf(
        "userId" to uid,
        "accountType" to prefs.accountType,
        "regionProfileId" to prefs.regionProfileId,
        "distanceUnit" to prefs.distanceUnit,
        "efficiencyUnit" to prefs.efficiencyUnit,
        "fuelVolumeUnit" to prefs.fuelVolumeUnit,
        "currencyCode" to prefs.currencyCode.take(6),
        "currencySymbol" to prefs.currencySymbol.take(6),
        "defaultFuelPricePerLitreLocal" to prefs.defaultFuelPricePerLitreLocal.coerceIn(0.0, 1000.0),
        "preferredFuelGrade" to prefs.preferredFuelGrade,
        "routePriority" to prefs.routePriority,
        "avoidTolls" to prefs.avoidTolls,
        "avoidHighways" to prefs.avoidHighways,
        "avoidFerries" to prefs.avoidFerries,
        "pinnedStationBrands" to prefs.pinnedStationBrands.take(15),
        "brandFillCounts" to prefs.brandFillCounts,
        "restrictToPreferredBrands" to prefs.restrictToPreferredBrands,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    private fun logIfSignedInFirestoreError(
        error: Throwable,
        op: OperationType,
        path: String,
        uid: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return
        val ex = firestoreError ?: (error as? Exception)
        if (ex != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(ex, op, path)
        }
    }
}
