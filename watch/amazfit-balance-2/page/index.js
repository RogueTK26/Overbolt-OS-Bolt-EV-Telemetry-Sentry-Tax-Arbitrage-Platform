/**
 * =========================================================================================
 * OVERBOLT WRIST — MAIN COCKPIT & CHARGING GLANCE (AMAZFIT BALANCE 2 / ZEPP OS 3-5)
 * =========================================================================================
 *
 * Dynamically scales from 480px base layout via getDeviceInfo(), supports round (ARC bezel)
 * and square (STROKE_RECT border) watches, keeps screen awake cleanly while viewing charging,
 * and cleans up all timers/vibrator/display locks in onDestroy().
 */
import * as hmUI from '@zos/ui'
import { Vibrator } from '@zos/sensor'
import { push } from '@zos/router'
import { BasePage } from '@zeppos/zml/base-page'
import { COLORS, RPC, DEFAULTS, WATCH_BUILD } from '../shared/constants'
import { getScreenLayout, enableWatchKeepAwake, releaseWatchKeepAwake } from '../shared/display'

const vibrator = new Vibrator()

function getSocColor(soc, dcfcStage) {
  if (dcfcStage >= 2) return COLORS.GOLD
  if (soc <= 15) return COLORS.CORAL
  if (soc <= 30) return COLORS.GOLD
  return COLORS.EMERALD
}

Page(
  BasePage({
    state: {
      refreshTimer: null,
      hapticTimer: null,
      layout: null,
      widgets: {}
    },

    pulseHaptics(count = 1) {
      try {
        vibrator.stop()
        const types = vibrator.getType ? vibrator.getType() : null
        if (types && types.GENTLE_SHORT) {
          vibrator.setMode(types.GENTLE_SHORT)
        }
        vibrator.start()
        if (count > 1) {
          if (this.state.hapticTimer) clearTimeout(this.state.hapticTimer)
          this.state.hapticTimer = setTimeout(() => {
            this.state.hapticTimer = null
            try {
              vibrator.stop()
              vibrator.start()
            } catch (_) {}
          }, 320)
        }
      } catch (_) {
        try {
          vibrator.start()
        } catch (__) {}
      }
    },

    build() {
      const app = getApp()
      const cached = (app && app.globalData && app.globalData.lastStatus) || null
      const L = getScreenLayout(480)
      this.state.layout = L

      // Keep wrist display open cleanly while checking Bolt telemetry or DCFC taper
      enableWatchKeepAwake(60000)

      // Full-screen Carbon Obsidian canvas
      hmUI.createWidget(hmUI.widget.FILL_RECT, {
        x: 0,
        y: 0,
        w: L.width,
        h: L.height,
        color: COLORS.BG
      })

      // Outer SoC ring (ARC on round Balance 2; STROKE_RECT border on square watches)
      if (L.isSquare) {
        hmUI.createWidget(hmUI.widget.STROKE_RECT, {
          x: L.sx(14),
          y: L.sy(14),
          w: L.sw(452),
          h: L.sh(452),
          radius: L.sw(32),
          line_width: L.sw(10),
          color: COLORS.CARD_ALT
        })
        this.state.widgets.socFrame = hmUI.createWidget(hmUI.widget.STROKE_RECT, {
          x: L.sx(14),
          y: L.sy(14),
          w: L.sw(452),
          h: L.sh(452),
          radius: L.sw(32),
          line_width: L.sw(10),
          color: COLORS.EMERALD
        })
      } else {
        hmUI.createWidget(hmUI.widget.ARC, {
          x: L.sx(14),
          y: L.sy(14),
          w: L.sw(452),
          h: L.sh(452),
          start_angle: -225,
          end_angle: 45,
          line_width: L.sw(14),
          color: COLORS.CARD_ALT
        })

        this.state.widgets.socArc = hmUI.createWidget(hmUI.widget.ARC, {
          x: L.sx(14),
          y: L.sy(14),
          w: L.sw(452),
          h: L.sh(452),
          start_angle: -225,
          end_angle: -225,
          line_width: L.sw(14),
          color: COLORS.EMERALD
        })
      }

      // Header title
      hmUI.createWidget(hmUI.widget.TEXT, {
        x: L.sx(90),
        y: L.sy(44),
        w: L.sw(300),
        h: L.sh(34),
        text: 'OVERBOLT OS',
        color: COLORS.CYAN,
        text_size: L.sf(24),
        align_h: hmUI.align.CENTER_H
      })

      // Connection / DCFC Cliff badge
      this.state.widgets.badgeText = hmUI.createWidget(hmUI.widget.TEXT, {
        x: L.sx(56),
        y: L.sy(80),
        w: L.sw(368),
        h: L.sh(28),
        text: 'SYNCING ONEPLUS 13...',
        color: COLORS.SUBTEXT,
        text_size: L.sf(18),
        align_h: hmUI.align.CENTER_H
      })

      // Big HV Battery SoC % Readout
      this.state.widgets.socText = hmUI.createWidget(hmUI.widget.TEXT, {
        x: L.sx(70),
        y: L.sy(112),
        w: L.sw(340),
        h: L.sh(92),
        text: '--%',
        color: COLORS.EMERALD,
        text_size: L.sf(76),
        align_h: hmUI.align.CENTER_H
      })

      // Live Power kW & Station label
      this.state.widgets.powerText = hmUI.createWidget(hmUI.widget.TEXT, {
        x: L.sx(40),
        y: L.sy(208),
        w: L.sw(400),
        h: L.sh(34),
        text: '0.0 kW • Waiting for Bolt OBD2',
        color: COLORS.TEXT,
        text_size: L.sf(21),
        align_h: hmUI.align.CENTER_H
      })

      // Last Prius Trip Score & IRS Deduction
      this.state.widgets.tripText = hmUI.createWidget(hmUI.widget.TEXT, {
        x: L.sx(40),
        y: L.sy(248),
        w: L.sw(400),
        h: L.sh(32),
        text: 'Tap Actions to tag latest trip',
        color: COLORS.GOLD,
        text_size: L.sf(20),
        align_h: hmUI.align.CENTER_H
      })

      // Primary navigation row: ACTIONS & 96-CELL
      hmUI.createWidget(hmUI.widget.BUTTON, {
        x: L.sx(58),
        y: L.sy(298),
        w: L.sw(174),
        h: L.sh(64),
        radius: L.sw(18),
        normal_color: COLORS.DARK_GOLD_BG,
        press_color: COLORS.GOLD,
        color: COLORS.GOLD,
        text: 'ACTIONS',
        text_size: L.sf(22),
        click_func: () => {
          this.pulseHaptics(1)
          push({ url: 'page/actions' })
        }
      })

      hmUI.createWidget(hmUI.widget.BUTTON, {
        x: L.sx(248),
        y: L.sy(298),
        w: L.sw(174),
        h: L.sh(64),
        radius: L.sw(18),
        normal_color: COLORS.DARK_CYAN_BG,
        press_color: COLORS.CYAN,
        color: COLORS.CYAN,
        text: '96-CELL',
        text_size: L.sf(22),
        click_func: () => {
          this.pulseHaptics(1)
          push({ url: 'page/battery' })
        }
      })

      // Bottom row: 1-Tap Crimson TRAFFIC STOP trigger (activate-only) + Refresh
      hmUI.createWidget(hmUI.widget.BUTTON, {
        x: L.sx(76),
        y: L.sy(376),
        w: L.sw(210),
        h: L.sh(58),
        radius: L.sw(28),
        normal_color: COLORS.DARK_CORAL_BG,
        press_color: COLORS.CORAL,
        color: COLORS.CORAL,
        text: 'TRAFFIC STOP',
        text_size: L.sf(20),
        click_func: () => {
          this.triggerTrafficStop()
        }
      })

      hmUI.createWidget(hmUI.widget.BUTTON, {
        x: L.sx(298),
        y: L.sy(376),
        w: L.sw(106),
        h: L.sh(58),
        radius: L.sw(28),
        normal_color: COLORS.CARD,
        press_color: COLORS.CARD_ALT,
        color: COLORS.SUBTEXT,
        text: 'SYNC',
        text_size: L.sf(19),
        click_func: () => {
          this.pulseHaptics(1)
          this.fetchLiveStatus(true)
        }
      })

      this.state.widgets.versionText = hmUI.createWidget(hmUI.widget.TEXT, {
        x: L.sx(130),
        y: L.sy(438),
        w: L.sw(220),
        h: L.sh(24),
        text: `v${WATCH_BUILD.VERSION_NAME} (#${WATCH_BUILD.VERSION_CODE})`,
        color: COLORS.DIM,
        text_size: L.sf(14),
        align_h: hmUI.align.CENTER_H
      })

      if (cached) {
        this.renderStatus(cached)
      }
      this.fetchLiveStatus(false)

      // Auto-refresh every 8 seconds while screen is active
      this.state.refreshTimer = setInterval(() => {
        this.fetchLiveStatus(false)
      }, DEFAULTS.REFRESH_MS)
    },

    fetchLiveStatus(userInitiated) {
      if (userInitiated && this.state.widgets.badgeText) {
        this.state.widgets.badgeText.setProperty(hmUI.prop.TEXT, 'REFRESHING...')
      }
      this.request({ method: RPC.GET_STATUS })
        .then((data) => {
          if (!data || !data.ok) {
            const msg = (data && data.error) ? data.error : 'Open OverBolt OS on phone'
            this.state.widgets.badgeText.setProperty(hmUI.prop.TEXT, 'PHONE BRIDGE OFFLINE')
            this.state.widgets.badgeText.setProperty(hmUI.prop.COLOR, COLORS.CORAL)
            this.state.widgets.powerText.setProperty(hmUI.prop.TEXT, msg.slice(0, 32))
            return
          }
          const app = getApp()
          if (app && app.globalData) {
            app.globalData.lastStatus = data
          }
          this.renderStatus(data)
        })
        .catch(() => {
          if (this.state.widgets.badgeText) {
            this.state.widgets.badgeText.setProperty(hmUI.prop.TEXT, 'ZEPP BLE DISCONNECTED')
            this.state.widgets.badgeText.setProperty(hmUI.prop.COLOR, COLORS.CORAL)
          }
        })
    },

    renderStatus(data) {
      const soc = Math.max(0, Math.min(100, Number(data.socPercent || 0)))
      const kw = Number(data.instantPowerKw || 0)
      const dcfcStage = Number(data.dcfcCliffStage || 0)
      const socColor = getSocColor(soc, dcfcStage)

      if (this.state.widgets.socArc) {
        const endAngle = Math.round(-225 + (soc / 100) * 270)
        this.state.widgets.socArc.setProperty(hmUI.prop.END_ANGLE, endAngle)
        this.state.widgets.socArc.setProperty(hmUI.prop.COLOR, socColor)
      } else if (this.state.widgets.socFrame) {
        this.state.widgets.socFrame.setProperty(hmUI.prop.COLOR, socColor)
      }

      this.state.widgets.socText.setProperty(hmUI.prop.TEXT, `${Math.round(soc)}%`)
      this.state.widgets.socText.setProperty(hmUI.prop.COLOR, socColor)

      let badge = data.staleCache
        ? 'CACHED SNAPSHOT (PHONE SLEEP)'
        : (data.isSimulation ? 'BENCH SIM ACTIVE' : (data.connected ? 'BOLT OBD2 LIVE' : 'OBD2 STANDBY'))
      let badgeCol = data.staleCache ? COLORS.GOLD : (data.connected ? COLORS.CYAN : COLORS.SUBTEXT)
      if (!data.staleCache && data.trafficStopActive) {
        badge = data.trafficStopIsTestMode ? 'TRAFFIC STOP TEST DRILL' : 'LIVE TRAFFIC STOP ACTIVE'
        badgeCol = data.trafficStopIsTestMode ? COLORS.CYAN : COLORS.CORAL
      } else if (!data.staleCache && Number(data.familyPassRemainingMin || 0) > 0) {
        badge = `FAMILY PASS: ${Number(data.familyPassRemainingMin)}m LEFT`
        badgeCol = COLORS.CYAN
      } else if (!data.staleCache && data.sentryArmed) {
        badge = 'SENTRY MODE ARMED'
        badgeCol = COLORS.CORAL
      } else if (!data.staleCache && dcfcStage === 2) {
        badge = '68% UNPLUG CLIFF REACHED!'
        badgeCol = COLORS.GOLD
      } else if (!data.staleCache && dcfcStage === 1) {
        badge = '55% DCFC STEP-1 TAPER'
        badgeCol = COLORS.GOLD
      } else if (!data.staleCache && data.watchUpdateAvailable) {
        badge = `WATCH UPDATE READY: v${data.bundledWatchVersionName || 'NEW'}`
        badgeCol = COLORS.GOLD
      }
      this.state.widgets.badgeText.setProperty(hmUI.prop.TEXT, badge)
      this.state.widgets.badgeText.setProperty(hmUI.prop.COLOR, badgeCol)

      if (this.state.widgets.versionText) {
        const updateSuffix = data.watchUpdateAvailable ? ' • UPDATE READY' : ''
        this.state.widgets.versionText.setProperty(
          hmUI.prop.TEXT,
          `v${WATCH_BUILD.VERSION_NAME}${updateSuffix}`
        )
        this.state.widgets.versionText.setProperty(
          hmUI.prop.COLOR,
          data.watchUpdateAvailable ? COLORS.GOLD : COLORS.DIM
        )
      }

      // Trigger wrist buzz once per live DCFC stage escalation
      const app = getApp()
      if (!data.staleCache && app && app.globalData && data.dcfcHapticsEnabled !== false) {
        if (dcfcStage > app.globalData.lastAlertedDcfcStage) {
          app.globalData.lastAlertedDcfcStage = dcfcStage
          this.pulseHaptics(dcfcStage >= 2 ? 2 : 1)
        } else if (dcfcStage === 0) {
          app.globalData.lastAlertedDcfcStage = 0
        }
      }

      const sign = kw > 0 ? '+' : ''
      const station = data.stationLabel || '2021 Bolt EV'
      this.state.widgets.powerText.setProperty(hmUI.prop.TEXT, `${sign}${kw.toFixed(1)} kW • ${station}`)

      if (data.hasLastTrip) {
        const eff = Number(data.lastTripEfficiency || 0).toFixed(1)
        const irs = Number(data.lastTripIrsUsd || 0).toFixed(2)
        const tag = data.lastTripClassification || 'TRIP'
        this.state.widgets.tripText.setProperty(hmUI.prop.TEXT, `${eff} mi/kWh • $${irs} (${tag})`)
      } else {
        this.state.widgets.tripText.setProperty(hmUI.prop.TEXT, `${Number(data.remainingKwh || 0).toFixed(1)} kWh in pack`)
      }
    },

    triggerTrafficStop() {
      this.pulseHaptics(2)
      if (this.state.widgets.badgeText) {
        this.state.widgets.badgeText.setProperty(hmUI.prop.TEXT, 'STARTING TRAFFIC STOP...')
        this.state.widgets.badgeText.setProperty(hmUI.prop.COLOR, COLORS.CORAL)
      }
      this.request({ method: RPC.TRAFFIC_STOP })
        .then((res) => {
          if (res && res.ok) {
            this.pulseHaptics(2)
            this.state.widgets.badgeText.setProperty(hmUI.prop.TEXT, 'LIVE TRAFFIC STOP ACTIVE')
            this.state.widgets.badgeText.setProperty(hmUI.prop.COLOR, COLORS.CORAL)
          } else {
            this.state.widgets.badgeText.setProperty(hmUI.prop.TEXT, 'OPEN PHONE APP TO STREAM')
            this.state.widgets.badgeText.setProperty(hmUI.prop.COLOR, COLORS.GOLD)
          }
        })
        .catch(() => {
          if (this.state.widgets.badgeText) {
            this.state.widgets.badgeText.setProperty(hmUI.prop.TEXT, 'PHONE BRIDGE OFFLINE')
            this.state.widgets.badgeText.setProperty(hmUI.prop.COLOR, COLORS.CORAL)
          }
        })
    },

    onDestroy() {
      if (this.state.refreshTimer) {
        clearInterval(this.state.refreshTimer)
        this.state.refreshTimer = null
      }
      if (this.state.hapticTimer) {
        clearTimeout(this.state.hapticTimer)
        this.state.hapticTimer = null
      }
      try {
        vibrator.stop()
      } catch (_) {}
      releaseWatchKeepAwake()
    }
  })
)
