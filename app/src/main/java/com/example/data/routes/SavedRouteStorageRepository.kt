package com.example.data.routes

import com.example.data.firebase.FuelLensRepository
import com.example.data.trips.HybridTripStorageRepository
import com.example.data.trips.SavedRouteDao
import com.example.data.trips.SavedRouteEntity
import com.example.domain.model.SavedRoute
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Modular contract for persistent custom Saved Routes (A -> B).
 * Works offline in Guest mode via Room `saved_routes_table` and syncs with Cloud Firestore when signed in.
 */
interface SavedRouteStore {
    fun observeLocalSavedRoutes(ownerKey: String): Flow<List<SavedRoute>>
    suspend fun saveSavedRoute(userId: String?, route: SavedRoute): Result<SavedRoute>
    suspend fun deleteSavedRoute(userId: String?, routeId: String): Result<Unit>
    suspend fun syncFromCloud(userId: String, remoteRoutes: List<SavedRoute>)
}

class HybridSavedRouteStorageRepository(
    private val savedRouteDao: SavedRouteDao,
    private val cloudRepository: FuelLensRepository
) : SavedRouteStore {

    override fun observeLocalSavedRoutes(ownerKey: String): Flow<List<SavedRoute>> {
        return savedRouteDao.observeSavedRoutesForUser(ownerKey).map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override suspend fun saveSavedRoute(userId: String?, route: SavedRoute): Result<SavedRoute> {
        val ownerKey = userId ?: HybridTripStorageRepository.GUEST_OWNER_KEY
        val nowMs = route.createdAtEpochMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        val stableId = route.id.ifBlank { "route_${nowMs}_${(100..999).random()}" }
        val finalized = route.copy(
            id = stableId,
            userId = userId.orEmpty(),
            name = route.name.trim().ifBlank { "${route.originLabel} -> ${route.destinationLabel}" }.take(80),
            createdAtEpochMs = nowMs
        )

        savedRouteDao.upsertSavedRoute(SavedRouteEntity.fromDomain(finalized, ownerKey))

        if (userId != null) {
            val cloudRes = cloudRepository.saveSavedRoute(userId, finalized)
            if (cloudRes.isFailure) {
                return Result.failure(cloudRes.exceptionOrNull() ?: IllegalStateException("Cloud sync failed"))
            }
        }
        return Result.success(finalized)
    }

    override suspend fun deleteSavedRoute(userId: String?, routeId: String): Result<Unit> {
        if (routeId.isBlank()) return Result.success(Unit)
        val ownerKey = userId ?: HybridTripStorageRepository.GUEST_OWNER_KEY
        savedRouteDao.deleteSavedRouteById(ownerKey, routeId)
        if (userId != null) {
            return cloudRepository.deleteSavedRoute(userId, routeId)
        }
        return Result.success(Unit)
    }

    override suspend fun syncFromCloud(userId: String, remoteRoutes: List<SavedRoute>) {
        if (remoteRoutes.isEmpty()) {
            savedRouteDao.deleteAllForUser(userId)
            return
        }
        val entities = remoteRoutes.map { SavedRouteEntity.fromDomain(it, userId) }
        savedRouteDao.upsertSavedRoutes(entities)
        savedRouteDao.pruneMissingSavedRoutes(userId, entities.map { it.id })
    }
}
