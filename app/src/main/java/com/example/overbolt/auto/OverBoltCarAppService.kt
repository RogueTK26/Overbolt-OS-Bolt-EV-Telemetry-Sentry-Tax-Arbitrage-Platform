package com.example.overbolt.auto

import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SessionInfo
import androidx.car.app.validation.HostValidator
import com.example.overbolt.obd.BoltLiveTelemetry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * =========================================================================================
 * OVERBOLT OS — ANDROID AUTO SHARED LIVE TELEMETRY BUS & CAR APP SERVICE
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * Android Auto does NOT display regular Android phone Activities (`MainActivity`) on the
 * Chevrolet Bolt EV's 10.2" dashboard screen. Instead, Android Auto connects to an exported
 * `CarAppService` declared in `AndroidManifest.xml` (along with `res/xml/automotive_app_desc.xml`)
 * and renders distraction-safe templates (`ListTemplate`, `PaneTemplate`, etc.).
 *
 * `OverBoltCarSharedBus` acts as a lightweight in-process bridge so whenever `OverBoltViewModel`
 * receives live Vgate iCar Pro 2S CAN frames on the phone, the Android Auto dashboard screen
 * receives the exact same live SOC %, kW draw, pack temp, and 12V battery voltage instantly!
 */
object OverBoltCarSharedBus {
    private val _latestTelemetry = MutableStateFlow(BoltLiveTelemetry())
    val latestTelemetry: StateFlow<BoltLiveTelemetry> = _latestTelemetry.asStateFlow()

    fun publishTelemetry(snapshot: BoltLiveTelemetry) {
        _latestTelemetry.value = snapshot
    }
}

/**
 * Main entry point discovered by Android Auto on the OnePlus 13 + AAWireless TWO+ + 2021 Bolt EV.
 */
class OverBoltCarAppService : CarAppService() {

    /**
     * Validates which Android Auto host apps are allowed to bind to OverBolt OS.
     * - Debug builds allow all hosts (essential for AAWireless Developer Mode, DHU, and testing).
     * - Release builds trust Google's official Android Auto & Automotive host allowlist.
     */
    override fun createHostValidator(): HostValidator {
        return if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            HostValidator.Builder(applicationContext)
                .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
                .build()
        }
    }

    override fun onCreateSession(sessionInfo: SessionInfo): Session {
        return OverBoltCarSession()
    }
}

/**
 * Represents one active connection session to the Chevrolet Bolt EV's 10.2" dash display.
 */
class OverBoltCarSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen {
        return OverBoltAutoCockpitScreen(carContext)
    }
}
