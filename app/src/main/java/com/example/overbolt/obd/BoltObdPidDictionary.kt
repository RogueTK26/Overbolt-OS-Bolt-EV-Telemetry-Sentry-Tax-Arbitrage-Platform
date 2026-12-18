package com.example.overbolt.obd

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * =========================================================================================
 * OVERBOLT OS — 2021 CHEVROLET BOLT EV OBD2 PID DICTIONARY, HEX DECODER & DTC TRANSLATOR
 * =========================================================================================
 *
 * BEGINNER EXPLANATION OF HOW OBD2 HEX MATH WORKS:
 * When our OnePlus 13 sends a command like "228334" to your Vgate iCar Pro 2S over BLE 5.2,
 * it asks a specific computer inside your 2021 Bolt EV (e.g., BECM/HPCM2 on header 7E4) for
 * a live sensor value:
 *   - "22"    = GM Enhanced Mode 22 ("Read Data By Identifier")
 *   - "8334"  = Memory address of Displayed State of Charge (%)
 *
 * The car replies with a positive echo ("62" + "8334") followed by hexadecimal data bytes:
 *   - Byte A = bytes[0] (decimal 0..255)
 *   - Byte B = bytes[1] (decimal 0..255)
 * If a module does NOT support a PID, it replies with a negative response starting with "7F"
 * (for example, "7F2231" = Request Out Of Range) or "NO DATA".
 *
 * CRITICAL FIX:
 * Our parser STRICTLY verifies that the reply contains the exact positive echo ("62" + PID
 * for Mode 22, or "41" + PID for Mode 01) and NEVER decodes "7F" error codes or ASCII error
 * strings ("NO DATA") as sensor numbers!
 */
object BoltObdPidDictionary {

    // =====================================================================================
    // 1. ECU CAN-BUS TRANSMIT & RECEIVE HEADERS (2021 CHEVROLET BOLT EV)
    // =====================================================================================
    const val HEADER_EBCM_HYBRID_POWERTRAIN = "7E1" // Hybrid Powertrain Control Module / Motor
    const val RX_EBCM_HYBRID_POWERTRAIN     = "7E9" // Matching CAN Receive Filter (AT CRA 7E9)

    const val HEADER_BECM_BATTERY_PACK      = "7E4" // HPCM2 / BECM (SoC, Capacity, Pack Temp, Volts, Amps, 96 Cells)
    const val RX_BECM_BATTERY_PACK          = "7EC" // Matching CAN Receive Filter (AT CRA 7EC)

    const val HEADER_HVAC_CLIMATE           = "7E2" // Climate / Thermal Control Module
    const val RX_HVAC_CLIMATE               = "7EA" // Matching CAN Receive Filter (AT CRA 7EA)

    const val HEADER_BCM_BODY_CONTROL       = "741" // Body Control Module (legacy GM)
    const val RX_BCM_BODY_CONTROL           = "749" // Legacy BCM receive filter
    const val HEADER_BCM_BOLT_TPMS          = "241" // 2020-2021 Bolt EV BCM / TPMS address
    const val RX_BCM_BOLT_TPMS              = "641" // 2020-2021 Bolt EV BCM receive filter (AT CRA 641)
    const val HEADER_BROADCAST_STANDARD     = "7DF" // Standard OBD2 broadcast header (Speed, Ambient, Std SoC, Odo)

    // =====================================================================================
    // 2. VERIFIED 2021 CHEVROLET BOLT EV MODE 22 & STANDARD MODE 01 PID COMMANDS
    // =====================================================================================
    // --- BECM / HPCM2 (Header 7E4, Receive Filter 7EC) ---
    const val PID_HV_SOC_DISPLAYED          = "228334" // Dash-Displayed State of Charge (1 byte: A * 100 / 255)
    const val PID_HV_SOC_RAW_HD             = "2243AF" // High-Def Raw SoC (2 bytes: ((A*256)+B) * 100 / 65535)
    const val PID_HV_SOC_RAW_ALT            = "22005B" // Standard/Fallback Raw SoC (1 byte: A * 100 / 255)
    const val PID_HV_CAPACITY_2019_PLUS_AH  = "2245F9" // 2019-2021 Bolt EV Pack Capacity (2 bytes: ((A*256)+B) / 100 Ah)
    const val PID_HV_CAPACITY_2017_2018_AH  = "2241A3" // 2017-2018 Bolt EV Pack Capacity fallback (2 bytes: ((A*256)+B) / 10 Ah)
    const val PID_HV_BATTERY_TEMP_AVG       = "22434F" // Verified Bolt EV HV Battery Avg Temp (1 byte: A - 40 °C)
    const val PID_HV_BATTERY_TEMP_ALT       = "224343" // Alternate HV Battery Temp sensor (1 byte: A - 40 °C)
    const val PID_HV_PACK_VOLTAGE           = "222429" // HV Battery Pack Voltage (7E1 / 7E4, 2 bytes)
    const val PID_HV_PACK_VOLTAGE_HPCM2     = "222885" // 2021 Bolt EV HPCM2 HV Bus Voltage (7E1 -> 7E9, 2 bytes)
    const val PID_HV_BUS_VOLTAGE_BECM       = "22436B" // 2021 Bolt EV BECM HV Voltage (7E4 -> 7EC, 2 bytes / 2)
    const val PID_HV_PACK_VOLTAGE_ALT       = "224356" // Alternate HV Pack Voltage (7E4 -> 7EC)
    const val PID_HV_PACK_CURRENT_AMPS      = "222414" // HV Battery Pack Current (7E1 -> 7E9, signed 2 bytes)
    const val PID_HV_PACK_CURRENT_ALT       = "22436C" // Charger / Alternate HV Current (7E4 -> 7EC, signed 2 bytes / 20)
    const val PID_AC_CHARGE_LINE_VOLTS      = "224368" // Verified Bolt EV On-Board Charger AC Volts (1 byte: A * 2 V)
    const val PID_CHARGER_PILOT_AMPS        = "224369" // Verified Bolt EV On-Board Charger AC Amps (1 byte: A * 0.2 A)

    // --- Auxiliary & Climate Draws (7E2 HVAC -> 7EA, and 7E4 BECM -> 7EC) ---
    const val PID_CABIN_HEATER_POWER_KW     = "224200" // Electric Cabin Coolant Heater Power (kW)
    const val PID_CABIN_HEATER_POWER_ALT    = "222887" // Alternate 7E2 Cabin Coolant Heater Power (kW)
    const val PID_AC_COMPRESSOR_POWER_KW    = "224201" // Electric A/C Compressor Power (kW)
    const val PID_AC_COMPRESSOR_POWER_ALT   = "222487" // Alternate 7E2 A/C Compressor Power (kW)
    const val PID_BATTERY_HEATER_POWER_KW   = "22436A" // 2.2 kW Battery Conditioning Heater Power (7E4)
    const val PID_BATTERY_HEATER_POWER_ALT  = "2241B6" // Alternate 7E4 Battery Heater Power (kW)

    // --- Standard OBD2 Broadcast (Header 7DF, no CRA filter) ---
    const val PID_STD_VEHICLE_SPEED_KPH     = "010D"   // Standard OBD2 Vehicle Speed (1 byte: A km/h)
    const val PID_STD_AMBIENT_AIR_TEMP      = "0146"   // Standard OBD2 Outside Ambient Air Temp (1 byte: A - 40 °C)
    const val PID_STD_HYBRID_PACK_SOC       = "015B"   // Standard OBD2 Hybrid/EV Pack Remaining (1 byte: A * 100 / 255)
    const val PID_STD_ODOMETER_KM           = "01A6"   // Standard ISO 15031 Odometer (4 bytes: u32 / 10.0 km)

    // --- GM Enhanced Odometer, Brake, Gear & TPMS ---
    const val PID_ODOMETER_RAW              = "2200A6" // GM Enhanced Odometer (4 bytes: u32 / 64.0 km)
    const val PID_12V_AUX_BATTERY_VOLTS     = "ATRV"   // Vgate direct OBD Pin 16 12V ADC (never wakes CAN!)
    const val PID_HYDRAULIC_BRAKE_PRESSURE  = "222815" // Hydraulic Friction Brake Pressure (kPa)
    const val PID_GEAR_SELECTOR_POSITION    = "22193E" // Shifter Position (P / R / N / D / L)
    const val PID_CABIN_INTERIOR_TEMP       = "221450" // Cabin Interior Temp (°C)

    // Lifetime Cumulative Counters inside BECM (7E4): 2243A0..A3 primary (u32/1000.0), 2243C0..C6 fallback (/10.0)
    const val PID_LIFETIME_KWH_CHARGED_AC       = "2243A0"
    const val PID_LIFETIME_KWH_CHARGED_DCFC     = "2243A1"
    const val PID_LIFETIME_KWH_DISCHARGED       = "2243A2"
    const val PID_LIFETIME_KWH_REGEN            = "2243A3"
    const val PID_LIFETIME_KWH_CHARGED_AC_ALT   = "2243C0"
    const val PID_LIFETIME_KWH_CHARGED_DCFC_ALT = "2243C2"
    const val PID_LIFETIME_KWH_DISCHARGED_ALT   = "2243C4"
    const val PID_LIFETIME_KWH_REGEN_ALT        = "2243C6"

    // TPMS 4-Wheel Pressure PIDs on BCM (241 -> 641 and legacy 741 -> 749)
    const val PID_TPMS_PRESSURE_FL          = "223115"
    const val PID_TPMS_PRESSURE_FR          = "223116"
    const val PID_TPMS_PRESSURE_RL          = "223117"
    const val PID_TPMS_PRESSURE_RR          = "223118"

    // Ordered GM BCM TPMS 4-wheel PID candidate sets (FL, FR, RL, RR) probed once on connect
    val TPMS_PID_CANDIDATE_SETS: List<List<String>> = listOf(
        listOf("223115", "223116", "223117", "223118"),
        listOf("22282B", "22282C", "22282D", "22282E"),
        listOf("22248E", "22248F", "222490", "222491")
    )

    // 96-Cell BECM voltage PID base addresses (0x4001..0x4060 standard Bolt; 0x4041..0x40A0 alt)
    const val CELL_VOLTAGE_BASE_PID_PRIMARY = 0x4001
    const val CELL_VOLTAGE_BASE_PID_ALT     = 0x4041

    /** Builds the Mode 22 PID hex string for cell 1..96 (e.g., cell 1 -> "224001", cell 96 -> "224060"). */
    fun cellPidHexForIndex(cellOneBased: Int, basePid: Int = CELL_VOLTAGE_BASE_PID_PRIMARY): String {
        val id = basePid + (cellOneBased - 1)
        return "22" + id.toString(16).uppercase().padStart(4, '0')
    }

    // Standard OBD2 Diagnostic Trouble Code commands
    const val CMD_READ_STORED_DTCS          = "03"
    const val CMD_CLEAR_STORED_DTCS         = "04"

    // =====================================================================================
    // 3. HEX BYTE CONVERSION & STRICT RESPONSE VALIDATION HELPERS
    // =====================================================================================
    private fun u8(byte: Byte): Int = byte.toInt() and 0xFF

    private fun u16(byteA: Byte, byteB: Byte): Int = (u8(byteA) shl 8) or u8(byteB)

    private fun s16(byteA: Byte, byteB: Byte): Int =
        ((byteA.toInt() shl 8) or u8(byteB)).toShort().toInt()

    private fun u32(a: Byte, b: Byte, c: Byte, d: Byte): Long =
        (u8(a).toLong() shl 24) or
            (u8(b).toLong() shl 16) or
            (u8(c).toLong() shl 8) or
            u8(d).toLong()

    private val invalidObdTokens = listOf(
        "NODATA",
        "ERROR",
        "UNABLE",
        "STOPPED",
        "BUSINIT",
        "?",
        "SEARCHING"
    )

    /**
     * Cleans raw ELM327 output by removing whitespace, prompts ('>'), optional ATH1 11-bit CAN
     * RX headers (e.g., 7EC, 7E9, 7EA, 641, 749, 7E8), ISO-TP single-frame length PCI bytes, and
     * multi-frame sequence prefixes ("0:", "1:", "2:" / "10xx", "21..") into pure uppercase hex.
     */
    private fun normalizeObdHex(rawResponse: String): String {
        val noPrompt = rawResponse
            .uppercase()
            .replace(">", "")
            .replace("\r", "\n")
        val lines = noPrompt.split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("SEARCHING") }

        val sb = StringBuilder()
        var inRawMultiFrame = false
        for (line in lines) {
            var s = line.replace(" ", "")
            if (s.isEmpty()) continue
            if (invalidObdTokens.any { s.contains(it) }) {
                sb.append(s)
                continue
            }

            // Strip optional ATH1 11-bit CAN RX header (e.g., 7EC, 7E9, 7EA, 641, 749, 7E8)
            val hasAth1Header = s.length >= 5 && CAN_RX_HEADER_REGEX.containsMatchIn(s)
            if (hasAth1Header) {
                s = s.substring(3)
            }

            // Strip ISO-TP multi-frame formatted prefixes like "0:", "1:", "2:"
            s = s.replace(Regex("^[0-9A-F]:"), "")

            // Skip pure 3-hex-digit ISO-TP total byte length header lines (e.g., "00A" or "014")
            if (s.length == 3 && s.all { it in '0'..'9' || it in 'A'..'F' }) {
                continue
            }

            // Handle raw ISO-TP frames when ATH1 is enabled:
            //  - First Frame: 1LLL + payload (e.g., 100E6243AF...)
            //  - Consecutive Frame: 2N + payload (e.g., 21AABB...)
            //  - Single Frame: 0L + payload (e.g., 04628334B5 or 037F2231 + optional padding)
            if (hasAth1Header && s.length >= 6 && s.startsWith("1") &&
                (s.substring(4, 6) == "62" || s.substring(4, 6) == "41")
            ) {
                inRawMultiFrame = true
                s = s.substring(4)
            } else if (inRawMultiFrame && hasAth1Header && s.length >= 4 && s[0] == '2') {
                s = s.substring(2)
            } else if (s.length >= 6 && s[0] == '0' && s[1] in '1'..'7' &&
                (s.substring(2, 4) == "62" || s.substring(2, 4) == "41" || s.substring(2, 4) == "7F")
            ) {
                inRawMultiFrame = false
                val byteLen = s[1].digitToInt(16)
                val maxHexEnd = minOf(s.length, 2 + byteLen * 2)
                s = s.substring(2, maxHexEnd)
            } else if (s.startsWith("62") || s.startsWith("41")) {
                inRawMultiFrame = false
            }

            sb.append(s)
        }
        return sb.toString()
    }

    private fun findEchoAtByteBoundary(cleanedHex: String, echoPrefix: String): Int {
        var idx = cleanedHex.indexOf(echoPrefix)
        while (idx >= 0) {
            if (idx % 2 == 0) return idx
            idx = cleanedHex.indexOf(echoPrefix, idx + 1)
        }
        return -1
    }

    private val CAN_RX_HEADER_REGEX = Regex("^(?:7E[8-F]|641|749)(?:[0-9A-F]:|[0-3][0-9A-F]|62|41|7F)")

    /**
     * Strictly parses a GM Mode 22 response ("62 XX YY <payload bytes>").
     * Returns an EMPTY ByteArray if:
     *   - The ECU returned NO DATA / ERROR / UNABLE TO CONNECT
     *   - The ECU returned a UDS negative response ("7F22xx")
     *   - The positive echo "62" + PID is missing
     * This completely eliminates the bug where "7F2231" was decoded as 189°F or 55.6% SOH!
     */
    fun parseMode22Payload(rawResponse: String, expectedPidHex: String): ByteArray {
        val cleaned = normalizeObdHex(rawResponse)
        if (cleaned.isEmpty()) return ByteArray(0)
        if (invalidObdTokens.any { cleaned.contains(it) }) return ByteArray(0)

        // UDS negative response for Mode 22 starts with 7F22 (or 037F22)
        if (cleaned.startsWith("7F22") || cleaned.contains("037F22")) return ByteArray(0)

        val echoPrefix = "62" + expectedPidHex.removePrefix("22").uppercase()
        val idx = findEchoAtByteBoundary(cleaned, echoPrefix)
        // STRICT: If the positive echo is NOT present, NEVER fall back to parsing raw text!
        if (idx < 0) return ByteArray(0)

        val payloadHex = cleaned.substring(idx + echoPrefix.length)
            .takeWhile { it in '0'..'9' || it in 'A'..'F' }
        if (payloadHex.length < 2) return ByteArray(0)

        val byteCount = payloadHex.length / 2
        return ByteArray(byteCount) { i ->
            payloadHex.substring(i * 2, i * 2 + 2).toIntOrNull(16)?.toByte() ?: 0
        }
    }

    /**
     * Strictly parses a Standard OBD2 Mode 01 response ("41 XX <payload bytes>"),
     * such as 010D (Speed), 015B (Hybrid/EV SoC), 0146 (Ambient Air Temp), or 01A6 (Odometer).
     */
    fun parseMode01Payload(rawResponse: String, expectedPidHex: String): ByteArray {
        val cleaned = normalizeObdHex(rawResponse)
        if (cleaned.isEmpty()) return ByteArray(0)
        if (invalidObdTokens.any { cleaned.contains(it) }) return ByteArray(0)
        if (cleaned.startsWith("7F01") || cleaned.contains("037F01")) return ByteArray(0)

        val echoPrefix = "41" + expectedPidHex.removePrefix("01").uppercase()
        val idx = findEchoAtByteBoundary(cleaned, echoPrefix)
        if (idx < 0) return ByteArray(0)

        val payloadHex = cleaned.substring(idx + echoPrefix.length)
            .takeWhile { it in '0'..'9' || it in 'A'..'F' }
        if (payloadHex.length < 2) return ByteArray(0)

        val byteCount = payloadHex.length / 2
        return ByteArray(byteCount) { i ->
            payloadHex.substring(i * 2, i * 2 + 2).toIntOrNull(16)?.toByte() ?: 0
        }
    }

    // =====================================================================================
    // 4. VERIFIED SENSOR DECODERS FOR 2021 CHEVROLET BOLT EV (WITH PLAUSIBILITY GUARDS)
    // =====================================================================================

    /** Standard OBD2 Mode 01 0D: Vehicle Speed = Byte A (km/h) -> mph. */
    fun decodeVehicleSpeedMph(bytes: ByteArray): Double? {
        if (bytes.isEmpty()) return null
        val kph = u8(bytes[0]).toDouble()
        if (kph !in 0.0..200.0) return null
        return kph * 0.62137119
    }

    /** Standard OBD2 Mode 01 A6: 4 bytes in 0.1 km -> miles. */
    fun decodeStdOdometerMiles(bytes: ByteArray): Double? {
        if (bytes.size < 4) return null
        val km = u32(bytes[0], bytes[1], bytes[2], bytes[3]) / 10.0
        val miles = km * 0.62137119
        return miles.takeIf { it in 50.0..600_000.0 }
    }

    /** GM Mode 22 00 A6: 4 bytes in 1/64 km -> exact IRS-audit miles. */
    fun decodeOdometerMiles(bytes: ByteArray): Double? {
        if (bytes.size < 4) return null
        val km = u32(bytes[0], bytes[1], bytes[2], bytes[3]) / 64.0
        val miles = km * 0.62137119
        return miles.takeIf { it in 50.0..600_000.0 }
    }

    /**
     * PID 22 83 34 (7E4) or 01 5B (7DF): Dash-Displayed SoC %.
     * On 2017-2023 Bolt EVs, 22 83 34 returns 1 byte: A * 100 / 255.
     */
    fun decodeDisplayedSocPercent(bytes: ByteArray): Double? {
        if (bytes.isEmpty()) return null
        val pct = (u8(bytes[0]) * 100.0) / 255.0
        return pct.takeIf { it in 0.1..100.0 }
    }

    /**
     * PID 22 43 AF (7E4): High-Definition Raw SoC %.
     * 2 bytes: ((A * 256) + B) * 100 / 65535. If a single byte is returned, falls back to A * 100 / 255.
     */
    fun decodeHdRawSocPercent(bytes: ByteArray): Double? {
        if (bytes.isEmpty()) return null
        val pct = if (bytes.size >= 2) {
            (u16(bytes[0], bytes[1]) * 100.0) / 65535.0
        } else {
            (u8(bytes[0]) * 100.0) / 255.0
        }
        return pct.takeIf { it in 0.1..100.0 }
    }

    /**
     * PID 22 45 F9 (2019-2021 Bolt EV, Header 7E4):
     * True Pack Capacity in Amp-Hours = ((A * 256) + B) / 100.0
     * (A healthy 2021 65 kWh Bolt EV pack reads ~175–190 Ah.)
     */
    fun decodeBatteryCapacity2019PlusAh(bytes: ByteArray): Double? {
        if (bytes.size < 2) return null
        val ah = u16(bytes[0], bytes[1]) / 100.0
        return ah.takeIf { it in 100.0..230.0 }
    }

    /**
     * PID 22 41 A3 (2017-2018 Bolt EV fallback, Header 7E4):
     * True Pack Capacity in Amp-Hours = ((A * 256) + B) / 10.0
     */
    fun decodeBatteryCapacity2017Ah(bytes: ByteArray): Double? {
        if (bytes.size < 2) return null
        val ah = u16(bytes[0], bytes[1]) / 10.0
        return ah.takeIf { it in 100.0..230.0 }
    }

    /** Converts Amp-Hours to usable kWh using the verified Bolt EV factor (capacityAh * 0.352). */
    fun calculateTotalUsablePackKwh(capacityAh: Double): Double = capacityAh * 0.352

    /** Exact kWh left in the pack even when the Bolt dash flashes "LOW". */
    fun calculateRemainingKwh(rawSocPercent: Double, totalPackKwh: Double): Double =
        (rawSocPercent.coerceIn(0.0, 100.0) / 100.0) * totalPackKwh

    /**
     * HV Pack Total Voltage (~280V empty to ~403V full on 96-cell 2021 Bolt EV).
     * Automatically handles GM's common 16-bit pack voltage scalings (/100, /64, /10, /2)
     * and validates strictly within the physical 96-cell Bolt EV envelope (250V..425V).
     */
    fun decodePackVoltage(bytes: ByteArray): Double? {
        if (bytes.size < 2) return null
        val raw = u16(bytes[0], bytes[1]).toDouble()
        val candidates = listOf(raw / 100.0, raw / 64.0, raw / 10.0, raw / 2.0)
        return candidates.firstOrNull { it in 250.0..425.0 }
    }

    /**
     * HV Pack Current in Amps (Signed 16-bit: Positive = Discharging/Driving, Negative = Regen/Charging).
     * - For 7E1 PID 222414 (HPCM2 Traction Battery Current): ((signed(A)*256)+B) / 20.0 (GM 0.05A/bit, inverted so discharge > 0)
     * - For 7E4 PID 22436C (Charger HV Current): ((signed(A)*256)+B) / 20.0
     * Validated strictly within physical Bolt EV pack limits [-400A..+550A].
     */
    fun decodePackCurrentAmps(bytes: ByteArray, divisor: Double = 20.0, invertSign: Boolean = true): Double? {
        if (bytes.size < 2) return null
        val raw = s16(bytes[0], bytes[1]) / divisor
        val amps = if (invertSign) -raw else raw
        return amps.takeIf { it in -400.0..550.0 }
    }

    fun calculateInstantPowerKw(volts: Double, amps: Double): Double = (volts * amps) / 1000.0

    /**
     * Verified Bolt EV On-Board AC Charger Voltage (PID 22 43 68 on 7E4): Byte A * 2 Volts.
     * Reads ~120V on Level 1, ~240V on Level 2, 0V when unplugged.
     */
    fun decodeAcChargerVolts(bytes: ByteArray): Double? {
        if (bytes.isEmpty()) return null
        val v = u8(bytes[0]) * 2.0
        return v.takeIf { it in 0.0..280.0 }
    }

    /**
     * Verified Bolt EV On-Board AC Charger Current (PID 22 43 69 on 7E4): Byte A * 0.2 Amps.
     */
    fun decodeAcChargerAmps(bytes: ByteArray): Double? {
        if (bytes.isEmpty()) return null
        val a = u8(bytes[0]) * 0.2
        return a.takeIf { it in 0.0..50.0 }
    }

    /**
     * Auxiliary Cabin Heater / A/C Compressor / Battery Conditioner draw in kW.
     * Handles both 2-byte Watt/10W responses (`((A*256)+B)/1000.0`) and 1-byte GM heater
     * duty/power responses (`A * 0.02` kW, e.g., 7E4 PID 2241B6) with a strict 0..9.5 kW guard.
     */
    fun decodeAuxiliaryPowerKw(bytes: ByteArray): Double? {
        if (bytes.isEmpty()) return null
        val kw = if (bytes.size >= 2) {
            val raw16 = u16(bytes[0], bytes[1])
            val asWatts = raw16 / 1000.0
            if (asWatts in 0.0..9.5) asWatts else (raw16 / 100.0).takeIf { it in 0.0..9.5 } ?: return null
        } else {
            u8(bytes[0]) * 0.02
        }
        return kw.takeIf { it in 0.0..9.5 }
    }

    /**
     * BECM Lifetime Cumulative Energy Counters:
     *  - Primary `2243A0..2243A3`: 4-byte counters scaled as `u32 / 1000.0` kWh
     *  - Fallback `2243C0..2243C6`: 4-byte or 2-byte counters scaled as `/ 10.0` kWh
     */
    fun decodeLifetimeKwhMilli(bytes: ByteArray): Double? {
        if (bytes.size < 4) return null
        val kwh = u32(bytes[0], bytes[1], bytes[2], bytes[3]) / 1000.0
        return kwh.takeIf { it in 0.0..250_000.0 }
    }

    fun decodeLifetimeKwh(bytes: ByteArray, divisor: Double = 10.0): Double? {
        val kwh = when {
            bytes.size >= 4 -> u32(bytes[0], bytes[1], bytes[2], bytes[3]) / divisor
            bytes.size >= 2 -> u16(bytes[0], bytes[1]) / divisor
            else -> return null
        }
        return kwh.takeIf { it in 0.0..250_000.0 }
    }

    /**
     * Standard GM / Bolt EV Temperature Byte (PID 22 43 4F / 01 46):
     *   - Raw °C = Byte A - 40
     *   - Plausibility check: strictly within -40°C..+85°C (-40°F..+185°F) so invalid bytes never slip through!
     */
    fun decodeTempCelsius(bytes: ByteArray): Double? {
        if (bytes.isEmpty()) return null
        val c = (u8(bytes[0]) - 40).toDouble()
        return c.takeIf { it in -40.0..85.0 }
    }

    fun decodeTempFahrenheit(bytes: ByteArray): Double? =
        decodeTempCelsius(bytes)?.let { (it * 9.0 / 5.0) + 32.0 }

    /** Hydraulic Friction Brake Pressure in kPa (0 kPa = pure L-mode/paddle regen). */
    fun decodeHydraulicBrakeKpa(bytes: ByteArray): Double? {
        if (bytes.size < 2) return null
        val kpa = u16(bytes[0], bytes[1]) / 10.0
        return kpa.takeIf { it in 0.0..15000.0 }
    }

    /** GM BCM TPMS Tire Pressure (Byte A * 4 kPa -> PSI; Bolt target is 38 PSI, valid 5..80 PSI). */
    fun decodeTpmsPsi(bytes: ByteArray): Double? {
        if (bytes.isEmpty()) return null
        val kpa = u8(bytes[0]) * 4.0
        val psi = ((kpa * 0.1450377) * 10.0).roundToInt() / 10.0
        return psi.takeIf { it in 5.0..80.0 }
    }

    /** Decodes a single 2021 Bolt EV cell voltage PID (224001..224060) in Volts (2.5V..4.35V). */
    fun decodeSingleCellVoltage(bytes: ByteArray): Double? {
        if (bytes.size < 2) return null
        val raw16 = u16(bytes[0], bytes[1])
        // GM BECM cell voltage formula: (raw16 * 5.0) / 65535.0 OR (raw16 * 5.0) / 4096.0
        val v65k = (raw16 * 5.0) / 65535.0
        val v4k = (raw16 * 5.0) / 4096.0
        val chosen = when {
            v65k in 2.6..4.35 -> v65k
            v4k in 2.6..4.35 -> v4k
            else -> return null
        }
        return (chosen * 1000.0).roundToInt() / 1000.0
    }

    /** Decodes 96 individual Bolt HV cell group voltages when read as a contiguous block. */
    fun decode96CellVoltages(rawBlockBytes: ByteArray): List<Double> {
        val cells = mutableListOf<Double>()
        var idx = 0
        while (idx + 1 < rawBlockBytes.size && cells.size < 96) {
            decodeSingleCellVoltage(byteArrayOf(rawBlockBytes[idx], rawBlockBytes[idx + 1]))?.let {
                cells.add(it)
            }
            idx += 2
        }
        return cells
    }

    /** Decodes gear shifter byte into human-readable P / R / N / D / L. */
    fun decodeGearPosition(bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        return when (u8(bytes[0])) {
            0x01 -> "P"
            0x02 -> "R"
            0x03 -> "N"
            0x04 -> "D"
            0x05 -> "L"
            else -> null
        }
    }

    // =====================================================================================
    // 5. 2021 BOLT EV DC FAST CHARGING THERMAL & STEP-DOWN PHYSICS (Features #5 & #6)
    // =====================================================================================
    data class BoltDcfcAdvice(
        val expectedPeakKwAtCurrentTemp: Double,
        val idealTempReached: Boolean,
        val stepDownStage: Int, // 0 = Full Taper, 1 = 55% Cliff (~37kW), 2 = 68% Cliff (~22kW)
        val thermalCoachInstruction: String
    )

    fun evaluateBoltDcfcReadiness(
        packTempF: Double,
        socPercent: Double,
        distanceToChargerMiles: Double = 20.0
    ): BoltDcfcAdvice {
        val tempCapKw = when {
            packTempF >= 68.0 -> 55.0
            packTempF >= 55.0 -> 44.0
            packTempF >= 42.0 -> 32.0
            else -> 22.0
        }

        val stepStage = when {
            socPercent >= 68.0 -> 2
            socPercent >= 55.0 -> 1
            else -> 0
        }

        val socCapKw = when (stepStage) {
            2 -> 22.0
            1 -> 37.0
            else -> 55.0
        }

        val expectedKw = minOf(tempCapKw, socCapKw)
        val tempDeficitF = max(0.0, 68.0 - packTempF)

        val coachText = when {
            stepStage == 2 ->
                "UNPLUG CLIFF (68%+): Bolt DCFC tapers sharply below 24 kW here. Driving to the next charger is usually faster than waiting."
            stepStage == 1 ->
                "STEP-DOWN #1 (55%+): Charge rate stepping down from ~53 kW to ~37 kW. Good time to wrap up errands."
            tempDeficitF <= 0.1 ->
                "READY FOR 55 kW PEAK: Battery pack is in the ideal 70°F–90°F thermal window."
            else -> {
                val minutesNeeded = (tempDeficitF * 0.9).roundToInt().coerceIn(5, 35)
                "COLD PACK (-${tempDeficitF.roundToInt()}°F below ideal): Max speed capped near ${tempCapKw.roundToInt()} kW. " +
                    "If parked & plugged in, trigger Remote Start for 15 min. If driving (~${distanceToChargerMiles.roundToInt()} mi left), " +
                    "~$minutesNeeded min of brisk highway cruise + strong L-mode regen generates internal I²R cell heat."
            }
        }

        return BoltDcfcAdvice(
            expectedPeakKwAtCurrentTemp = expectedKw,
            idealTempReached = tempDeficitF <= 0.1,
            stepDownStage = stepStage,
            thermalCoachInstruction = coachText
        )
    }

    // =====================================================================================
    // 6. PLAIN-ENGLISH GM / 2021 BOLT EV FAULT CODE (DTC) DECODER (Feature #12)
    // =====================================================================================
    data class DecodedBoltDtc(
        val code: String,
        val title: String,
        val plainEnglishCause: String,
        val coveredBy8Yr100kHvWarranty: Boolean,
        val safeToClearAfterBuggyDcfc: Boolean
    )

    private val boltDtcCatalog = mapOf(
        "U2603" to DecodedBoltDtc(
            code = "U2603",
            title = "DC Fast Charger Handshake Timeout",
            plainEnglishCause = "Common false-positive triggered by a glitchy public Electrify America or EVgo CCS1 stall during initialization.",
            coveredBy8Yr100kHvWarranty = false,
            safeToClearAfterBuggyDcfc = true
        ),
        "P0D22" to DecodedBoltDtc(
            code = "P0D22",
            title = "Battery Charger Control Pilot Fault",
            plainEnglishCause = "J1772/CCS charger plug lost pilot communication or tripped breaker mid-handshake.",
            coveredBy8Yr100kHvWarranty = false,
            safeToClearAfterBuggyDcfc = true
        ),
        "P1E00" to DecodedBoltDtc(
            code = "P1E00",
            title = "Hybrid/EV Powertrain MIL Requested",
            plainEnglishCause = "Generic flag telling the dash to turn on the yellow check-engine icon. Check companion BECM/HPCM2 codes before clearing.",
            coveredBy8Yr100kHvWarranty = true,
            safeToClearAfterBuggyDcfc = true
        ),
        "P0BBD" to DecodedBoltDtc(
            code = "P0BBD",
            title = "Hybrid/EV Battery Pack Voltage Variation Exceeded",
            plainEnglishCause = "One of the 96 cell groups dropped abnormally low under load (high mV delta). Do NOT ignore — inspect 96-cell chart immediately.",
            coveredBy8Yr100kHvWarranty = true,
            safeToClearAfterBuggyDcfc = false
        ),
        "U3636" to DecodedBoltDtc(
            code = "U3636",
            title = "BECM Propulsion Power Reduced / Pack Diagnostic",
            plainEnglishCause = "GM battery diagnostic software flagged a cell-pack anomaly. Covered 100% under GM 8-yr / 100,000-mi HV Battery Warranty.",
            coveredBy8Yr100kHvWarranty = true,
            safeToClearAfterBuggyDcfc = false
        ),
        "P0534" to DecodedBoltDtc(
            code = "P0534",
            title = "A/C Refrigerant Charge Loss / Chiller Valve",
            plainEnglishCause = "Cabin A/C and HV battery active cooling share the same refrigerant loop. An independent EV shop can recharge/fix this for ~50% less than a dealer.",
            coveredBy8Yr100kHvWarranty = false,
            safeToClearAfterBuggyDcfc = false
        ),
        "U0100" to DecodedBoltDtc(
            code = "U0100",
            title = "Lost Comm / Low 12V Auxiliary Battery Voltage",
            plainEnglishCause = "Classic Bolt symptom when the small under-hood 12V AGM battery dips below 11.8V (especially if a 24h parking dash cam drained it overnight).",
            coveredBy8Yr100kHvWarranty = false,
            safeToClearAfterBuggyDcfc = true
        )
    )

    fun decodeBoltDtc(code: String): DecodedBoltDtc {
        val normalized = code.trim().uppercase()
        return boltDtcCatalog[normalized] ?: DecodedBoltDtc(
            code = normalized,
            title = "GM Extended EV Module Code ($normalized)",
            plainEnglishCause = "Manufacturer-specific CAN-bus code. Inspect live 12V resting volts and 96-cell balance delta before scheduling service.",
            coveredBy8Yr100kHvWarranty = normalized.startsWith("P0B") || normalized.startsWith("P0A") || normalized.startsWith("U36"),
            safeToClearAfterBuggyDcfc = normalized.startsWith("U2") || normalized.startsWith("P0D")
        )
    }

    /** Coasting sweet-spot helper: returns true when net power is within +/- 0.8 kW of zero. */
    fun isInCoastingSweetSpot(instantPowerKw: Double, speedMph: Double): Boolean {
        return speedMph > 12.0 && abs(instantPowerKw) <= 0.8
    }
}
