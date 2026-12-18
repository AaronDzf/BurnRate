package com.example.domain.engine

import com.example.domain.model.VehicleProfile

object EfficiencyCalibrator {
    private const val MIN_CALIBRATION_DELTA_KM = 25.0
    private const val PRIOR_WEIGHT = 0.70
    private const val OBSERVED_WEIGHT = 0.30

    /**
     * Computes real-world L/100km from odometer delta & litres pumped, and blends with prior
     * efficiency via Exponential Moving Average so cars calibrate smoothly as they age.
     */
    fun calibrateFromFillUp(
        vehicle: VehicleProfile,
        newOdometerKm: Double,
        litresPumped: Double
    ): CalibrationOutcome {
        val deltaKm = newOdometerKm - vehicle.lastOdometerKm
        if (vehicle.lastOdometerKm <= 0.0 || deltaKm < MIN_CALIBRATION_DELTA_KM || litresPumped <= 0.5) {
            return CalibrationOutcome(
                observedLPer100Km = 0.0,
                updatedCalibratedLPer100Km = vehicle.calibratedLPer100Km,
                updatedOdometerKm = maxOf(vehicle.lastOdometerKm, newOdometerKm),
                didCalibrate = false
            )
        }

        val observed = ((litresPumped / deltaKm) * 100.0).coerceIn(2.0, 40.0)
        val blended = ((vehicle.calibratedLPer100Km * PRIOR_WEIGHT) + (observed * OBSERVED_WEIGHT))
            .coerceIn(2.0, 40.0)

        return CalibrationOutcome(
            observedLPer100Km = observed,
            updatedCalibratedLPer100Km = blended,
            updatedOdometerKm = newOdometerKm,
            didCalibrate = true
        )
    }
}

data class CalibrationOutcome(
    val observedLPer100Km: Double,
    val updatedCalibratedLPer100Km: Double,
    val updatedOdometerKm: Double,
    val didCalibrate: Boolean
)
