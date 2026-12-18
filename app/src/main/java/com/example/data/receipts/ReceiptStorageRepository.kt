package com.example.data.receipts

import com.example.data.firebase.FuelLensRepository
import com.example.data.trips.HybridTripStorageRepository
import com.example.data.trips.ReceiptDao
import com.example.data.trips.ReceiptEntity
import com.example.domain.model.FuelReceipt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Modular contract for persistent Gas Receipt storage.
 * Works offline in Guest mode (local Room `receipts_table`) and syncs bidirectionally
 * with Cloud Firestore when signed in with Google.
 */
interface ReceiptStore {
    fun observeLocalReceipts(ownerKey: String): Flow<List<FuelReceipt>>
    suspend fun saveReceipt(userId: String?, receipt: FuelReceipt): Result<FuelReceipt>
    suspend fun updateAppliedRange(
        userId: String?,
        receipt: FuelReceipt,
        appliedFromEpochMs: Long,
        appliedToEpochMs: Long,
        appliedTripCount: Int
    ): Result<FuelReceipt>
    suspend fun deleteReceipt(userId: String?, receiptId: String): Result<Unit>
    suspend fun syncFromCloud(userId: String, remoteReceipts: List<FuelReceipt>)
}

class HybridReceiptStorageRepository(
    private val receiptDao: ReceiptDao,
    private val cloudRepository: FuelLensRepository
) : ReceiptStore {

    override fun observeLocalReceipts(ownerKey: String): Flow<List<FuelReceipt>> {
        return receiptDao.observeReceiptsForUser(ownerKey).map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override suspend fun saveReceipt(userId: String?, receipt: FuelReceipt): Result<FuelReceipt> {
        val ownerKey = userId ?: HybridTripStorageRepository.GUEST_OWNER_KEY
        val nowMs = System.currentTimeMillis()
        val stableId = receipt.id.ifBlank { "rcpt_${nowMs}_${(100..999).random()}" }
        val finalized = receipt.copy(
            id = stableId,
            userId = userId.orEmpty(),
            receiptDateEpochMs = receipt.effectiveReceiptDateMs.takeIf { it > 0L } ?: nowMs
        )

        // 1. Persist to local SQLite receipts_table first
        receiptDao.upsertReceipt(ReceiptEntity.fromDomain(finalized, ownerKey))

        // 2. Mirror to Cloud Firestore when signed in
        if (userId != null) {
            val cloudRes = cloudRepository.saveReceipt(userId, finalized)
            if (cloudRes.isFailure) {
                return Result.failure(cloudRes.exceptionOrNull() ?: IllegalStateException("Cloud sync failed"))
            }
        }
        return Result.success(finalized)
    }

    override suspend fun updateAppliedRange(
        userId: String?,
        receipt: FuelReceipt,
        appliedFromEpochMs: Long,
        appliedToEpochMs: Long,
        appliedTripCount: Int
    ): Result<FuelReceipt> {
        val ownerKey = userId ?: HybridTripStorageRepository.GUEST_OWNER_KEY
        val updated = receipt.copy(
            appliedFromEpochMs = appliedFromEpochMs,
            appliedToEpochMs = appliedToEpochMs,
            appliedTripCount = appliedTripCount
        )
        receiptDao.upsertReceipt(ReceiptEntity.fromDomain(updated, ownerKey))
        if (userId != null && receipt.id.isNotBlank()) {
            val cloudRes = cloudRepository.updateReceiptAppliedRange(
                userId = userId,
                receiptId = receipt.id,
                appliedFromEpochMs = appliedFromEpochMs,
                appliedToEpochMs = appliedToEpochMs,
                appliedTripCount = appliedTripCount
            )
            if (cloudRes.isFailure) {
                return Result.failure(cloudRes.exceptionOrNull() ?: IllegalStateException("Cloud receipt update failed"))
            }
        }
        return Result.success(updated)
    }

    override suspend fun deleteReceipt(userId: String?, receiptId: String): Result<Unit> {
        if (receiptId.isBlank()) return Result.success(Unit)
        val ownerKey = userId ?: HybridTripStorageRepository.GUEST_OWNER_KEY
        receiptDao.deleteReceiptById(ownerKey, receiptId)
        if (userId != null) {
            return cloudRepository.deleteReceipt(userId, receiptId)
        }
        return Result.success(Unit)
    }

    override suspend fun syncFromCloud(userId: String, remoteReceipts: List<FuelReceipt>) {
        if (remoteReceipts.isEmpty()) {
            receiptDao.deleteAllForUser(userId)
            return
        }
        val entities = remoteReceipts.map { ReceiptEntity.fromDomain(it, userId) }
        receiptDao.upsertReceipts(entities)
        receiptDao.pruneMissingReceipts(userId, entities.map { it.id })
    }
}
