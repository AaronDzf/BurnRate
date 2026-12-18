package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.domain.model.ExtractedReceiptData
import com.example.domain.model.UnitConfig
import com.example.domain.provider.ReceiptScanner
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "FirebaseReceiptScanner"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

class FirebaseReceiptScanner : ReceiptScanner {

    private val receiptSchema = Schema.obj(
        properties = mapOf(
            "odometerValue" to Schema.double(
                description = "Total vehicle odometer mileage number shown on dashboard, null if not visible",
                nullable = true
            ),
            "odometerUnit" to Schema.enumeration(
                values = listOf("KM", "MILES"),
                description = "Odometer unit shown on dashboard (KM or MILES)"
            ),
            "fuelVolume" to Schema.double(
                description = "Fuel quantity pumped on receipt (litres or gallons), null if not visible",
                nullable = true
            ),
            "fuelVolumeUnit" to Schema.enumeration(
                values = listOf("LITRE", "US_GALLON"),
                description = "Fuel volume unit on receipt (LITRE or US_GALLON)"
            ),
            "pricePerUnit" to Schema.double(
                description = "Fuel unit price per litre or gallon on receipt, null if not visible",
                nullable = true
            ),
            "totalPaid" to Schema.double(
                description = "Total amount paid on fuel receipt, null if not visible",
                nullable = true
            ),
            "stationName" to Schema.string(
                description = "Gas station brand and location name, empty string if unknown"
            ),
            "currencyCode" to Schema.string(
                description = "3-letter currency code such as CAD, USD, EUR"
            ),
            "receiptDateIso" to Schema.string(
                description = "Date printed on the gas receipt in YYYY-MM-DD format, or empty string if not visible"
            ),
            "notes" to Schema.string(
                description = "Brief note summarizing what was extracted or any ambiguity"
            )
        ),
        optionalProperties = listOf("odometerValue", "fuelVolume", "pricePerUnit", "totalPaid", "receiptDateIso")
    )

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = receiptSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL)
        )
    }

    override suspend fun scanOdometerAndReceipt(
        images: List<Bitmap>,
        unitConfig: UnitConfig
    ): Result<ExtractedReceiptData> {
        if (images.isEmpty()) {
            return Result.failure(IllegalArgumentException("Select at least one odometer or receipt photo."))
        }
        return try {
            val scaledImages = images.map { scaleDownIfNeeded(it) }
            val promptContent = content {
                text(
                    "Perform accurate OCR on this gas receipt or odometer photo. " +
                        "Default user region uses ${unitConfig.distanceUnit.name}, ${unitConfig.fuelVolumeUnit.name}, " +
                        "and currency ${unitConfig.currencyCode} unless the receipt clearly prints another unit. " +
                        "For pricePerUnit, return the unit fuel price in major currency units (e.g., if a Canadian receipt shows 155.9 c/L, return 1.559 in CAD per LITRE; if a US receipt shows $3.459/gal, return 3.459 in USD per US_GALLON). " +
                        "Also extract receiptDateIso (YYYY-MM-DD) if a date is visible on the receipt."
                )
                scaledImages.forEach { image(it) }
            }

            val jsonString = runWithFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(promptContent).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }

            if (jsonString.isBlank()) {
                return Result.failure(IllegalStateException("AI returned an empty scan result."))
            }

            val obj = JSONObject(jsonString)
            Result.success(
                ExtractedReceiptData(
                    odometerValue = if (obj.isNull("odometerValue")) null else obj.optDouble("odometerValue"),
                    odometerUnit = obj.optString("odometerUnit", unitConfig.distanceUnit.name),
                    fuelVolume = if (obj.isNull("fuelVolume")) null else obj.optDouble("fuelVolume"),
                    fuelVolumeUnit = obj.optString("fuelVolumeUnit", unitConfig.fuelVolumeUnit.name),
                    pricePerUnit = if (obj.isNull("pricePerUnit")) null else obj.optDouble("pricePerUnit"),
                    totalPaid = if (obj.isNull("totalPaid")) null else obj.optDouble("totalPaid"),
                    stationName = obj.optString("stationName", ""),
                    currencyCode = obj.optString("currencyCode", unitConfig.currencyCode),
                    receiptDateIso = obj.optString("receiptDateIso", ""),
                    notes = obj.optString("notes", "")
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI receipt scan timed out", e)
            Result.failure(IllegalStateException("Photo scan timed out. Please try again with a clearer photo."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI receipt scan failed", e)
            Result.failure(e)
        }
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary AI model timed out; failing over to flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary AI model hit transient error; failing over to flash-lite", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap): Bitmap {
        val maxDim = 1600
        if (bitmap.width <= maxDim && bitmap.height <= maxDim) return bitmap
        val ratio = minOf(maxDim.toFloat() / bitmap.width, maxDim.toFloat() / bitmap.height)
        val w = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val h = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }
}
