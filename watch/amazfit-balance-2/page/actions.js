/**
 * =========================================================================================
 * OVERBOLT WRIST — 1-TAP IRS TRIP CLASSIFIER & ESP32 REMOTE PRE-HEAT (ZEPP OS 3-5)
 * =========================================================================================
 */
import * as hmUI from '@zos/ui'
import { Vibrator } from '@zos/sensor'
import { back } from '@zos/router'
import { BasePage } from '@zeppos/zml/base-page'
import { COLORS, RPC } from '../shared/constants'
import { getScreenLayout, enableWatchKeepAwake, releaseWatchKeepAwake } from '../shared/display'

const vibrator = new Vibrator()

function buzz() {
  try {
    vibrator.stop()
    vibrator.start()
  } catch (_) {}
}

Page(
  BasePage({
    state: {
      widgets: {}
    },

    build() {
      const app = getApp()
      const cached = (app && app.globalData && app.globalData.lastStatus) || null
      const L = getScreenLayout(480)
      enableWatchKeepAwake(45000)

      hmUI.createWidget(hmUI.widget.FILL_RECT, {
        x: 0,
        y: 0,
        w: L.width,
        h: L.height,
        color: COLORS.BG
      })

      hmUI.createWidget(hmUI.widget.TEXT, {
        x: L.sx(60),
        y: L.sy(36),
        w: L.sw(360),
        h: L.sh(34),
        text: 'QUICK ACTIONS',
        color: COLORS.GOLD,
        text_size: L.sf(24),
        align_h: hmUI.align.CENTER_H
      })

      const tripSummary = (cached && cached.hasLastTrip)
        ? `Last: ${Number(cached.lastTripMiles || 0).toFixed(1)} mi (${cached.lastTripClassification || 'TAG'})`
        : 'Tag latest trip or pre-heat cabin'

      this.state.widgets.statusText = hmUI.createWidget(hmUI.widget.TEXT, {
        x: L.sx(40),
        y: L.sy(78),
        w: L.sw(400),
        h: L.sh(32),
        text: tripSummary,
        color: COLORS.SUBTEXT,
        text_size: L.sf(19),
        align_h: hmUI.align.CENTER_H
      })

      hmUI.createWidget(hmUI.widget.BUTTON, {
        x: L.sx(64),
        y: L.sy(122),
        w: L.sw(352),
        h: L.sh(64),
        radius: L.sw(18),
        normal_color: COLORS.DARK_GOLD_BG,
        press_color: COLORS.GOLD,
        color: COLORS.GOLD,
        text: 'TAG BUSINESS (IRS)',
        text_size: L.sf(23),
        click_func: () => this.classifyLatest('BUSINESS')
      })

      hmUI.createWidget(hmUI.widget.BUTTON, {
        x: L.sx(64),
        y: L.sy(198),
        w: L.sw(168),
        h: L.sh(60),
        radius: L.sw(16),
        normal_color: COLORS.CARD,
        press_color: COLORS.CARD_ALT,
        color: COLORS.TEXT,
        text: 'PERSONAL',
        text_size: L.sf(20),
        click_func: () => this.classifyLatest('PERSONAL')
      })

      hmUI.createWidget(hmUI.widget.BUTTON, {
        x: L.sx(248),
        y: L.sy(198),
        w: L.sw(168),
        h: L.sh(60),
        radius: L.sw(16),
        normal_color: COLORS.CARD,
        press_color: COLORS.CARD_ALT,
        color: COLORS.TEXT,
        text: 'COMMUTE',
        text_size: L.sf(20),
        click_func: () => this.classifyLatest('COMMUTE')
      })

      hmUI.createWidget(hmUI.widget.BUTTON, {
        x: L.sx(64),
        y: L.sy(266),
        w: L.sw(168),
        h: L.sh(60),
        radius: L.sw(16),
        normal_color: COLORS.DARK_CYAN_BG,
        press_color: COLORS.CYAN,
        color: COLORS.CYAN,
        text: 'PRE-HEAT',
        text_size: L.sf(20),
        click_func: () => this.triggerPreHeat()
      })

      hmUI.createWidget(hmUI.widget.BUTTON, {
        x: L.sx(248),
        y: L.sy(266),
        w: L.sw(168),
        h: L.sh(60),
        radius: L.sw(16),
        normal_color: COLORS.DARK_EMERALD_BG,
        press_color: COLORS.EMERALD,
        color: COLORS.EMERALD,
        text: 'PASS 10m',
        text_size: L.sf(20),
        click_func: () => this.triggerFamilyPass(10)
      })

      hmUI.createWidget(hmUI.widget.BUTTON, {
        x: L.sx(64),
        y: L.sy(336),
        w: L.sw(352),
        h: L.sh(56),
        radius: L.sw(18),
        normal_color: COLORS.DARK_CORAL_BG,
        press_color: COLORS.CORAL,
        color: COLORS.CORAL,
        text: 'TRAFFIC STOP (LIVE)',
        text_size: L.sf(21),
        click_func: () => this.triggerTrafficStop()
      })

      hmUI.createWidget(hmUI.widget.BUTTON, {
        x: L.sx(150),
        y: L.sy(402),
        w: L.sw(180),
        h: L.sh(48),
        radius: L.sw(24),
        normal_color: COLORS.CARD,
        press_color: COLORS.CARD_ALT,
        color: COLORS.SUBTEXT,
        text: '< BACK',
        text_size: L.sf(19),
        click_func: () => back()
      })
    },

    classifyLatest(classification) {
      buzz()
      this.setFeedback(`Saving ${classification}...`, COLORS.CYAN)
      this.request({
        method: RPC.CLASSIFY_TRIP,
        params: { classification }
      })
        .then((res) => {
          if (res && res.ok) {
            this.setFeedback(`Tagged ${classification}!`, COLORS.EMERALD)
          } else {
            this.setFeedback((res && (res.message || res.error)) || 'Sync failed', COLORS.CORAL)
          }
        })
        .catch(() => {
          this.setFeedback('Phone bridge unreachable', COLORS.CORAL)
        })
    },

    triggerPreHeat() {
      buzz()
      this.setFeedback('Sending ESP32 Pre-Heat...', COLORS.CYAN)
      this.request({ method: RPC.REMOTE_CLIMATE })
        .then((res) => {
          if (res && res.ok) {
            this.setFeedback('Bolt Cabin Pre-Heat Sent!', COLORS.EMERALD)
          } else {
            this.setFeedback((res && (res.message || res.error)) || 'ESP32 offline', COLORS.CORAL)
          }
        })
        .catch(() => {
          this.setFeedback('Phone & ESP32 unreachable', COLORS.CORAL)
        })
    },

    triggerFamilyPass(minutes) {
      buzz()
      this.setFeedback(`Granting ${minutes}m Family Pass...`, COLORS.CYAN)
      this.request({ method: RPC.FAMILY_PASS, params: { minutes } })
        .then((res) => {
          if (res && res.ok) {
            this.setFeedback(`Family Pass ON (${minutes}m)!`, COLORS.EMERALD)
          } else {
            this.setFeedback((res && (res.message || res.error)) || 'Sync failed', COLORS.CORAL)
          }
        })
        .catch(() => {
          this.setFeedback('Phone bridge unreachable', COLORS.CORAL)
        })
    },

    triggerTrafficStop() {
      buzz()
      this.setFeedback('ACTIVATING TRAFFIC STOP...', COLORS.CORAL)
      this.request({ method: RPC.TRAFFIC_STOP })
        .then((res) => {
          if (res && res.ok) {
            buzz()
            this.setFeedback('TRAFFIC STOP LIVE!', COLORS.CORAL)
          } else {
            this.setFeedback((res && (res.message || res.error)) || 'Open phone app', COLORS.GOLD)
          }
        })
        .catch(() => {
          this.setFeedback('Phone bridge unreachable', COLORS.CORAL)
        })
    },

    setFeedback(text, color) {
      if (this.state.widgets.statusText) {
        this.state.widgets.statusText.setProperty(hmUI.prop.TEXT, String(text).slice(0, 34))
        this.state.widgets.statusText.setProperty(hmUI.prop.COLOR, color)
      }
    },

    onDestroy() {
      try {
        vibrator.stop()
      } catch (_) {}
      releaseWatchKeepAwake()
    }
  })
)
