package com.example.overbolt.domain

import com.example.overbolt.data.local.TripClassification
import com.example.overbolt.data.local.UtilityTouRateEntity
import java.util.Calendar
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * =========================================================================================
 * OVERBOLT OS — FIFO BATTERY ENERGY COST POOL & IRS TAX ARBITRAGE ENGINE
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * Most EV apps multiply your kWh used by one fixed home rate like $0.16/kWh.
 * That misses your biggest financial superpower:
 *   1. You charge for FREE ($0.00/kWh) on ChargePoint at your W-2 workplace.
 *   2. You charge on Time-of-Use (TOU) rates at home via NeoCharge.
 *   3. When driving Instacart / DoorDash / Amazon Flex, the IRS allows a $0.725/mile
 *      (2026 standard rate) Schedule C deduction even when your battery was filled for $0.00!
 *
 * This engine models your 2021 Bolt's 65 kWh battery as a Weighted-Average / FIFO Dollar Pool
 * so every single drive knows its TRUE out-of-pocket electricity cost vs. free work subsidy,
 * compares it to your old 50 MPG Prius using a saved local gas station citation, and computes
 * your Net EV Tax Arbitrage Profit.
 */
class FifoEnergyAndTaxArbitrageEngine {

    data class BatteryCostPoolState(
        val currentStoredKwh: Double,
        val totalPaidDollarsInPack: Double,
        val totalFreeWorkSubsidyDollarsInPack: Double,
        val blendedPaidRatePerKwh: Double,
        val freeElectronPercentage: Double
    )

    data class PriusTripFinancialSummary(
        val milesDriven: Double,
        val kwhConsumed: Double,
        val efficiencyMiPerKwh: Double,
        val equivalentMpge: Double,
        val actualPaidElectricityCostUsd: Double,
        val freeWorkElectricitySavedUsd: Double,
        val prius50MpgGasCostUsd: Double,
        val standard28MpgGasCostUsd: Double,
        val netSavingsVsPriusUsd: Double,
        val irsTaxDeductionUsd: Double,
        val netEvArbitrageProfitUsd: Double,
        val gasStationCitation: String,
        val voiceAnnouncementScript: String
    )

    /**
     * Mixes a newly completed ChargePoint (free), NeoCharge (TOU), or public DCFC session
     * into the electrons already sitting inside your Bolt's 65 kWh battery pack.
     */
    fun mixChargeSessionIntoBatteryPool(
        previousPool: BatteryCostPoolState,
        kwhAddedToPack: Double,
        isFreeWorkChargePoint: Boolean,
        paidSessionCostUsd: Double,
        homeBaselineRatePerKwh: Double = 0.16
    ): BatteryCostPoolState {
        val safePrevKwh = max(0.0, previousPool.currentStoredKwh)
        val safeAdded = max(0.0, kwhAddedToPack)
        val newTotalKwh = (safePrevKwh + safeAdded).coerceAtMost(66.0)

        val addedPaidUsd = if (isFreeWorkChargePoint) 0.0 else max(0.0, paidSessionCostUsd)
        val addedFreeSubsidyUsd = if (isFreeWorkChargePoint) safeAdded * homeBaselineRatePerKwh else 0.0

        val newTotalPaidDollars = previousPool.totalPaidDollarsInPack + addedPaidUsd
        val newTotalFreeSubsidyDollars = previousPool.totalFreeWorkSubsidyDollarsInPack + addedFreeSubsidyUsd

        val newBlendedPaidRate = if (newTotalKwh > 0.01) newTotalPaidDollars / newTotalKwh else 0.0

        val prevFreeKwh = safePrevKwh * (previousPool.freeElectronPercentage / 100.0)
        val newFreeKwh = prevFreeKwh + (if (isFreeWorkChargePoint) safeAdded else 0.0)
        val newFreePct = if (newTotalKwh > 0.01) {
            ((newFreeKwh / newTotalKwh) * 100.0).coerceIn(0.0, 100.0)
        } else 0.0

        return BatteryCostPoolState(
            currentStoredKwh = newTotalKwh,
            totalPaidDollarsInPack = newTotalPaidDollars,
            totalFreeWorkSubsidyDollarsInPack = newTotalFreeSubsidyDollars,
            blendedPaidRatePerKwh = newBlendedPaidRate,
            freeElectronPercentage = newFreePct
        )
    }

    /**
     * Calculates exact Home NeoCharge cost by slicing a charging session into 20 intervals
     * and looking up the matching historical Time-of-Use (TOU) rate for each hour & weekend/weekday.
     * Uses java.util.Calendar so it works cleanly on Android API 24+.
     */
    fun calculateHistoricalTouSessionCost(
        startEpochMs: Long,
        endEpochMs: Long,
        totalWallKwhBilled: Double,
        activeTouRulesForDate: List<UtilityTouRateEntity>,
        fallbackRatePerKwh: Double = 0.16
    ): Double {
        if (endEpochMs <= startEpochMs || totalWallKwhBilled <= 0.001) return 0.0
        if (activeTouRulesForDate.isEmpty()) return roundCents(totalWallKwhBilled * fallbackRatePerKwh)

        val slices = 20
        val sliceDurationMs = (endEpochMs - startEpochMs) / slices
        val kwhPerSlice = totalWallKwhBilled / slices
        val cal = Calendar.getInstance()
        var cumulativeCost = 0.0

        for (i in 0 until slices) {
            val midpoint = startEpochMs + (i * sliceDurationMs) + (sliceDurationMs / 2)
            cal.timeInMillis = midpoint
            val hour24 = cal.get(Calendar.HOUR_OF_DAY)
            val dow = cal.get(Calendar.DAY_OF_WEEK)
            val isWeekend = (dow == Calendar.SATURDAY || dow == Calendar.SUNDAY)

            val rule = activeTouRulesForDate.firstOrNull { r ->
                r.isWeekendRate == isWeekend && hour24 >= r.startHour24 && hour24 < r.endHour24
            } ?: activeTouRulesForDate.firstOrNull { r ->
                hour24 >= r.startHour24 && hour24 < r.endHour24
            }

            cumulativeCost += kwhPerSlice * (rule?.ratePerKwhUsd ?: fallbackRatePerKwh)
        }
        return roundCents(cumulativeCost)
    }

    /**
     * Evaluates a finished trip for the Prius End-of-Trip Summary, drains the battery cost pool,
     * compares against a 50 MPG Prius + 28 MPG ICE car, and computes IRS Schedule C arbitrage.
     */
    fun evaluateTripAndDrainPool(
        poolBeforeTrip: BatteryCostPoolState,
        milesDriven: Double,
        netKwhConsumed: Double,
        classification: TripClassification,
        activeIrsRatePerMile: Double,
        localGasPricePerGallon: Double,
        gasStationCitation: String,
        homeBaselineRatePerKwh: Double = 0.16
    ): Pair<PriusTripFinancialSummary, BatteryCostPoolState> {
        val safeMiles = max(0.0, milesDriven)
        val safeKwh = max(0.01, netKwhConsumed)
        val efficiencyMiPerKwh = if (netKwhConsumed > 0.01) safeMiles / netKwhConsumed else 0.0
        val equivalentMpge = efficiencyMiPerKwh * 33.705 // EPA 33.705 kWh per gallon of gasoline

        val actualPaidCostUsd = roundCents(safeKwh * poolBeforeTrip.blendedPaidRatePerKwh)
        val freePortionRatio = (poolBeforeTrip.freeElectronPercentage / 100.0).coerceIn(0.0, 1.0)
        val freeWorkValueUsedUsd = roundCents(safeKwh * freePortionRatio * homeBaselineRatePerKwh)

        val prius50MpgCostUsd = roundCents((safeMiles / 50.0) * localGasPricePerGallon)
        val standard28MpgCostUsd = roundCents((safeMiles / 28.0) * localGasPricePerGallon)
        val netSavingsVsPriusUsd = roundCents(prius50MpgCostUsd - actualPaidCostUsd)

        val irsDeductionUsd = when (classification) {
            TripClassification.BUSINESS,
            TripClassification.MEDICAL,
            TripClassification.CHARITY -> roundCents(safeMiles * activeIrsRatePerMile)
            TripClassification.COMMUTE,
            TripClassification.PERSONAL -> 0.0
        }

        val netArbitrageProfitUsd = roundCents(irsDeductionUsd - actualPaidCostUsd)

        val remainingKwh = max(0.0, poolBeforeTrip.currentStoredKwh - safeKwh)
        val remainingPaidDollars = max(0.0, remainingKwh * poolBeforeTrip.blendedPaidRatePerKwh)
        val remainingFreeDollars = max(0.0, poolBeforeTrip.totalFreeWorkSubsidyDollarsInPack - freeWorkValueUsedUsd)

        val updatedPool = poolBeforeTrip.copy(
            currentStoredKwh = remainingKwh,
            totalPaidDollarsInPack = remainingPaidDollars,
            totalFreeWorkSubsidyDollarsInPack = remainingFreeDollars
        )

        val costCents = (actualPaidCostUsd * 100).roundToInt()
        val costPhrase = if (costCents <= 0) {
            "zero cents thanks to free work charging"
        } else {
            "$costCents cents in electricity"
        }
        val taxPhrase = if (irsDeductionUsd > 0.0) {
            ", earning a ${String.format(Locale.US, "%.2f", irsDeductionUsd)} dollar tax deduction"
        } else ""

        val script = String.format(
            Locale.US,
            "Trip complete: %.1f miles at %.1f miles per kilowatt hour, equivalent to %d M P G E. " +
                "Trip cost was %s, saving %.2f dollars compared to your old Prius%s.",
            safeMiles,
            efficiencyMiPerKwh,
            equivalentMpge.roundToInt(),
            costPhrase,
            netSavingsVsPriusUsd,
            taxPhrase
        )

        val summary = PriusTripFinancialSummary(
            milesDriven = safeMiles,
            kwhConsumed = netKwhConsumed,
            efficiencyMiPerKwh = efficiencyMiPerKwh,
            equivalentMpge = equivalentMpge,
            actualPaidElectricityCostUsd = actualPaidCostUsd,
            freeWorkElectricitySavedUsd = freeWorkValueUsedUsd,
            prius50MpgGasCostUsd = prius50MpgCostUsd,
            standard28MpgGasCostUsd = standard28MpgCostUsd,
            netSavingsVsPriusUsd = netSavingsVsPriusUsd,
            irsTaxDeductionUsd = irsDeductionUsd,
            netEvArbitrageProfitUsd = netArbitrageProfitUsd,
            gasStationCitation = gasStationCitation,
            voiceAnnouncementScript = script
        )
        return Pair(summary, updatedPool)
    }

    private fun roundCents(value: Double): Double = (value * 100.0).roundToInt() / 100.0
}
