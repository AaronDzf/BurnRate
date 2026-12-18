package com.example.data.trips

import com.example.data.firebase.FuelLensRepository
import com.example.domain.model.TripRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Modular contract for persistent Trips storage.
 * Decouples UI/ViewModel from the underlying SQLite table & cloud sync implementation.
 */
interface TripStore {
    fun observeLocalTrips(ownerKey: String): Flow<List<TripRecord>>
    suspend fun nextTripNumber(ownerKey: String): Long
    suspend fun saveTrip(userId: String?, trip: TripRecord): Result<TripRecord>
    suspend fun updateTrips(userId: String?, updatedTrips: List<TripRecord>): Result<Int>
    suspend fun deleteTrip(userId: String?, tripId: String): Result<Unit>
    suspend fun syncFromCloud(userId: String, remoteTrips: List<TripRecord>)
}

/**
 * Hybrid Trips Repository:
 * - Persists every trip in the local Room SQLite table (`trips_table`) with explicit columns,
 *   sequential trip numbers, and schema versioning so trips survive restarts & app upgrades
 *   (both in Guest mode and signed-in mode).
 * - Syncs trips bidirectionally with Cloud Firestore whenever the user is signed in with Google.
 */
class HybridTripStorageRepository(
    private val tripDao: TripDao,
    private val cloudRepository: FuelLensRepository
) : TripStore {

    companion object {
        const val GUEST_OWNER_KEY = "guest"
    }

    override fun observeLocalTrips(ownerKey: String): Flow<List<TripRecord>> {
        return tripDao.observeTripsForUser(ownerKey).map { entities ->
            entities.mapIndexed { idx, entity ->
                val domain = entity.toDomain()
                if (domain.tripNumber > 0L) {
                    domain
                } else {
                    domain.copy(tripNumber = (entities.size - idx).toLong())
                }
            }
        }
    }

    override suspend fun nextTripNumber(ownerKey: String): Long {
        val currentMax = tripDao.getMaxTripNumber(ownerKey) ?: 0L
        return currentMax + 1L
    }

    override suspend fun saveTrip(userId: String?, trip: TripRecord): Result<TripRecord> {
        val ownerKey = userId ?: GUEST_OWNER_KEY
        val nowMs = trip.effectiveTimestampMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        val stableId = trip.id.ifBlank { "trip_${nowMs}_${(100..999).random()}" }
        val assignedNumber = if (trip.tripNumber > 0L) trip.tripNumber else nextTripNumber(ownerKey)

        val finalized = trip.copy(
            id = stableId,
            tripNumber = assignedNumber,
            schemaVersion = TripRecord.CURRENT_SCHEMA_VERSION,
            userId = userId.orEmpty(),
            createdAtEpochMs = nowMs
        )

        // 1. Always write to the versioned local SQLite table first
        tripDao.upsertTrip(TripEntity.fromDomain(finalized, ownerKey, assignedNumber))

        // 2. If signed in, mirror to Cloud Firestore using the same stable document ID
        if (userId != null) {
            val cloudRes = cloudRepository.saveTrip(userId, finalized)
            if (cloudRes.isFailure) {
                return Result.failure(cloudRes.exceptionOrNull() ?: IllegalStateException("Cloud sync failed"))
            }
        }
        return Result.success(finalized)
    }

    override suspend fun updateTrips(userId: String?, updatedTrips: List<TripRecord>): Result<Int> {
        if (updatedTrips.isEmpty()) return Result.success(0)
        val ownerKey = userId ?: GUEST_OWNER_KEY
        val entities = updatedTrips.map { trip ->
            TripEntity.fromDomain(trip, ownerKey, trip.tripNumber)
        }
        // 1. Update local Room table immediately
        tripDao.upsertTrips(entities)
        // 2. Mirror fuel-rate/cost updates to Cloud Firestore if signed in
        if (userId != null) {
            val cloudRes = cloudRepository.updateTripsFuelRate(userId, updatedTrips)
            if (cloudRes.isFailure) {
                return Result.failure(cloudRes.exceptionOrNull() ?: IllegalStateException("Cloud update failed"))
            }
        }
        return Result.success(updatedTrips.size)
    }

    override suspend fun deleteTrip(userId: String?, tripId: String): Result<Unit> {
        if (tripId.isBlank()) return Result.success(Unit)
        val ownerKey = userId ?: GUEST_OWNER_KEY
        // 1. Delete from local Room table immediately
        tripDao.deleteTripById(ownerKey, tripId)
        // 2. Delete from Cloud Firestore if signed in
        if (userId != null) {
            return cloudRepository.deleteTrip(userId, tripId)
        }
        return Result.success(Unit)
    }

    override suspend fun syncFromCloud(userId: String, remoteTrips: List<TripRecord>) {
        if (remoteTrips.isEmpty()) {
            tripDao.deleteAllForUser(userId)
            return
        }
        // Assign deterministic chronological trip numbers for legacy v1 cloud trips lacking tripNumber
        val chronological = remoteTrips.sortedBy { it.effectiveTimestampMs }
        var runningMax = chronological.maxOfOrNull { it.tripNumber } ?: 0L
        val entities = chronological.mapIndexed { idx, trip ->
            val number = if (trip.tripNumber > 0L) {
                trip.tripNumber
            } else {
                val candidate = (idx + 1).toLong()
                if (candidate > runningMax) runningMax = candidate
                candidate
            }
            TripEntity.fromDomain(trip, userId, number)
        }
        tripDao.upsertTrips(entities)
        tripDao.pruneMissingTrips(userId, entities.map { it.id })
    }
}
