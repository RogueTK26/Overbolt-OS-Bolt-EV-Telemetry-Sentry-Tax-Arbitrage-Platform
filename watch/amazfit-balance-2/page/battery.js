/**
 * =========================================================================================
 * OVERBOLT WRIST — 96-CELL BATTERY HEALTH, 12V GUARD & FIFO POOL (ZEPP OS 3-5)
 * =========================================================================================
 */
import * as hmUI from '@zos/ui'
import { back } from '@zos/router'
import { BasePage } from '@zeppos/zml/base-page'
import { COLORS, RPC } from '../shared/constants'
import { getScreenLayout, enableWatchKeepAwake, releaseWatchKeepAwake } from '../shared/display'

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
        x: L.sx(70),
        y: L.sy(36),
        w: L.sw(340),
        h: L.sh(34),
        text: '96-CELL & 12V GUARD',
        color: COLORS.EMERALD,
        text_size: L.sf(22),
        align_h: hmUI.align.CENTER_H
      })

      // 4 Metric Cards (2x2 Grid dynamically scaled)
      this.state.widgets.deltaVal = this.createStatCard(L, 56, 86, 176, 108, 'CELL DELTA', '-- mV', COLORS.EMERALD)
      this.state.widgets.aux12vVal = this.createStatCard(L, 248, 86, 176, 108, '12V AUX', '--.- V', COLORS.CYAN)
      this.state.widgets.kwhVal = this.createStatCard(L, 56, 206, 176, 108, 'PACK kWh', '--.- kWh', COLORS.TEXT)
      this.state.widgets.tempVal = this.createStatCard(L, 248, 206, 176, 108, 'PACK TEMP', '-- F', COLORS.GOLD)

      // FIFO Blended Pool Footer Summary
      this.state.widgets.fifoText = hmUI.createWidget(hmUI.widget.TEXT, {
        x: L.sx(44),
        y: L.sy(326),
        w: L.sw(392),
        h: L.sh(34),
        text: 'FIFO Pool: --% Free • $0.000/kWh',
        color: COLORS.CYAN,
        text_size: L.sf(19),
        align_h: hmUI.align.CENTER_H
      })

      hmUI.createWidget(hmUI.widget.BUTTON, {
        x: L.sx(150),
        y: L.sy(374),
        w: L.sw(180),
        h: L.sh(52),
        radius: L.sw(26),
        normal_color: COLORS.CARD,
        press_color: COLORS.CARD_ALT,
        color: COLORS.SUBTEXT,
        text: '< BACK',
        text_size: L.sf(20),
        click_func: () => back()
      })

      if (cached) {
        this.renderBattery(cached)
      }
      this.request({ method: RPC.GET_STATUS })
        .then((res) => {
          if (res && res.ok) {
            if (app && app.globalData) app.globalData.lastStatus = res
            this.renderBattery(res)
          }
        })
        .catch(() => {})
    },

    createStatCard(L, x, y, w, h, label, initialVal, valColor) {
      hmUI.createWidget(hmUI.widget.FILL_RECT, {
        x: L.sx(x),
        y: L.sy(y),
        w: L.sw(w),
        h: L.sh(h),
        radius: L.sw(16),
        color: COLORS.CARD
      })
      hmUI.createWidget(hmUI.widget.TEXT, {
        x: L.sx(x + 8),
        y: L.sy(y + 14),
        w: L.sw(w - 16),
        h: L.sh(26),
        text: label,
        color: COLORS.SUBTEXT,
        text_size: L.sf(17),
        align_h: hmUI.align.CENTER_H
      })
      return hmUI.createWidget(hmUI.widget.TEXT, {
        x: L.sx(x + 8),
        y: L.sy(y + 48),
        w: L.sw(w - 16),
        h: L.sh(44),
        text: initialVal,
        color: valColor,
        text_size: L.sf(28),
        align_h: hmUI.align.CENTER_H
      })
    },

    renderBattery(data) {
      const delta = Number(data.cellDeltaMv || 0)
      const aux12v = Number(data.aux12vVolts || 0)
      const remKwh = Number(data.remainingKwh || 0)
      const tempF = Number(data.packTempF || 0)
      const freePct = Number(data.poolFreePercent || 0)
      const blended = Number(data.poolBlendedRate || 0)

      const deltaColor = delta >= 50 ? COLORS.CORAL : (delta >= 25 ? COLORS.GOLD : COLORS.EMERALD)
      const auxColor = (aux12v > 0.1 && aux12v < 12.2) ? COLORS.CORAL : COLORS.CYAN

      this.state.widgets.deltaVal.setProperty(hmUI.prop.TEXT, `${delta.toFixed(0)} mV`)
      this.state.widgets.deltaVal.setProperty(hmUI.prop.COLOR, deltaColor)

      this.state.widgets.aux12vVal.setProperty(hmUI.prop.TEXT, aux12v > 0.1 ? `${aux12v.toFixed(2)} V` : '--.- V')
      this.state.widgets.aux12vVal.setProperty(hmUI.prop.COLOR, auxColor)

      this.state.widgets.kwhVal.setProperty(hmUI.prop.TEXT, `${remKwh.toFixed(1)} kWh`)
      this.state.widgets.tempVal.setProperty(hmUI.prop.TEXT, tempF > -40 ? `${tempF.toFixed(0)} F` : '-- F')
      this.state.widgets.fifoText.setProperty(
        hmUI.prop.TEXT,
        `FIFO: ${freePct.toFixed(0)}% Free • $${blended.toFixed(3)}/kWh`
      )
    },

    onDestroy() {
      releaseWatchKeepAwake()
    }
  })
)
