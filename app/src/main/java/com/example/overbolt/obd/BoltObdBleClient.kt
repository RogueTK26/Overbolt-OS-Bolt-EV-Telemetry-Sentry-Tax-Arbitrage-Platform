package com.example.overbolt.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import com.example.overbolt.diagnostics.OverBoltDebugLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

/**
 * =========================================================================================
 * OVERBOLT OS — VGATE ICAR PRO 2S DUAL-RADIO (BLE 5.2 + CLASSIC SPP) & 2021 BOLT EV ENGINE
 * =========================================================================================
 *
 * BEGINNER EXPLANATION OF HOW THIS TALKS TO YOUR 2021 BOLT EV:
 * 1. Your Vgate iCar Pro 2S has TWO Bluetooth radios built in:
 *      - BLE 5.2 ("IOS-Vlink") using Service 0x18F0 -> Notify 0x2AF0 + Write 0x2AF1
 *        (and legacy Vgate adapters use 0xFFF0 / 0xFFE0 / 0xE781).
 *      - Bluetooth Classic SPP ("Android-Vlink") using standard serial RFCOMM UUID 00001101.
 *    This client supports BOTH automatically!
 * 2. BLE 5.2 FIXES APPLIED FOR ONEPLUS 13 (ANDROID 17):
 *      - Requests MTU 512 before service discovery so multi-frame Bolt CAN replies never clip.
 *      - Inspects the Vgate Write Characteristic's real property flags and uses
 *        `WRITE_TYPE_NO_RESPONSE` when supported (0x2AF1 on Vgate iCar Pro 2S!), falling back
 *        to `WRITE_TYPE_DEFAULT` otherwise.
 *      - Reads `scanRecord?.deviceName` when `device.name` is null, and surfaces already-paired
 *        Vgate adapters immediately so you can tap them even when they stop advertising.
 * 3. 2021 CHEVROLET BOLT EV CAN-BUS FIXES:
 *      - Uses `ATSP6` (ISO 15765-4 CAN 11-bit 500kbps), `ATST96`, `ATH0`, `ATAL`, `ATCAF1`.
 *      - Sets matching CAN receive filter (`AT CRA 7EC` for BECM 7E4, `AT CRA 7EA` for HVAC 7E2,
 *        `AT CRA` clear for broadcast 7DF) before every ECU switch.
 *      - Strictly verifies positive Mode 22 ("62xxxx") and Mode 01 ("41xx") echoes — NEVER
 *        decodes `7F2231` error bytes as 189°F battery temp or 55.6% SOH!
 *      - Logs EVERY AT & PID command + raw car reply to `OverBoltDebugLogger` AND live on-screen
 *        trace so you can share the exact log file anytime.
 */

enum class ObdConnectionState {
    DISCONNECTED,
    SCANNING_VGATE,
    CONNECTING_GATT,
    INITIALIZING_ELM327,
    CONNECTED_LIVE_CAN,
    BENCH_SAFETY_SIMULATION
}

data class ScannedBleDevice(
    val name: String,
    val address: String,
    val rssi: Int,
    val isClassicSpp: Boolean = false
)

/**
 * Live 1Hz snapshot of everything happening inside your 2021 Chevrolet Bolt EV.
 */
data class BoltLiveTelemetry(
    val connectionState: ObdConnectionState = ObdConnectionState.DISCONNECTED,
    val statusDetail: String = "Ready — Plug in Vgate iCar Pro 2S and tap Scan",
    val isSafetySimulationActive: Boolean = false,
    val connectedDeviceLabel: String = "",
    val elmVersionString: String = "",
    val recentObdTrace: List<String> = emptyList(),

    // Core Driving & Powertrain
    val speedMph: Double = 0.0,
    val gearPosition: String = "P",
    val isDrivingLocked: Boolean = false,
    val odometerMiles: Double = 0.0,
    val instantPowerKw: Double = 0.0,
    val tractionMotorKw: Double = 0.0,
    val cabinHeaterKw: Double = 0.0,
    val acCompressorKw: Double = 0.0,
    val batteryHeaterKw: Double = 0.0,
    val motorTorqueNm: Double = 0.0,
    val motorRpm: Int = 0,
    val hydraulicBrakeKpa: Double = 0.0,
    val longitudinalGForce: Double = 0.0,

    // High-Voltage Battery & Range
    val displayedSocPercent: Double = 0.0,
    val rawHdSocPercent: Double = 0.0,
    val measuredCapacityAh: Double = 0.0,
    val totalUsablePackKwh: Double = 65.0,
    val remainingKwh: Double = 0.0,
    val packVoltage: Double = 0.0,
    val packCurrentAmps: Double = 0.0,
    val packTempFahrenheit: Double = 0.0,
    val ambientTempFahrenheit: Double = 0.0,
    val cabinTempFahrenheit: Double = 0.0,
    val aux12vVolts: Double = 0.0,
    val isPassiveParkedAtRvMode: Boolean = false,
    val is12vAutoRescueTriggered: Boolean = false,
    val lastPassiveAtRvCheckMs: Long = 0L,

    // Charging & Pilot Signal
    val isChargerPluggedIn: Boolean = false,
    val chargerPilotAmps: Int = 0,
    val acWallVoltage: Double = 0.0,
    val isDcfcActive: Boolean = false,

    // Raw 4-Wheel TPMS PSI (0=FL, 1=FR, 2=RL, 3=RR)
    val rawTpmsPsi: List<Double> = listOf(0.0, 0.0, 0.0, 0.0),

    // 96-Cell Balance, Lifetime BECM Energy Counters & DTC Faults
    val cell96Voltages: List<Double> = emptyList(),
    val cellDeltaMillivolts: Double = 0.0,
    val weakestCellIndex: Int = 0,
    val isScanning96Cells: Boolean = false,
    val cellScanProgress: Int = 0,
    val becmLifetimeAcKwh: Double = 0.0,
    val becmLifetimeDcfcKwh: Double = 0.0,
    val becmLifetimeDischargedKwh: Double = 0.0,
    val becmLifetimeRegenKwh: Double = 0.0,
    val activeDtcCodes: List<String> = emptyList(),

    // Active Trip Live Accumulators
    val isTripActive: Boolean = false,
    val activeTripMiles: Double = 0.0,
    val activeTripNetKwh: Double = 0.0,
    val activeTripRegenKwh: Double = 0.0,
    val activeTripFrictionSamples: Int = 0,
    val activeTripRegenSamples: Int = 0,
    val activeTripStartOdometer: Double = 0.0,
    val activeTripStartSoc: Double = 0.0,
    val activeTripStartEpochMs: Long = 0L,

    // Recent 5-mile rolling efficiency
    val recent5MiEfficiency: Double = 3.8,
    val lastUpdatedEpochMs: Long = 0L
) {
    val estimatedTrueRangeMiles: Double
        get() = remainingKwh * recent5MiEfficiency.coerceIn(1.8, 6.5)

    val isCoastingSweetSpot: Boolean
        get() = BoltObdPidDictionary.isInCoastingSweetSpot(instantPowerKw, speedMph)

    val regenCaptureScorePercent: Double
        get() {
            val total = activeTripRegenSamples + activeTripFrictionSamples
            return if (total == 0) 100.0 else (activeTripRegenSamples.toDouble() / total) * 100.0
        }
}

class BoltObdBleClient(
    private val context: Context,
    private val scope: CoroutineScope,
    private val on12vAutoRescueNeeded: (Double) -> Unit = {},
    private val onAdapterConnected: (mac: String, label: String, isClassicSpp: Boolean) -> Unit = { _, _, _ -> }
) {
    // Vgate iCar Pro 2S BLE 5.2 primary UUIDs (0x18F0 -> Notify 0x2AF0, Write 0x2AF1) first!
    private val uuidVgateService18F0 = UUID.fromString("000018f0-0000-1000-8000-00805f9b34fb")
    private val uuidVgateNotify2AF0 = UUID.fromString("00002af0-0000-1000-8000-00805f9b34fb")
    private val uuidVgateWrite2AF1 = UUID.fromString("00002af1-0000-1000-8000-00805f9b34fb")

    private val candidateServiceUuids = listOf(
        uuidVgateService18F0,
        UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb"),
        UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb"),
        UUID.fromString("e7810a71-73ae-499d-8c15-faa9aef0c3f2")
    )
    private val cccdUuid = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    private val sppRfcommUuid = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")

    private val _telemetry = MutableStateFlow(BoltLiveTelemetry())
    val telemetry: StateFlow<BoltLiveTelemetry> = _telemetry.asStateFlow()

    private val _discoveredDevices = MutableStateFlow<List<ScannedBleDevice>>(emptyList())
    val discoveredDevices: StateFlow<List<ScannedBleDevice>> = _discoveredDevices.asStateFlow()

    // Active transport handles (either BLE GATT OR Bluetooth Classic SPP RFCOMM)
    private var bluetoothGatt: BluetoothGatt? = null
    private var writeCharacteristic: BluetoothGattCharacteristic? = null
    private var notifyCharacteristic: BluetoothGattCharacteristic? = null
    private var activeWriteType: Int = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE

    private var classicSocket: BluetoothSocket? = null
    private var classicIn: InputStream? = null
    private var classicOut: OutputStream? = null

    private val bufferLock = Any()
    private val responseBuffer = StringBuilder()
    @Volatile
    private var pendingCommandDeferred: CompletableDeferred<String>? = null
    private val commandMutex = Mutex()

    private var pollingJob: Job? = null
    private var simulationJob: Job? = null
    private var scanCallback: ScanCallback? = null
    private var mtuFallbackJob: Job? = null
    @Volatile
    private var servicesDiscoveryStarted = false
    @Volatile
    private var manualDisconnectRequested = false
    @Volatile
    private var cellScanRequested = false
    private var lastTargetMac: String = ""
    private var lastTargetLabel: String = ""
    private var bleReconnectAttempts = 0

    /** Requests an immediate 96-cell BECM balance scan on the next OBD polling cycle. */
    fun request96CellScan(): Boolean {
        OverBoltDebugLogger.logUiPress("SCAN_96_CELLS", "User requested live 96-cell BECM voltage scan")
        if (_telemetry.value.connectionState != ObdConnectionState.CONNECTED_LIVE_CAN) {
            return false
        }
        cellScanRequested = true
        return true
    }

    /** Resets live active-trip distance, energy, and regen sample counters when a trip is persisted. */
    fun resetActiveTripAccumulators() {
        val cur = _telemetry.value
        _telemetry.value = cur.copy(
            isTripActive = false,
            activeTripMiles = 0.0,
            activeTripNetKwh = 0.0,
            activeTripRegenKwh = 0.0,
            activeTripFrictionSamples = 0,
            activeTripRegenSamples = 0,
            activeTripStartOdometer = cur.odometerMiles,
            activeTripStartSoc = cur.displayedSocPercent,
            activeTripStartEpochMs = 0L
        )
    }

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        manager?.adapter
    }

    private fun appendObdTrace(entry: String) {
        OverBoltDebugLogger.logObd("TRACE", entry)
        val cur = _telemetry.value
        _telemetry.value = cur.copy(
            recentObdTrace = (cur.recentObdTrace + entry).takeLast(16)
        )
    }

    private fun isLikelyObdName(name: String): Boolean {
        return name.contains("Vgate", ignoreCase = true) ||
            name.contains("Vlink", ignoreCase = true) ||
            name.contains("V-LINK", ignoreCase = true) ||
            name.contains("iCar", ignoreCase = true) ||
            name.contains("OBD", ignoreCase = true) ||
            name.contains("ELM", ignoreCase = true)
    }

    /**
     * Scans nearby BLE 5.2 devices AND lists any already-paired Vgate Classic/BLE adapters
     * (like "Android-Vlink" or "IOS-Vlink") immediately.
     *
     * STABILITY PRIORITY FOR ONEPLUS 13 + VGATE ICAR PRO 2S:
     * Real-world 2021 Bolt EV testing proved Bluetooth Classic SPP ("Android-Vlink") stays
     * connected continuously without Android 17 BLE GATT status=147 drops. If a paired Classic
     * Vgate adapter is bonded on the phone, we connect to it FIRST immediately!
     */
    @SuppressLint("MissingPermission")
    fun startScanForVgate(preferredMac: String = "", preferClassicSpp: Boolean = true) {
        OverBoltDebugLogger.logUiPress("SCAN_VGATE_2S", "User initiated Vgate iCar Pro 2S scan (preferredMac=$preferredMac preferClassic=$preferClassicSpp)")
        manualDisconnectRequested = false
        bleReconnectAttempts = 0
        stopSafetySimulation()
        if (bluetoothGatt != null || classicSocket != null) {
            OverBoltDebugLogger.logObd("SCAN", "Closing existing OBD link before rescanning")
            disconnectInternal(updateUi = false)
        }

        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            val msg = "Bluetooth is turned off or unavailable on this device."
            OverBoltDebugLogger.logObd("SCAN_FAIL", msg)
            _telemetry.value = _telemetry.value.copy(
                connectionState = ObdConnectionState.DISCONNECTED,
                statusDetail = msg
            )
            return
        }

        // Seed discovered list immediately with any paired/bonded OBD adapters (Classic SPP sorted FIRST!)
        val bondedObd = runCatching {
            adapter.bondedDevices.orEmpty().mapNotNull { dev ->
                val n = dev.name ?: return@mapNotNull null
                if (!isLikelyObdName(n)) return@mapNotNull null
                val classic = dev.type == BluetoothDevice.DEVICE_TYPE_CLASSIC ||
                    n.contains("Android-Vlink", ignoreCase = true)
                ScannedBleDevice(
                    name = if (classic) "$n (Paired Classic SPP)" else "$n (Paired BLE)",
                    address = dev.address,
                    rssi = if (classic) -35 else -45,
                    isClassicSpp = classic
                )
            }.sortedByDescending { if (it.isClassicSpp) 1 else 0 }
        }.getOrDefault(emptyList())

        _discoveredDevices.value = bondedObd
        if (bondedObd.isNotEmpty()) {
            OverBoltDebugLogger.logObd("BONDED", "Found paired OBD adapters: ${bondedObd.joinToString { "${it.name}[${it.address}]" }}")
        }

        // AUTO-CONNECT PRIORITY: Connect straight to paired Classic SPP ("Android-Vlink") or saved MAC first!
        val autoTarget = when {
            preferClassicSpp && bondedObd.any { it.isClassicSpp } ->
                bondedObd.firstOrNull { it.isClassicSpp && it.address.equals(preferredMac, ignoreCase = true) }
                    ?: bondedObd.first { it.isClassicSpp }
            preferredMac.isNotBlank() && bondedObd.any { it.address.equals(preferredMac, ignoreCase = true) } ->
                bondedObd.first { it.address.equals(preferredMac, ignoreCase = true) }
            else -> null
        }
        if (autoTarget != null) {
            OverBoltDebugLogger.logObd("AUTO_CONNECT_PAIRED", "Preferring paired ${autoTarget.name} [${autoTarget.address}]")
            connectByMacAddress(autoTarget.address)
            return
        }

        val scanner = adapter.bluetoothLeScanner ?: run {
            val msg = if (bondedObd.isNotEmpty()) {
                "BLE Scanner unavailable — tap your paired Vgate adapter below."
            } else {
                "BLE Scanner unavailable — enable Bluetooth in Android settings."
            }
            OverBoltDebugLogger.logObd("SCAN_WARN", msg)
            _telemetry.value = _telemetry.value.copy(
                connectionState = ObdConnectionState.DISCONNECTED,
                statusDetail = msg
            )
            return
        }

        _telemetry.value = _telemetry.value.copy(
            connectionState = ObdConnectionState.SCANNING_VGATE,
            statusDetail = "Scanning BLE 5.2 for Vgate iCar Pro 2S (Android-Vlink / IOS-Vlink)..."
        )

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device ?: return
                // On Android 12-17, unbonded BLE peripherals often put their name in scanRecord.deviceName!
                val devName = result.scanRecord?.deviceName?.takeIf { it.isNotBlank() }
                    ?: device.name?.takeIf { it.isNotBlank() }
                    ?: return
                val isObd = isLikelyObdName(devName)

                val item = ScannedBleDevice(
                    name = devName,
                    address = device.address,
                    rssi = result.rssi,
                    isClassicSpp = false
                )
                val current = _discoveredDevices.value
                if (current.none { it.address == item.address }) {
                    _discoveredDevices.value = (current + item).sortedByDescending {
                        if (isLikelyObdName(it.name)) 1000 + it.rssi else it.rssi
                    }
                    if (isObd) {
                        OverBoltDebugLogger.logObd("SCAN_HIT", "Discovered OBD BLE device: $devName (${device.address}, ${result.rssi} dBm)")
                    }
                }
                if (isObd && _telemetry.value.connectionState == ObdConnectionState.SCANNING_VGATE) {
                    stopScan()
                    connectToBleDevice(device, devName)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                val msg = "BLE scan failed (code $errorCode). Ensure Vgate is awake in OBD2 port."
                OverBoltDebugLogger.logObd("SCAN_ERROR", msg)
                _telemetry.value = _telemetry.value.copy(
                    connectionState = ObdConnectionState.DISCONNECTED,
                    statusDetail = msg
                )
            }
        }
        scanCallback = callback
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        scanner.startScan(null, settings, callback)

        scope.launch {
            delay(10_000)
            if (_telemetry.value.connectionState == ObdConnectionState.SCANNING_VGATE) {
                stopScan()
                val msg = if (_discoveredDevices.value.isEmpty()) {
                    "No Vgate iCar Pro 2S found nearby. Verify Bolt ignition is ON (or tap paired adapter)."
                } else {
                    "Scan finished — tap your Vgate adapter below to connect."
                }
                OverBoltDebugLogger.logObd("SCAN_TIMEOUT", "$msg (saw ${_discoveredDevices.value.size} devices)")
                _telemetry.value = _telemetry.value.copy(
                    connectionState = ObdConnectionState.DISCONNECTED,
                    statusDetail = msg
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        scanCallback?.let { cb ->
            runCatching { bluetoothAdapter?.bluetoothLeScanner?.stopScan(cb) }
        }
        scanCallback = null
    }

    @SuppressLint("MissingPermission")
    fun connectByMacAddress(macAddress: String) {
        val adapter = bluetoothAdapter ?: return
        val knownEntry = _discoveredDevices.value.firstOrNull { it.address == macAddress }
        OverBoltDebugLogger.logUiPress("CONNECT_VGATE_DEVICE", "mac=$macAddress label=${knownEntry?.name} classic=${knownEntry?.isClassicSpp}")
        runCatching {
            val device = adapter.getRemoteDevice(macAddress)
            val useClassic = knownEntry?.isClassicSpp == true ||
                device.type == BluetoothDevice.DEVICE_TYPE_CLASSIC ||
                (device.name?.contains("Android-Vlink", ignoreCase = true) == true)
            if (useClassic) {
                connectToClassicSppDevice(device, knownEntry?.name ?: device.name ?: macAddress)
            } else {
                connectToBleDevice(device, knownEntry?.name ?: device.name ?: macAddress)
            }
        }.onFailure { err ->
            val msg = "Could not connect to $macAddress: ${err.message}"
            OverBoltDebugLogger.logObd("CONNECT_ERROR", msg)
            _telemetry.value = _telemetry.value.copy(
                connectionState = ObdConnectionState.DISCONNECTED,
                statusDetail = msg
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectToClassicSppDevice(device: BluetoothDevice, label: String) {
        manualDisconnectRequested = false
        lastTargetMac = device.address
        lastTargetLabel = label
        stopSafetySimulation()
        disconnectInternal(updateUi = false)
        _telemetry.value = _telemetry.value.copy(
            connectionState = ObdConnectionState.CONNECTING_GATT,
            connectedDeviceLabel = label,
            statusDetail = "Opening Bluetooth Classic SPP channel to $label..."
        )
        OverBoltDebugLogger.logObd("SPP_CONNECT", "Connecting Classic RFCOMM to $label (${device.address})")
        pollingJob = scope.launch(Dispatchers.IO) {
            runCatching {
                bluetoothAdapter?.cancelDiscovery()
                val socket = device.createRfcommSocketToServiceRecord(sppRfcommUuid)
                socket.connect()
                classicSocket = socket
                classicIn = socket.inputStream
                classicOut = socket.outputStream
                bleReconnectAttempts = 0
                onAdapterConnected(device.address, label, true)
                OverBoltDebugLogger.logObd("SPP_CONNECTED", "Classic RFCOMM connected to $label")
                _telemetry.value = _telemetry.value.copy(
                    connectionState = ObdConnectionState.INITIALIZING_ELM327,
                    statusDetail = "Classic SPP linked ($label) — initializing ELM327..."
                )
                runElm327BoltPollingLoopInternal()
            }.onFailure { err ->
                OverBoltDebugLogger.logObd("SPP_FAIL", "Classic RFCOMM failed (${err.message}); checking BLE fallback...")
                // Try paired BLE adapter if available, else direct BLE on same device
                val bleFallback = _discoveredDevices.value.firstOrNull { !it.isClassicSpp }
                if (bleFallback != null && bleFallback.address != device.address) {
                    val altDev = bluetoothAdapter?.getRemoteDevice(bleFallback.address)
                    if (altDev != null) {
                        connectToBleDevice(altDev, bleFallback.name)
                        return@onFailure
                    }
                }
                connectToBleDevice(device, label)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectToBleDevice(device: BluetoothDevice, label: String) {
        manualDisconnectRequested = false
        lastTargetMac = device.address
        lastTargetLabel = label
        stopSafetySimulation()
        disconnectInternal(updateUi = false)
        servicesDiscoveryStarted = false
        _telemetry.value = _telemetry.value.copy(
            connectionState = ObdConnectionState.CONNECTING_GATT,
            connectedDeviceLabel = label,
            statusDetail = "Opening BLE 5.2 GATT channel to $label..."
        )
        OverBoltDebugLogger.logObd("BLE_CONNECT", "connectGatt(TRANSPORT_LE) to $label (${device.address})")
        bluetoothGatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            OverBoltDebugLogger.logObd("BLE_STATE", "status=$status newState=$newState")
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                bleReconnectAttempts = 0
                onAdapterConnected(gatt.device.address, lastTargetLabel.ifBlank { gatt.device.name ?: gatt.device.address }, false)
                _telemetry.value = _telemetry.value.copy(
                    connectionState = ObdConnectionState.INITIALIZING_ELM327,
                    statusDetail = "Negotiating BLE MTU 512 & discovering Vgate services..."
                )
                // Request 512-byte MTU so multi-frame Bolt CAN replies are never truncated
                val mtuRequested = runCatching { gatt.requestMtu(512) }.getOrDefault(false)
                OverBoltDebugLogger.logObd("BLE_MTU", "requestMtu(512) returned $mtuRequested")
                if (!mtuRequested) {
                    triggerDiscoverServicesOnce(gatt)
                } else {
                    mtuFallbackJob?.cancel()
                    mtuFallbackJob = scope.launch {
                        delay(1500L)
                        triggerDiscoverServicesOnce(gatt)
                    }
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                mtuFallbackJob?.cancel()
                pollingJob?.cancel()
                OverBoltDebugLogger.logObd("BLE_DISCONNECTED", "GATT disconnected (status=$status, manual=$manualDisconnectRequested, retries=$bleReconnectAttempts)")

                // Auto-recover from transient Android 17 BLE status=147 / 8 / 19 drops (prefer Classic SPP if bonded!)
                if (!manualDisconnectRequested && (status == 147 || status == 8 || status == 19) && bleReconnectAttempts < 2) {
                    bleReconnectAttempts++
                    val classicBonded = _discoveredDevices.value.firstOrNull { it.isClassicSpp }
                    _telemetry.value = _telemetry.value.copy(
                        connectionState = ObdConnectionState.CONNECTING_GATT,
                        statusDetail = if (classicBonded != null) {
                            "BLE dropped (status=$status) — switching to rock-solid Classic SPP (${classicBonded.name})..."
                        } else {
                            "BLE dropped (status=$status) — auto-reconnecting ($bleReconnectAttempts/2)..."
                        }
                    )
                    scope.launch {
                        delay(1200L)
                        if (manualDisconnectRequested) return@launch
                        if (classicBonded != null) {
                            OverBoltDebugLogger.logObd("BLE_RECOVERY", "Failing over from BLE status=$status to Classic SPP ${classicBonded.address}")
                            connectByMacAddress(classicBonded.address)
                        } else if (lastTargetMac.isNotBlank()) {
                            OverBoltDebugLogger.logObd("BLE_RECOVERY", "Retrying BLE GATT to $lastTargetMac (attempt $bleReconnectAttempts)")
                            connectByMacAddress(lastTargetMac)
                        }
                    }
                    return
                }

                _telemetry.value = _telemetry.value.copy(
                    connectionState = ObdConnectionState.DISCONNECTED,
                    statusDetail = "Vgate iCar Pro 2S disconnected (status=$status — car off or out of range)."
                )
            }
        }

        @SuppressLint("MissingPermission")
        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            mtuFallbackJob?.cancel()
            OverBoltDebugLogger.logObd("BLE_MTU_CHANGED", "Negotiated MTU=$mtu (status=$status)")
            triggerDiscoverServicesOnce(gatt)
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                OverBoltDebugLogger.logObd("BLE_SERVICES_ERR", "onServicesDiscovered failed status=$status")
                disconnect()
                return
            }

            val svcSummary = gatt.services.joinToString { svc ->
                val chars = svc.characteristics.joinToString(",") { c ->
                    "${c.uuid.toString().substring(4, 8)}(p=0x${c.properties.toString(16)})"
                }
                "${svc.uuid.toString().substring(4, 8)}[$chars]"
            }
            OverBoltDebugLogger.logObd("BLE_SERVICES", "Discovered: $svcSummary")

            val targetService = candidateServiceUuids.firstNotNullOfOrNull { gatt.getService(it) }
                ?: gatt.services.firstOrNull { svc ->
                    svc.characteristics.any {
                        (it.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE)) != 0
                    }
                }

            if (targetService == null) {
                val msg = "No compatible ELM327 BLE serial service found on device."
                OverBoltDebugLogger.logObd("BLE_NO_SERVICE", msg)
                _telemetry.value = _telemetry.value.copy(
                    connectionState = ObdConnectionState.DISCONNECTED,
                    statusDetail = msg
                )
                disconnect()
                return
            }

            // Explicit Vgate iCar Pro 2S 18F0 -> 2AF1 (Write) / 2AF0 (Notify) preference
            writeCharacteristic = targetService.getCharacteristic(uuidVgateWrite2AF1)
                ?: targetService.characteristics.firstOrNull {
                    (it.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) != 0
                }
            notifyCharacteristic = targetService.getCharacteristic(uuidVgateNotify2AF0)
                ?: targetService.characteristics.firstOrNull {
                    (it.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE)) != 0
                }

            val writeChar = writeCharacteristic
            val notifyChar = notifyCharacteristic
            if (writeChar == null || notifyChar == null) {
                OverBoltDebugLogger.logObd("BLE_CHAR_MISSING", "writeChar=$writeChar notifyChar=$notifyChar")
                disconnect()
                return
            }

            // CRITICAL FIX: Match the Vgate characteristic's actual supported write property!
            activeWriteType = if ((writeChar.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            } else {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            }

            OverBoltDebugLogger.logObd(
                "BLE_CHARS_BOUND",
                "svc=${targetService.uuid} write=${writeChar.uuid} (type=$activeWriteType, props=0x${writeChar.properties.toString(16)}) notify=${notifyChar.uuid}"
            )

            gatt.setCharacteristicNotification(notifyChar, true)
            val descriptor = notifyChar.getDescriptor(cccdUuid)
            if (descriptor != null) {
                val enableValue = if ((notifyChar.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                } else {
                    BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val res = gatt.writeDescriptor(descriptor, enableValue)
                    OverBoltDebugLogger.logObd("BLE_CCCD_WRITE", "API33+ writeDescriptor result=$res")
                } else {
                    @Suppress("DEPRECATION")
                    descriptor.value = enableValue
                    @Suppress("DEPRECATION")
                    val res = gatt.writeDescriptor(descriptor)
                    OverBoltDebugLogger.logObd("BLE_CCCD_WRITE", "Legacy writeDescriptor result=$res")
                }
            } else {
                startElm327BoltPollingLoop()
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            OverBoltDebugLogger.logObd("BLE_CCCD_DONE", "onDescriptorWrite status=$status")
            startElm327BoltPollingLoop()
        }

        @Deprecated("Legacy API callback for API < 33")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            @Suppress("DEPRECATION")
            handleIncomingBleBytes(characteristic.value ?: ByteArray(0))
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleIncomingBleBytes(value)
        }
    }

    @SuppressLint("MissingPermission")
    private fun triggerDiscoverServicesOnce(gatt: BluetoothGatt) {
        if (servicesDiscoveryStarted) return
        servicesDiscoveryStarted = true
        gatt.discoverServices()
    }

    private fun handleIncomingBleBytes(bytes: ByteArray) {
        val chunk = bytes.toString(Charsets.UTF_8)
        val completedReply: String? = synchronized(bufferLock) {
            responseBuffer.append(chunk)
            if (responseBuffer.contains(">")) {
                val full = responseBuffer.toString()
                responseBuffer.clear()
                full
            } else {
                null
            }
        }
        if (completedReply != null) {
            pendingCommandDeferred?.complete(completedReply)
        }
    }

    /**
     * Thread-safe, serialized ELM327 command sender supporting BOTH BLE 5.2 GATT and Classic SPP.
     */
    @SuppressLint("MissingPermission")
    suspend fun sendAtOrPidCommand(command: String, timeoutMs: Long = 2200L): String = commandMutex.withLock {
        val payload = "$command\r".toByteArray(Charsets.UTF_8)

        // Path A: Bluetooth Classic SPP RFCOMM socket (Android-Vlink)
        val outStream = classicOut
        val inStream = classicIn
        if (outStream != null && inStream != null) {
            return@withLock withTimeoutOrNull(timeoutMs) {
                runCatching {
                    // Drain any stale bytes
                    while (inStream.available() > 0) inStream.read()
                    outStream.write(payload)
                    outStream.flush()
                    val sb = StringBuilder()
                    val buf = ByteArray(256)
                    val deadline = System.currentTimeMillis() + timeoutMs
                    while (System.currentTimeMillis() < deadline) {
                        if (inStream.available() > 0) {
                            val n = inStream.read(buf)
                            if (n > 0) {
                                sb.append(String(buf, 0, n, Charsets.UTF_8))
                                if (sb.contains(">")) break
                            }
                        } else {
                            delay(12L)
                        }
                    }
                    sb.toString()
                }.getOrDefault("")
            } ?: ""
        }

        // Path B: BLE 5.2 GATT Characteristic Write (IOS-Vlink)
        val gatt = bluetoothGatt ?: return@withLock ""
        val writeChar = writeCharacteristic ?: return@withLock ""
        synchronized(bufferLock) { responseBuffer.clear() }
        val deferred = CompletableDeferred<String>()
        pendingCommandDeferred = deferred

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val statusCode = gatt.writeCharacteristic(writeChar, payload, activeWriteType)
            if (statusCode != android.bluetooth.BluetoothStatusCodes.SUCCESS) {
                // Fallback automatically to alternate write type if Vgate firmware rejected the first!
                val fallbackType = if (activeWriteType == BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) {
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                } else {
                    BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                }
                val retryCode = gatt.writeCharacteristic(writeChar, payload, fallbackType)
                OverBoltDebugLogger.logObd("BLE_WRITE_RETRY", "cmd=$command firstCode=$statusCode retryType=$fallbackType retryCode=$retryCode")
                if (retryCode == android.bluetooth.BluetoothStatusCodes.SUCCESS) {
                    activeWriteType = fallbackType
                }
            }
        } else {
            @Suppress("DEPRECATION")
            writeChar.writeType = activeWriteType
            @Suppress("DEPRECATION")
            writeChar.value = payload
            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(writeChar)
        }

        return@withLock withTimeoutOrNull(timeoutMs) { deferred.await() } ?: ""
    }

    private fun startElm327BoltPollingLoop() {
        pollingJob?.cancel()
        pollingJob = scope.launch(Dispatchers.IO) {
            runElm327BoltPollingLoopInternal()
        }
    }

    /**
     * Verified 2021 Chevrolet Bolt EV ELM327 initialization and polling loop.
     * Every command + raw response is captured cleanly to `OverBoltDebugLogger` and on-screen trace.
     */
    private suspend fun runElm327BoltPollingLoopInternal() {
        // Give Vgate UART 200ms to settle after CCCD subscribe
        delay(200L)
        val atzReply = sendAtOrPidCommand("ATZ", 3000L).replace("\r", " ").replace("\n", " ").trim()
        val atiReply = sendAtOrPidCommand("ATI", 1500L).replace("\r", " ").replace("\n", " ").trim()
        appendObdTrace("ATZ -> ${atzReply.ifBlank { "(timeout)" }} | ATI -> ${atiReply.ifBlank { "(timeout)" }}")

        val elmDetected = atzReply.contains("ELM", true) ||
            atiReply.contains("ELM", true) ||
            atzReply.contains("vLinker", true) ||
            atiReply.contains("OBD", true) ||
            atzReply.contains("OK", true)

        if (!elmDetected) {
            val rvProbe = sendAtOrPidCommand("ATRV", 1500L).trim()
            appendObdTrace("ATRV probe -> ${rvProbe.ifBlank { "(silent)" }}")
            if (!rvProbe.contains("V", true)) {
                val errMsg = "Vgate BLE connected but ELM327 did not reply to ATZ/ATRV. Unplug & re-seat Vgate or check Bluetooth."
                OverBoltDebugLogger.logObd("ELM_NO_REPLY", errMsg)
                _telemetry.value = _telemetry.value.copy(
                    connectionState = ObdConnectionState.DISCONNECTED,
                    statusDetail = errMsg
                )
                return
            }
        }

        val versionLabel = (atiReply.ifBlank { atzReply }).replace(">", "").trim().take(36)
        // Standard 2021 Chevrolet Bolt EV CAN 11-bit 500kbps setup (exact order per v2.1+ CAN Bible)
        sendAtOrPidCommand("ATE0")   // Echo Off
        sendAtOrPidCommand("ATL0")   // Linefeeds Off
        sendAtOrPidCommand("ATS0")   // Spaces Off
        sendAtOrPidCommand("ATH1")   // Headers On (11-bit CAN IDs like 7EC/7E9/641 prevent cross-ECU collisions)
        sendAtOrPidCommand("ATSP6")  // ISO 15765-4 CAN 11-bit 500 kbaud (2021 Bolt EV HS-CAN — NEVER ATSP7)
        sendAtOrPidCommand("ATST96") // 600ms ECU timeout (prevents premature NO DATA on BECM wake)
        sendAtOrPidCommand("ATAL")   // Allow Long (>7 byte) ISO-TP messages
        sendAtOrPidCommand("ATCAF1") // CAN Auto Formatting ON
        sendAtOrPidCommand("ATCFC1") // CAN Flow Control ON (for multi-frame ISO-TP replies!)

        _telemetry.value = _telemetry.value.copy(
            connectionState = ObdConnectionState.CONNECTED_LIVE_CAN,
            elmVersionString = versionLabel,
            statusDetail = "Live 2021 Bolt CAN Bus ($versionLabel)"
        )
        OverBoltDebugLogger.logObd("ELM_READY", "Initialized 2021 Bolt EV CAN (ATH1/ATSP6/ATST96) on $versionLabel")

        var cycleCount = 0
        var parkedLowVoltTicks = 0
        var passiveParkedMode = false
        var lastRescueTriggerMs = 0L

        // Cycle-0 auto-discovered winning ECU/PID routes so cycles 1+ stay fast (~1Hz) on 2021 Bolt EV
        var activeVoltRoute: Pair<String, String>? = null       // (header, pid) -> e.g., ("7E1","222885") or ("7E4","22436B")
        var activeAmpRoute: Triple<String, String, Double>? = null // (header, pid, divisor) -> e.g., ("7E1","222414",20.0)
        var activeHeaterRoute: Pair<String, String>? = null     // ("7E2","224200") / ("7E2","222887") / ("7E4","224200")
        var activeAcRoute: Pair<String, String>? = null         // ("7E2","224201") / ("7E2","222487") / ("7E4","224201")
        var activeTpmsRoute: Triple<String, String, List<String>>? = null // (header, rx, 4 PIDs)
        var auto96CellScanDone = false

        suspend fun selectEcu(txHeader: String, rxFilter: String?) {
            if (rxFilter.isNullOrBlank()) {
                sendAtOrPidCommand("AT CRA")
            } else {
                sendAtOrPidCommand("AT CRA $rxFilter")
            }
            sendAtOrPidCommand("AT SH $txHeader")
        }

        while (pollingJob?.isActive != false && (bluetoothGatt != null || classicSocket != null)) {
            try {
                // ------------------------------------------------------------------
                // 1. DIRECT 12V PIN 16 VOLTAGE (`ATRV` — NEVER wakes the CAN bus!)
                // ------------------------------------------------------------------
                val rvRaw = sendAtOrPidCommand(BoltObdPidDictionary.PID_12V_AUX_BATTERY_VOLTS)
                val aux12v = Regex("(\\d+\\.\\d+)").find(rvRaw)?.groupValues?.get(1)?.toDoubleOrNull()
                    ?: _telemetry.value.aux12vVolts

                val curSnapshot = _telemetry.value
                val isUnpluggedParkedLowVolt = curSnapshot.speedMph < 0.5 &&
                    !curSnapshot.isChargerPluggedIn &&
                    aux12v in 6.0..12.85

                // Parked 12V CAN-Wakeup Guard: ONLY engages when Pin 16 stays <12.85V (DC-DC off)
                if (!passiveParkedMode && isUnpluggedParkedLowVolt) {
                    parkedLowVoltTicks++
                    if (parkedLowVoltTicks >= 4) {
                        passiveParkedMode = true
                        appendObdTrace("12V Sleep Guard engaged (${String.format(Locale.US, "%.2f", aux12v)}V) — pausing Mode 22 queries")
                    }
                } else if (passiveParkedMode && aux12v >= 13.10) {
                    passiveParkedMode = false
                    parkedLowVoltTicks = 0
                    appendObdTrace("DC-DC awake (${String.format(Locale.US, "%.2f", aux12v)}V) — resuming live CAN polling")
                } else if (!isUnpluggedParkedLowVolt) {
                    parkedLowVoltTicks = 0
                }

                if (passiveParkedMode) {
                    val nowMs = System.currentTimeMillis()
                    var rescueFired = curSnapshot.is12vAutoRescueTriggered
                    if (aux12v in 6.0..11.85 && (nowMs - lastRescueTriggerMs) > 30 * 60_000L) {
                        lastRescueTriggerMs = nowMs
                        rescueFired = true
                        OverBoltDebugLogger.logObd("12V_RESCUE", "Triggered 12V Auto-Rescue at ${aux12v}V")
                        on12vAutoRescueNeeded(aux12v)
                    } else if (aux12v >= 12.4) {
                        rescueFired = false
                    }

                    _telemetry.value = curSnapshot.copy(
                        aux12vVolts = aux12v,
                        isPassiveParkedAtRvMode = true,
                        is12vAutoRescueTriggered = rescueFired,
                        lastPassiveAtRvCheckMs = nowMs,
                        statusDetail = if (rescueFired) {
                            "12V AUTO-RESCUE TRIGGERED (${String.format(Locale.US, "%.2f", aux12v)}V) • Remote Climate requested"
                        } else {
                            "Parked CAN-Wakeup Guard Active (ATRV-only • ${String.format(Locale.US, "%.2f", aux12v)}V)"
                        },
                        lastUpdatedEpochMs = nowMs
                    )
                    delay(60_000L)
                    continue
                }

                // ------------------------------------------------------------------
                // 2. BECM / BATTERY PACK (TX Header 7E4 -> RX Filter 7EC)
                // ------------------------------------------------------------------
                selectEcu(BoltObdPidDictionary.HEADER_BECM_BATTERY_PACK, BoltObdPidDictionary.RX_BECM_BATTERY_PACK)

                // 2A. Displayed Dash SoC (228334) & HD Raw SoC (2243AF)
                val dispSocRaw = sendAtOrPidCommand(BoltObdPidDictionary.PID_HV_SOC_DISPLAYED)
                val dispSocDecoded = BoltObdPidDictionary.decodeDisplayedSocPercent(
                    BoltObdPidDictionary.parseMode22Payload(dispSocRaw, BoltObdPidDictionary.PID_HV_SOC_DISPLAYED)
                )

                val hdSocRaw = sendAtOrPidCommand(BoltObdPidDictionary.PID_HV_SOC_RAW_HD)
                val hdSocDecoded = BoltObdPidDictionary.decodeHdRawSocPercent(
                    BoltObdPidDictionary.parseMode22Payload(hdSocRaw, BoltObdPidDictionary.PID_HV_SOC_RAW_HD)
                )

                // 2B. HV Battery Pack Average Temperature (22434F -> fallback 224343)
                val tempRaw = sendAtOrPidCommand(BoltObdPidDictionary.PID_HV_BATTERY_TEMP_AVG)
                var packTempF = BoltObdPidDictionary.decodeTempFahrenheit(
                    BoltObdPidDictionary.parseMode22Payload(tempRaw, BoltObdPidDictionary.PID_HV_BATTERY_TEMP_AVG)
                )
                if (packTempF == null) {
                    val tempAltRaw = sendAtOrPidCommand(BoltObdPidDictionary.PID_HV_BATTERY_TEMP_ALT)
                    packTempF = BoltObdPidDictionary.decodeTempFahrenheit(
                        BoltObdPidDictionary.parseMode22Payload(tempAltRaw, BoltObdPidDictionary.PID_HV_BATTERY_TEMP_ALT)
                    )
                }

                // 2C. On-Board AC Wall Charger Volts (224368), Amps (224369), Battery Heater (22436A / 2241B6)
                val acVoltsRaw = sendAtOrPidCommand(BoltObdPidDictionary.PID_AC_CHARGE_LINE_VOLTS)
                val acWallV = BoltObdPidDictionary.decodeAcChargerVolts(
                    BoltObdPidDictionary.parseMode22Payload(acVoltsRaw, BoltObdPidDictionary.PID_AC_CHARGE_LINE_VOLTS)
                )
                val acAmpsRaw = sendAtOrPidCommand(BoltObdPidDictionary.PID_CHARGER_PILOT_AMPS)
                val acPilotA = BoltObdPidDictionary.decodeAcChargerAmps(
                    BoltObdPidDictionary.parseMode22Payload(acAmpsRaw, BoltObdPidDictionary.PID_CHARGER_PILOT_AMPS)
                )
                val battHeatRaw = sendAtOrPidCommand(BoltObdPidDictionary.PID_BATTERY_HEATER_POWER_KW)
                var battHeatKw = BoltObdPidDictionary.decodeAuxiliaryPowerKw(
                    BoltObdPidDictionary.parseMode22Payload(battHeatRaw, BoltObdPidDictionary.PID_BATTERY_HEATER_POWER_KW)
                )
                if (battHeatKw == null) {
                    val battHeatAltRaw = sendAtOrPidCommand(BoltObdPidDictionary.PID_BATTERY_HEATER_POWER_ALT)
                    battHeatKw = BoltObdPidDictionary.decodeAuxiliaryPowerKw(
                        BoltObdPidDictionary.parseMode22Payload(battHeatAltRaw, BoltObdPidDictionary.PID_BATTERY_HEATER_POWER_ALT)
                    )
                }

                // 2D. HV Pack Voltage & Current on 7E4 (only probe BECM candidates on cycle 0 or if cached on 7E4)
                var volts: Double? = null
                var amps: Double? = null
                if (activeVoltRoute?.first == BoltObdPidDictionary.HEADER_BECM_BATTERY_PACK) {
                    val pid = activeVoltRoute!!.second
                    val raw = sendAtOrPidCommand(pid)
                    volts = BoltObdPidDictionary.decodePackVoltage(BoltObdPidDictionary.parseMode22Payload(raw, pid))
                } else if (activeVoltRoute == null && (cycleCount == 0 || cycleCount % 20 == 0)) {
                    val becmVoltPids = listOf(
                        BoltObdPidDictionary.PID_HV_BUS_VOLTAGE_BECM,
                        BoltObdPidDictionary.PID_HV_PACK_VOLTAGE_ALT,
                        BoltObdPidDictionary.PID_HV_PACK_VOLTAGE
                    )
                    val traceBuf = mutableListOf<String>()
                    for (pid in becmVoltPids) {
                        val raw = sendAtOrPidCommand(pid)
                        traceBuf.add("$pid='${raw.cleanShort()}'")
                        val decoded = BoltObdPidDictionary.decodePackVoltage(BoltObdPidDictionary.parseMode22Payload(raw, pid))
                        if (decoded != null) {
                            volts = decoded
                            activeVoltRoute = BoltObdPidDictionary.HEADER_BECM_BATTERY_PACK to pid
                            break
                        }
                    }
                    if (cycleCount == 0) appendObdTrace("7E4 volts probe: ${traceBuf.joinToString(" ")}")
                }

                if (activeAmpRoute?.first == BoltObdPidDictionary.HEADER_BECM_BATTERY_PACK) {
                    val pid = activeAmpRoute!!.second
                    val raw = sendAtOrPidCommand(pid)
                    amps = BoltObdPidDictionary.decodePackCurrentAmps(
                        BoltObdPidDictionary.parseMode22Payload(raw, pid),
                        divisor = activeAmpRoute!!.third
                    )
                }

                // 2E. Pack Capacity in Ah (2245F9 -> 2241A3) every 10 cycles + Lifetime BECM kWh every 30 cycles
                var measuredAh: Double? = null
                var lifetimeAc: Double? = null
                var lifetimeDcfc: Double? = null
                var lifetimeDisch: Double? = null
                var lifetimeRegen: Double? = null
                if (cycleCount % 10 == 0) {
                    val cap2019Raw = sendAtOrPidCommand(BoltObdPidDictionary.PID_HV_CAPACITY_2019_PLUS_AH)
                    measuredAh = BoltObdPidDictionary.decodeBatteryCapacity2019PlusAh(
                        BoltObdPidDictionary.parseMode22Payload(cap2019Raw, BoltObdPidDictionary.PID_HV_CAPACITY_2019_PLUS_AH)
                    )
                    if (measuredAh == null) {
                        val cap2017Raw = sendAtOrPidCommand(BoltObdPidDictionary.PID_HV_CAPACITY_2017_2018_AH)
                        measuredAh = BoltObdPidDictionary.decodeBatteryCapacity2017Ah(
                            BoltObdPidDictionary.parseMode22Payload(cap2017Raw, BoltObdPidDictionary.PID_HV_CAPACITY_2017_2018_AH)
                        )
                    }
                    if (cycleCount == 0) {
                        appendObdTrace(
                            "7E4 init: 228334='${dispSocRaw.cleanShort()}' 2243AF='${hdSocRaw.cleanShort()}' " +
                                "22434F='${tempRaw.cleanShort()}' 2245F9='${cap2019Raw.cleanShort()}'"
                        )
                    }
                }
                if (cycleCount % 30 == 0) {
                    suspend fun queryLifetime(primaryPid: String, altPid: String): Double? {
                        val pRaw = sendAtOrPidCommand(primaryPid)
                        val pVal = BoltObdPidDictionary.decodeLifetimeKwhMilli(
                            BoltObdPidDictionary.parseMode22Payload(pRaw, primaryPid)
                        )
                        if (pVal != null) return pVal
                        val aRaw = sendAtOrPidCommand(altPid)
                        return BoltObdPidDictionary.decodeLifetimeKwh(
                            BoltObdPidDictionary.parseMode22Payload(aRaw, altPid)
                        )
                    }
                    lifetimeAc = queryLifetime(
                        BoltObdPidDictionary.PID_LIFETIME_KWH_CHARGED_AC,
                        BoltObdPidDictionary.PID_LIFETIME_KWH_CHARGED_AC_ALT
                    )
                    lifetimeDcfc = queryLifetime(
                        BoltObdPidDictionary.PID_LIFETIME_KWH_CHARGED_DCFC,
                        BoltObdPidDictionary.PID_LIFETIME_KWH_CHARGED_DCFC_ALT
                    )
                    lifetimeDisch = queryLifetime(
                        BoltObdPidDictionary.PID_LIFETIME_KWH_DISCHARGED,
                        BoltObdPidDictionary.PID_LIFETIME_KWH_DISCHARGED_ALT
                    )
                    lifetimeRegen = queryLifetime(
                        BoltObdPidDictionary.PID_LIFETIME_KWH_REGEN,
                        BoltObdPidDictionary.PID_LIFETIME_KWH_REGEN_ALT
                    )
                    if (cycleCount == 0) {
                        appendObdTrace("7E4 life: AC=${lifetimeAc ?: "n/a"} DCFC=${lifetimeDcfc ?: "n/a"} REG=${lifetimeRegen ?: "n/a"}")
                    }
                }

                // 2F. AUTO OR ON-DEMAND 96-CELL BALANCE SCAN ON 7E4 (runs cleanly inside the polling loop!)
                if ((!auto96CellScanDone && cycleCount == 2 && _telemetry.value.cell96Voltages.isEmpty()) || cellScanRequested) {
                    auto96CellScanDone = true
                    cellScanRequested = false
                    run96CellScanInsideLoop()
                }

                // ------------------------------------------------------------------
                // 3. HPCM2 HYBRID POWERTRAIN (TX Header 7E1 -> RX Filter 7E9)
                //    2021 Bolt EV primary HV Bus Volts (222885 / 222429), HV Amps (222414), Gear & Brake
                // ------------------------------------------------------------------
                val need7E1 = activeVoltRoute == null ||
                    activeVoltRoute?.first == BoltObdPidDictionary.HEADER_EBCM_HYBRID_POWERTRAIN ||
                    activeAmpRoute == null ||
                    activeAmpRoute?.first == BoltObdPidDictionary.HEADER_EBCM_HYBRID_POWERTRAIN ||
                    cycleCount % 3 == 0

                var gearPos: String? = null
                var brakeKpa: Double? = null
                if (need7E1) {
                    selectEcu(BoltObdPidDictionary.HEADER_EBCM_HYBRID_POWERTRAIN, BoltObdPidDictionary.RX_EBCM_HYBRID_POWERTRAIN)

                    // HV Voltage on 7E1 (222885 or 222429)
                    if (volts == null) {
                        val candPids = if (activeVoltRoute?.first == BoltObdPidDictionary.HEADER_EBCM_HYBRID_POWERTRAIN) {
                            listOf(activeVoltRoute!!.second)
                        } else {
                            listOf(BoltObdPidDictionary.PID_HV_PACK_VOLTAGE_HPCM2, BoltObdPidDictionary.PID_HV_PACK_VOLTAGE)
                        }
                        val vTrace = mutableListOf<String>()
                        for (pid in candPids) {
                            val raw = sendAtOrPidCommand(pid)
                            vTrace.add("$pid='${raw.cleanShort()}'")
                            val decoded = BoltObdPidDictionary.decodePackVoltage(BoltObdPidDictionary.parseMode22Payload(raw, pid))
                            if (decoded != null) {
                                volts = decoded
                                activeVoltRoute = BoltObdPidDictionary.HEADER_EBCM_HYBRID_POWERTRAIN to pid
                                break
                            }
                        }
                        if (cycleCount == 0 && vTrace.isNotEmpty()) {
                            appendObdTrace("7E1 volts: ${vTrace.joinToString(" ")}")
                        }
                    }

                    // HV Pack Current on 7E1 (222414) — if 7E1 222414 fails on cycle 0, fallback to 7E4 22436C
                    if (amps == null) {
                        val ampPid = if (activeAmpRoute?.first == BoltObdPidDictionary.HEADER_EBCM_HYBRID_POWERTRAIN) {
                            activeAmpRoute!!.second
                        } else {
                            BoltObdPidDictionary.PID_HV_PACK_CURRENT_AMPS
                        }
                        val ampRaw = sendAtOrPidCommand(ampPid)
                        val ampBytes = BoltObdPidDictionary.parseMode22Payload(ampRaw, ampPid)
                        val decodedAmp = BoltObdPidDictionary.decodePackCurrentAmps(ampBytes, divisor = 20.0, invertSign = true)
                        if (decodedAmp != null) {
                            amps = decodedAmp
                            activeAmpRoute = Triple(BoltObdPidDictionary.HEADER_EBCM_HYBRID_POWERTRAIN, ampPid, 20.0)
                        }
                        if (cycleCount == 0) {
                            appendObdTrace("7E1 amps: $ampPid='${ampRaw.cleanShort()}' -> ${decodedAmp ?: "n/a"}A")
                        }
                        if (amps == null && cycleCount == 0) {
                            selectEcu(BoltObdPidDictionary.HEADER_BECM_BATTERY_PACK, BoltObdPidDictionary.RX_BECM_BATTERY_PACK)
                            val altRaw = sendAtOrPidCommand(BoltObdPidDictionary.PID_HV_PACK_CURRENT_ALT)
                            val altDecoded = BoltObdPidDictionary.decodePackCurrentAmps(
                                BoltObdPidDictionary.parseMode22Payload(altRaw, BoltObdPidDictionary.PID_HV_PACK_CURRENT_ALT),
                                divisor = 20.0,
                                invertSign = true
                            )
                            appendObdTrace("7E4 amps fallback: 22436C='${altRaw.cleanShort()}' -> ${altDecoded ?: "n/a"}A")
                            if (altDecoded != null) {
                                amps = altDecoded
                                activeAmpRoute = Triple(BoltObdPidDictionary.HEADER_BECM_BATTERY_PACK, BoltObdPidDictionary.PID_HV_PACK_CURRENT_ALT, 20.0)
                            }
                            selectEcu(BoltObdPidDictionary.HEADER_EBCM_HYBRID_POWERTRAIN, BoltObdPidDictionary.RX_EBCM_HYBRID_POWERTRAIN)
                        }
                    }

                    // Gear Shifter (22193E) & Hydraulic Brake (222815) every 3 cycles
                    if (cycleCount % 3 == 0) {
                        val gearRaw = sendAtOrPidCommand(BoltObdPidDictionary.PID_GEAR_SELECTOR_POSITION)
                        gearPos = BoltObdPidDictionary.decodeGearPosition(
                            BoltObdPidDictionary.parseMode22Payload(gearRaw, BoltObdPidDictionary.PID_GEAR_SELECTOR_POSITION)
                        )
                        val brkRaw = sendAtOrPidCommand(BoltObdPidDictionary.PID_HYDRAULIC_BRAKE_PRESSURE)
                        brakeKpa = BoltObdPidDictionary.decodeHydraulicBrakeKpa(
                            BoltObdPidDictionary.parseMode22Payload(brkRaw, BoltObdPidDictionary.PID_HYDRAULIC_BRAKE_PRESSURE)
                        )
                    }
                }

                // ------------------------------------------------------------------
                // 4. HVAC CLIMATE MODULE (TX Header 7E2 -> RX Filter 7EA)
                //    Cabin Coolant Heater (224200 / 222887) & A/C Compressor (224201 / 222487)
                // ------------------------------------------------------------------
                var heaterKw: Double? = null
                var acKw: Double? = null
                var cabinTempF: Double? = null
                if (cycleCount % 2 == 0) {
                    selectEcu(BoltObdPidDictionary.HEADER_HVAC_CLIMATE, BoltObdPidDictionary.RX_HVAC_CLIMATE)
                    val heaterCands = if (activeHeaterRoute != null) {
                        listOf(activeHeaterRoute!!.second)
                    } else {
                        listOf(BoltObdPidDictionary.PID_CABIN_HEATER_POWER_KW, BoltObdPidDictionary.PID_CABIN_HEATER_POWER_ALT)
                    }
                    val hTrace = mutableListOf<String>()
                    for (pid in heaterCands) {
                        val raw = sendAtOrPidCommand(pid)
                        hTrace.add("$pid='${raw.cleanShort()}'")
                        val d = BoltObdPidDictionary.decodeAuxiliaryPowerKw(BoltObdPidDictionary.parseMode22Payload(raw, pid))
                        if (d != null) {
                            heaterKw = d
                            activeHeaterRoute = BoltObdPidDictionary.HEADER_HVAC_CLIMATE to pid
                            break
                        }
                    }

                    val acCands = if (activeAcRoute != null) {
                        listOf(activeAcRoute!!.second)
                    } else {
                        listOf(BoltObdPidDictionary.PID_AC_COMPRESSOR_POWER_KW, BoltObdPidDictionary.PID_AC_COMPRESSOR_POWER_ALT)
                    }
                    for (pid in acCands) {
                        val raw = sendAtOrPidCommand(pid)
                        hTrace.add("$pid='${raw.cleanShort()}'")
                        val d = BoltObdPidDictionary.decodeAuxiliaryPowerKw(BoltObdPidDictionary.parseMode22Payload(raw, pid))
                        if (d != null) {
                            acKw = d
                            activeAcRoute = BoltObdPidDictionary.HEADER_HVAC_CLIMATE to pid
                            break
                        }
                    }

                    if (cycleCount % 6 == 0) {
                        val cabRaw = sendAtOrPidCommand(BoltObdPidDictionary.PID_CABIN_INTERIOR_TEMP)
                        cabinTempF = BoltObdPidDictionary.decodeTempFahrenheit(
                            BoltObdPidDictionary.parseMode22Payload(cabRaw, BoltObdPidDictionary.PID_CABIN_INTERIOR_TEMP)
                        )
                    }
                    if (cycleCount == 0) {
                        appendObdTrace("7E2 HVAC: ${hTrace.joinToString(" ")}")
                    }
                }

                // ------------------------------------------------------------------
                // 5. BCM 4-WHEEL TPMS PRESSURE (TX 241 -> RX 641, fallback 741 -> 749)
                //    Polled on cycle 0 + every 15 cycles so tires stay live without slowing 1Hz loop
                // ------------------------------------------------------------------
                var polledTpms: List<Double>? = null
                if (cycleCount % 15 == 0) {
                    val cachedTpms = activeTpmsRoute
                    if (cachedTpms != null) {
                        selectEcu(cachedTpms.first, cachedTpms.second)
                        val readings = cachedTpms.third.map { pid ->
                            val raw = sendAtOrPidCommand(pid)
                            BoltObdPidDictionary.decodeTpmsPsi(BoltObdPidDictionary.parseMode22Payload(raw, pid)) ?: 0.0
                        }
                        if (readings.any { it in 10.0..65.0 }) {
                            polledTpms = readings
                        }
                    } else if (cycleCount == 0 || cycleCount == 30) {
                        val bcmTargets = listOf(
                            BoltObdPidDictionary.HEADER_BCM_BOLT_TPMS to BoltObdPidDictionary.RX_BCM_BOLT_TPMS,
                            BoltObdPidDictionary.HEADER_BCM_BODY_CONTROL to BoltObdPidDictionary.RX_BCM_BODY_CONTROL
                        )
                        val tpmsLog = mutableListOf<String>()
                        outerTpms@ for ((hdr, rx) in bcmTargets) {
                            selectEcu(hdr, rx)
                            for (pidSet in BoltObdPidDictionary.TPMS_PID_CANDIDATE_SETS) {
                                val firstRaw = sendAtOrPidCommand(pidSet[0], timeoutMs = 1200L)
                                val firstPsi = BoltObdPidDictionary.decodeTpmsPsi(
                                    BoltObdPidDictionary.parseMode22Payload(firstRaw, pidSet[0])
                                )
                                tpmsLog.add("$hdr/${pidSet[0]}='${firstRaw.cleanShort()}'")
                                if (firstPsi != null) {
                                    val rest = pidSet.drop(1).map { pid ->
                                        val r = sendAtOrPidCommand(pid, timeoutMs = 1200L)
                                        BoltObdPidDictionary.decodeTpmsPsi(BoltObdPidDictionary.parseMode22Payload(r, pid)) ?: 0.0
                                    }
                                    polledTpms = listOf(firstPsi) + rest
                                    activeTpmsRoute = Triple(hdr, rx, pidSet)
                                    break@outerTpms
                                }
                            }
                        }
                        appendObdTrace("BCM TPMS probe: ${tpmsLog.take(4).joinToString(" ")}")
                    }
                }

                // ------------------------------------------------------------------
                // 6. STANDARD OBD2 BROADCAST (Header 7DF, Clear AT CRA Filter)
                //    Speed (010D), Std SoC fallback (015B), Ambient Temp (0146), Std Odo (01A6)
                // ------------------------------------------------------------------
                selectEcu(BoltObdPidDictionary.HEADER_BROADCAST_STANDARD, null)

                val speedRaw = sendAtOrPidCommand(BoltObdPidDictionary.PID_STD_VEHICLE_SPEED_KPH)
                val speedMph = BoltObdPidDictionary.decodeVehicleSpeedMph(
                    BoltObdPidDictionary.parseMode01Payload(speedRaw, BoltObdPidDictionary.PID_STD_VEHICLE_SPEED_KPH)
                )

                var stdSocFallback: Double? = null
                if (dispSocDecoded == null && hdSocDecoded == null) {
                    val stdSocRaw = sendAtOrPidCommand(BoltObdPidDictionary.PID_STD_HYBRID_PACK_SOC)
                    stdSocFallback = BoltObdPidDictionary.decodeDisplayedSocPercent(
                        BoltObdPidDictionary.parseMode01Payload(stdSocRaw, BoltObdPidDictionary.PID_STD_HYBRID_PACK_SOC)
                    )
                    if (cycleCount % 5 == 0) {
                        appendObdTrace("7DF 015B fallback -> '${stdSocRaw.cleanShort()}' (${stdSocFallback ?: "n/a"}%)")
                    }
                }

                var ambientF: Double? = null
                var odoMiles: Double? = null
                if (cycleCount % 4 == 0) {
                    val ambRaw = sendAtOrPidCommand(BoltObdPidDictionary.PID_STD_AMBIENT_AIR_TEMP)
                    ambientF = BoltObdPidDictionary.decodeTempFahrenheit(
                        BoltObdPidDictionary.parseMode01Payload(ambRaw, BoltObdPidDictionary.PID_STD_AMBIENT_AIR_TEMP)
                    )
                    val stdOdoRaw = sendAtOrPidCommand(BoltObdPidDictionary.PID_STD_ODOMETER_KM)
                    odoMiles = BoltObdPidDictionary.decodeStdOdometerMiles(
                        BoltObdPidDictionary.parseMode01Payload(stdOdoRaw, BoltObdPidDictionary.PID_STD_ODOMETER_KM)
                    )
                    if (odoMiles == null) {
                        val gmOdoRaw = sendAtOrPidCommand(BoltObdPidDictionary.PID_ODOMETER_RAW)
                        odoMiles = BoltObdPidDictionary.decodeOdometerMiles(
                            BoltObdPidDictionary.parseMode22Payload(gmOdoRaw, BoltObdPidDictionary.PID_ODOMETER_RAW)
                        )
                    }
                    if (cycleCount == 0) {
                        appendObdTrace("7DF init: 010D='${speedRaw.cleanShort()}' 0146='${ambRaw.cleanShort()}' 01A6='${stdOdoRaw.cleanShort()}'")
                    }
                }

                // ------------------------------------------------------------------
                // 7. MERGE ONLY VALIDATED READINGS INTO TELEMETRY STATE
                // ------------------------------------------------------------------
                val cur = _telemetry.value
                val finalCapacityAh = measuredAh ?: cur.measuredCapacityAh
                val finalPackKwh = if (finalCapacityAh > 50.0) {
                    BoltObdPidDictionary.calculateTotalUsablePackKwh(finalCapacityAh)
                } else {
                    cur.totalUsablePackKwh
                }
                val finalDispSoc = dispSocDecoded ?: stdSocFallback ?: hdSocDecoded ?: cur.displayedSocPercent
                val finalRawSoc = hdSocDecoded ?: dispSocDecoded ?: stdSocFallback ?: cur.rawHdSocPercent
                val finalVolts = volts ?: cur.packVoltage
                val finalAmps = amps ?: cur.packCurrentAmps
                val finalTotalKw = if (finalVolts > 100.0) {
                    BoltObdPidDictionary.calculateInstantPowerKw(finalVolts, finalAmps)
                } else {
                    cur.instantPowerKw
                }
                val finalHeaterKw = heaterKw ?: cur.cabinHeaterKw
                val finalAcKw = acKw ?: cur.acCompressorKw
                val finalBattHeatKw = battHeatKw ?: cur.batteryHeaterKw
                val finalSpeed = speedMph ?: cur.speedMph
                val finalGear = gearPos ?: if (finalSpeed > 1.0 && cur.gearPosition == "P") "D" else cur.gearPosition
                val finalBrake = brakeKpa ?: cur.hydraulicBrakeKpa
                val finalPackTempF = packTempF ?: cur.packTempFahrenheit
                val finalAmbF = ambientF ?: cur.ambientTempFahrenheit
                val finalCabinF = cabinTempF ?: cur.cabinTempFahrenheit
                val finalOdo = odoMiles ?: cur.odometerMiles
                val finalAcWallV = acWallV ?: cur.acWallVoltage
                val finalPilotA = acPilotA?.toInt() ?: cur.chargerPilotAmps
                val finalTpms = polledTpms ?: cur.rawTpmsPsi
                val pluggedIn = finalAcWallV > 80.0 || finalPilotA > 0 || finalTotalKw < -6.0

                val nowEpochMs = System.currentTimeMillis()
                val dtHours = if (cur.lastUpdatedEpochMs > 0L) {
                    ((nowEpochMs - cur.lastUpdatedEpochMs).coerceIn(0L, 15_000L)) / 3_600_000.0
                } else {
                    0.0
                }

                // Live Active-Trip & Regen Capture Integration on Real 2021 Bolt EV CAN Bus
                val isDrivingOrInGear = !pluggedIn && (finalSpeed > 1.5 || (finalGear != "P" && finalGear.isNotBlank()))
                val tripNowActive = cur.isTripActive || isDrivingOrInGear
                val tripStartEpoch = when {
                    !tripNowActive -> 0L
                    cur.activeTripStartEpochMs > 0L -> cur.activeTripStartEpochMs
                    else -> nowEpochMs
                }
                val tripStartOdo = when {
                    !tripNowActive -> 0.0
                    cur.activeTripStartOdometer > 0.0 -> cur.activeTripStartOdometer
                    finalOdo > 0.0 -> finalOdo
                    else -> 0.0
                }
                val tripStartSoc = when {
                    !tripNowActive -> 0.0
                    cur.activeTripStartSoc > 0.0 -> cur.activeTripStartSoc
                    else -> finalDispSoc
                }
                val integratedMiles = if (tripNowActive) {
                    val speedIntegrated = cur.activeTripMiles + (finalSpeed * dtHours)
                    if (tripStartOdo > 0.0 && finalOdo >= tripStartOdo) {
                        max(speedIntegrated, finalOdo - tripStartOdo)
                    } else {
                        speedIntegrated
                    }
                } else {
                    0.0
                }
                val stepKwh = finalTotalKw * dtHours
                val nextNetKwh = if (tripNowActive) {
                    (cur.activeTripNetKwh + stepKwh).coerceAtLeast(0.0)
                } else {
                    0.0
                }
                val nextRegenKwh = if (tripNowActive && stepKwh < 0.0 && !pluggedIn) {
                    cur.activeTripRegenKwh + abs(stepKwh)
                } else if (tripNowActive) {
                    cur.activeTripRegenKwh
                } else {
                    0.0
                }
                val nextRegenSamples = if (tripNowActive && !pluggedIn && finalTotalKw < -1.5 && finalBrake < 25.0) {
                    cur.activeTripRegenSamples + 1
                } else if (tripNowActive) {
                    cur.activeTripRegenSamples
                } else {
                    0
                }
                val nextFrictionSamples = if (tripNowActive && !pluggedIn && finalSpeed > 2.0 && finalBrake >= 35.0) {
                    cur.activeTripFrictionSamples + 1
                } else if (tripNowActive) {
                    cur.activeTripFrictionSamples
                } else {
                    0
                }
                val updatedRollingEff = if (integratedMiles >= 0.5 && nextNetKwh >= 0.08) {
                    (integratedMiles / nextNetKwh).coerceIn(1.5, 7.5)
                } else {
                    cur.recent5MiEfficiency
                }

                val liveSummary = buildString {
                    append("Live CAN ($versionLabel)")
                    if (finalRawSoc > 0.0) append(" • SoC ${String.format(Locale.US, "%.1f", finalRawSoc)}%")
                    if (finalVolts > 100.0) append(" • ${String.format(Locale.US, "%+.1f", finalTotalKw)} kW")
                    if (aux12v > 0.5) append(" • 12V ${String.format(Locale.US, "%.2f", aux12v)}V")
                }

                _telemetry.value = cur.copy(
                    connectionState = ObdConnectionState.CONNECTED_LIVE_CAN,
                    aux12vVolts = aux12v,
                    isPassiveParkedAtRvMode = false,
                    is12vAutoRescueTriggered = false,
                    statusDetail = liveSummary,
                    speedMph = finalSpeed,
                    gearPosition = finalGear,
                    hydraulicBrakeKpa = finalBrake,
                    isDrivingLocked = finalSpeed > 5.0,
                    measuredCapacityAh = finalCapacityAh,
                    totalUsablePackKwh = finalPackKwh,
                    rawHdSocPercent = finalRawSoc,
                    displayedSocPercent = finalDispSoc,
                    remainingKwh = BoltObdPidDictionary.calculateRemainingKwh(finalRawSoc, finalPackKwh),
                    packVoltage = finalVolts,
                    packCurrentAmps = finalAmps,
                    instantPowerKw = finalTotalKw,
                    cabinHeaterKw = finalHeaterKw,
                    acCompressorKw = finalAcKw,
                    batteryHeaterKw = finalBattHeatKw,
                    tractionMotorKw = max(0.0, finalTotalKw - finalHeaterKw - finalAcKw - finalBattHeatKw),
                    packTempFahrenheit = finalPackTempF,
                    ambientTempFahrenheit = finalAmbF,
                    cabinTempFahrenheit = finalCabinF,
                    odometerMiles = finalOdo,
                    acWallVoltage = finalAcWallV,
                    chargerPilotAmps = finalPilotA,
                    isChargerPluggedIn = pluggedIn,
                    isDcfcActive = finalTotalKw < -12.0 && finalAcWallV < 50.0,
                    rawTpmsPsi = finalTpms,
                    becmLifetimeAcKwh = lifetimeAc ?: cur.becmLifetimeAcKwh,
                    becmLifetimeDcfcKwh = lifetimeDcfc ?: cur.becmLifetimeDcfcKwh,
                    becmLifetimeDischargedKwh = lifetimeDisch ?: cur.becmLifetimeDischargedKwh,
                    becmLifetimeRegenKwh = lifetimeRegen ?: cur.becmLifetimeRegenKwh,
                    isTripActive = tripNowActive,
                    activeTripMiles = integratedMiles,
                    activeTripNetKwh = nextNetKwh,
                    activeTripRegenKwh = nextRegenKwh,
                    activeTripRegenSamples = nextRegenSamples,
                    activeTripFrictionSamples = nextFrictionSamples,
                    activeTripStartOdometer = tripStartOdo,
                    activeTripStartSoc = tripStartSoc,
                    activeTripStartEpochMs = tripStartEpoch,
                    recent5MiEfficiency = updatedRollingEff,
                    lastUpdatedEpochMs = nowEpochMs
                )

                if (cycleCount % 15 == 0) {
                    OverBoltDebugLogger.logObd(
                        "SNAPSHOT",
                        "SoC=${String.format(Locale.US, "%.1f", finalRawSoc)}% V=${String.format(Locale.US, "%.1f", finalVolts)}V " +
                            "A=${String.format(Locale.US, "%.1f", finalAmps)}A P=${String.format(Locale.US, "%.2f", finalTotalKw)}kW " +
                            "Heat=${String.format(Locale.US, "%.1f", finalHeaterKw)}kW AC=${String.format(Locale.US, "%.1f", finalAcKw)}kW " +
                            "Temp=${String.format(Locale.US, "%.1f", finalPackTempF)}F 12V=${String.format(Locale.US, "%.2f", aux12v)}V " +
                            "TPMS=${finalTpms.joinToString("/") { String.format(Locale.US, "%.0f", it) }} " +
                            "Cells=${cur.cell96Voltages.size} Odo=${String.format(Locale.US, "%.1f", finalOdo)}"
                    )
                }

                cycleCount++
            } catch (e: Exception) {
                OverBoltDebugLogger.logObd("POLL_ERR", "Transient CAN polling error: ${e.message}")
            }
            delay(850L)
        }
    }

    /**
     * Reads all 96 individual HV battery cell group voltages directly from the 2021 Bolt EV
     * BECM (`AT SH 7E4`, `AT CRA 7EC`, PIDs `224001`..`224060`, with automatic fallback to `224041`..`2240A0`).
     * Runs safely inside the serialized OBD polling loop so ECU headers never collide.
     */
    private suspend fun run96CellScanInsideLoop() {
        OverBoltDebugLogger.logObd("CELL96_START", "Starting 96-cell BECM balance scan on 7E4/7EC")
        _telemetry.value = _telemetry.value.copy(isScanning96Cells = true, cellScanProgress = 0)
        sendAtOrPidCommand("AT CRA ${BoltObdPidDictionary.RX_BECM_BATTERY_PACK}")
        sendAtOrPidCommand("AT SH ${BoltObdPidDictionary.HEADER_BECM_BATTERY_PACK}")

        // Probe cell #1 on primary range (224001) vs alternate range (224041)
        val probePrimaryPid = BoltObdPidDictionary.cellPidHexForIndex(1, BoltObdPidDictionary.CELL_VOLTAGE_BASE_PID_PRIMARY)
        val probePrimaryRaw = sendAtOrPidCommand(probePrimaryPid, timeoutMs = 1200L)
        val primaryV = BoltObdPidDictionary.decodeSingleCellVoltage(
            BoltObdPidDictionary.parseMode22Payload(probePrimaryRaw, probePrimaryPid)
        )

        val basePid: Int
        val firstVoltage: Double?
        if (primaryV != null) {
            basePid = BoltObdPidDictionary.CELL_VOLTAGE_BASE_PID_PRIMARY
            firstVoltage = primaryV
        } else {
            val probeAltPid = BoltObdPidDictionary.cellPidHexForIndex(1, BoltObdPidDictionary.CELL_VOLTAGE_BASE_PID_ALT)
            val probeAltRaw = sendAtOrPidCommand(probeAltPid, timeoutMs = 1200L)
            val altV = BoltObdPidDictionary.decodeSingleCellVoltage(
                BoltObdPidDictionary.parseMode22Payload(probeAltRaw, probeAltPid)
            )
            appendObdTrace("Cell96 probe: $probePrimaryPid='${probePrimaryRaw.cleanShort()}' $probeAltPid='${probeAltRaw.cleanShort()}'")
            if (altV != null) {
                basePid = BoltObdPidDictionary.CELL_VOLTAGE_BASE_PID_ALT
                firstVoltage = altV
            } else {
                _telemetry.value = _telemetry.value.copy(isScanning96Cells = false, cellScanProgress = 0)
                OverBoltDebugLogger.logObd("CELL96_UNAVAILABLE", "BECM did not return cell #1 voltage on 224001 or 224041")
                return
            }
        }

        val cells = ArrayList<Double>(96)
        cells.add(firstVoltage)
        for (i in 2..96) {
            if (pollingJob?.isActive == false) break
            val pid = BoltObdPidDictionary.cellPidHexForIndex(i, basePid)
            val raw = sendAtOrPidCommand(pid, timeoutMs = 900L)
            val v = BoltObdPidDictionary.decodeSingleCellVoltage(
                BoltObdPidDictionary.parseMode22Payload(raw, pid)
            )
            if (v != null) {
                cells.add(v)
            } else {
                // Keep exact cell alignment by interpolating last known neighbor if one frame glitches
                cells.add(cells.last())
            }
            if (i % 8 == 0 || i == 96) {
                _telemetry.value = _telemetry.value.copy(cellScanProgress = i)
            }
        }

        if (cells.size >= 48) {
            val minV = cells.minOrNull() ?: 0.0
            val maxV = cells.maxOrNull() ?: 0.0
            val deltaMv = (maxV - minV) * 1000.0
            val weakIdx = (cells.indexOf(minV) + 1).coerceIn(1, cells.size)
            val packSumV = cells.sum()
            val cur = _telemetry.value
            _telemetry.value = cur.copy(
                cell96Voltages = cells,
                cellDeltaMillivolts = deltaMv,
                weakestCellIndex = weakIdx,
                // If HV pack voltage PID was missing, summing all 96 series cells gives exact physical HV Pack Voltage!
                packVoltage = if (cur.packVoltage < 100.0 && cells.size == 96 && packSumV in 250.0..425.0) packSumV else cur.packVoltage,
                isScanning96Cells = false,
                cellScanProgress = cells.size
            )
            appendObdTrace(
                "Cell96 OK (${cells.size} cells): min=${String.format(Locale.US, "%.3f", minV)}V " +
                    "max=${String.format(Locale.US, "%.3f", maxV)}V Δ=${String.format(Locale.US, "%.1f", deltaMv)}mV weak=#$weakIdx"
            )
        } else {
            _telemetry.value = _telemetry.value.copy(isScanning96Cells = false, cellScanProgress = 0)
        }
    }

    private fun String.cleanShort(): String =
        this.replace("\r", " ").replace("\n", " ").replace(">", "").trim().take(24)

    /** Sends Mode 04 clear DTC command to clear buggy public DCFC handshake check-engine codes. */
    suspend fun clearStoredDtcFaults(): Boolean {
        OverBoltDebugLogger.logUiPress("CLEAR_DTC_MODE04", "Attempting OBD Mode 04 DTC clear")
        if (_telemetry.value.isSafetySimulationActive) {
            _telemetry.value = _telemetry.value.copy(activeDtcCodes = emptyList())
            return true
        }
        sendAtOrPidCommand("AT CRA")
        sendAtOrPidCommand("AT SH ${BoltObdPidDictionary.HEADER_BROADCAST_STANDARD}")
        val reply = sendAtOrPidCommand(BoltObdPidDictionary.CMD_CLEAR_STORED_DTCS)
        val ok = reply.contains("44") || reply.contains("OK")
        OverBoltDebugLogger.logObd("CLEAR_DTC_RESULT", "reply='${reply.cleanShort()}' ok=$ok")
        if (ok) {
            _telemetry.value = _telemetry.value.copy(activeDtcCodes = emptyList())
        }
        return ok
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        manualDisconnectRequested = true
        OverBoltDebugLogger.logUiPress("DISCONNECT_VGATE", "User disconnected OBD2 adapter")
        disconnectInternal(updateUi = true)
    }

    @SuppressLint("MissingPermission")
    private fun disconnectInternal(updateUi: Boolean) {
        stopScan()
        mtuFallbackJob?.cancel()
        pollingJob?.cancel()
        simulationJob?.cancel()
        runCatching {
            bluetoothGatt?.disconnect()
            bluetoothGatt?.close()
        }
        runCatching { classicSocket?.close() }
        bluetoothGatt = null
        writeCharacteristic = null
        notifyCharacteristic = null
        classicSocket = null
        classicIn = null
        classicOut = null
        servicesDiscoveryStarted = false
        if (updateUi) {
            _telemetry.value = BoltLiveTelemetry(
                connectionState = ObdConnectionState.DISCONNECTED,
                statusDetail = "Disconnected — Tap Scan Vgate iCar Pro 2S when in your Bolt"
            )
        }
    }

    // =====================================================================================
    // EXPLICIT PARK/BENCH SAFETY SIMULATION MODE (OFF BY DEFAULT)
    // =====================================================================================
    fun startSafetySimulation(scenario: String = "COMMUTE_DRIVE") {
        OverBoltDebugLogger.logUiPress("START_BENCH_SIM", "scenario=$scenario")
        disconnectInternal(updateUi = false)
        simulationJob = scope.launch(Dispatchers.Default) {
            val baseCells = List(96) { i ->
                val base = 3.842 + (sin(i * 0.35) * 0.008)
                if (i == 41 && scenario == "CELL_FAULT_TEST") base - 0.056 else base
            }
            var tick = 0
            val startOdo = 35_255.0
            var curMiles = 0.0
            var curNetKwh = 0.0
            var curRegenKwh = 0.0
            val startSoc = when (scenario) {
                "LOW_BATTERY_COACH" -> 9.4
                "DCFC_STEP_DOWN" -> 54.2
                else -> 72.5
            }
            var soc = startSoc
            val startTime = System.currentTimeMillis()

            while (isActive) {
                val speed = when (scenario) {
                    "DCFC_STEP_DOWN" -> 0.0
                    "LOW_BATTERY_COACH" -> 66.0 + sin(tick * 0.25) * 3.0
                    else -> if (tick % 16 in 12..15) 14.0 else 44.0 + sin(tick * 0.3) * 10.0
                }
                val isRegenPhase = scenario == "COMMUTE_DRIVE" && tick % 16 in 12..14
                val heaterKw = if (scenario == "LOW_BATTERY_COACH") 3.8 else 1.4
                val acKw = if (scenario == "DCFC_STEP_DOWN") 0.8 else 0.3
                val battHeatKw = 0.0
                val motorKw = when {
                    scenario == "DCFC_STEP_DOWN" -> 0.0
                    isRegenPhase -> -24.5
                    tick % 16 in 6..8 -> 0.4
                    else -> 13.5 + sin(tick * 0.4) * 5.0
                }
                val dcfcKw = if (scenario == "DCFC_STEP_DOWN") {
                    when {
                        soc >= 68.0 -> -21.8
                        soc >= 55.0 -> -36.5
                        else -> -53.2
                    }
                } else 0.0

                val totalKw = if (scenario == "DCFC_STEP_DOWN") dcfcKw else (motorKw + heaterKw + acKw + battHeatKw)
                val stepMiles = speed / 3600.0
                curMiles += stepMiles
                val stepKwh = totalKw / 3600.0
                if (scenario != "DCFC_STEP_DOWN") {
                    if (totalKw >= 0) curNetKwh += stepKwh else curRegenKwh += abs(stepKwh)
                    soc = max(4.0, soc - (stepKwh / 65.36) * 100.0)
                } else {
                    soc = (soc + 0.35).coerceAtMost(80.0)
                }

                val packVolts = 315.0 + (soc * 0.82)
                val amps = (totalKw * 1000.0) / packVolts
                val minV = baseCells.minOrNull() ?: 3.83
                val maxV = baseCells.maxOrNull() ?: 3.85
                val deltaMv = (maxV - minV) * 1000.0
                val weakIdx = (baseCells.indexOf(minV) + 1).coerceIn(1, 96)
                val simPackKwh = BoltObdPidDictionary.calculateTotalUsablePackKwh(183.4)

                _telemetry.value = BoltLiveTelemetry(
                    connectionState = ObdConnectionState.BENCH_SAFETY_SIMULATION,
                    statusDetail = "Safety Bench Simulation ($scenario) — No live CAN bus connected",
                    isSafetySimulationActive = true,
                    speedMph = speed,
                    gearPosition = if (scenario == "DCFC_STEP_DOWN") "P" else "L",
                    isDrivingLocked = false,
                    odometerMiles = startOdo + curMiles,
                    instantPowerKw = totalKw,
                    tractionMotorKw = max(0.0, motorKw),
                    cabinHeaterKw = heaterKw,
                    acCompressorKw = acKw,
                    batteryHeaterKw = battHeatKw,
                    motorTorqueNm = if (scenario == "DCFC_STEP_DOWN") 0.0 else motorKw * 6.4,
                    motorRpm = (speed * 138).toInt(),
                    hydraulicBrakeKpa = if (isRegenPhase && tick % 32 == 13) 180.0 else 0.0,
                    longitudinalGForce = if (isRegenPhase) -0.22 else 0.04,
                    displayedSocPercent = soc,
                    rawHdSocPercent = soc,
                    measuredCapacityAh = 183.4,
                    totalUsablePackKwh = simPackKwh,
                    remainingKwh = BoltObdPidDictionary.calculateRemainingKwh(soc, simPackKwh),
                    packVoltage = packVolts,
                    packCurrentAmps = amps,
                    packTempFahrenheit = if (scenario == "DCFC_STEP_DOWN") 74.0 else 58.0,
                    ambientTempFahrenheit = 34.0,
                    cabinTempFahrenheit = 70.0,
                    aux12vVolts = if (scenario == "CELL_FAULT_TEST") 11.9 else 14.3,
                    isChargerPluggedIn = scenario == "DCFC_STEP_DOWN",
                    chargerPilotAmps = if (scenario == "DCFC_STEP_DOWN") 150 else 0,
                    acWallVoltage = 0.0,
                    isDcfcActive = scenario == "DCFC_STEP_DOWN",
                    rawTpmsPsi = listOf(38.5, 38.2, 35.1, 38.4),
                    cell96Voltages = baseCells,
                    cellDeltaMillivolts = deltaMv,
                    weakestCellIndex = weakIdx,
                    activeDtcCodes = if (scenario == "CELL_FAULT_TEST") listOf("U2603", "P0BBD") else emptyList(),
                    isTripActive = scenario != "DCFC_STEP_DOWN",
                    activeTripMiles = curMiles,
                    activeTripNetKwh = max(0.02, curNetKwh),
                    activeTripRegenKwh = curRegenKwh,
                    activeTripRegenSamples = if (isRegenPhase) 24 else 18,
                    activeTripFrictionSamples = if (tick % 32 == 13) 2 else 1,
                    activeTripStartOdometer = startOdo,
                    activeTripStartSoc = startSoc,
                    activeTripStartEpochMs = startTime,
                    recent5MiEfficiency = if (scenario == "LOW_BATTERY_COACH") 3.4 else 4.3,
                    lastUpdatedEpochMs = System.currentTimeMillis()
                )
                tick++
                delay(1000L)
            }
        }
    }

    fun stopSafetySimulation() {
        simulationJob?.cancel()
        simulationJob = null
        if (_telemetry.value.isSafetySimulationActive) {
            OverBoltDebugLogger.logUiPress("STOP_BENCH_SIM", "Stopped park/bench safety simulation")
            _telemetry.value = BoltLiveTelemetry(
                connectionState = ObdConnectionState.DISCONNECTED,
                statusDetail = "Safety Bench Simulation stopped — Ready to scan Vgate iCar Pro 2S"
            )
        }
    }
}
