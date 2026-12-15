/**
 * Watch-side screen scaling & keep-awake helpers (Zepp OS 3.0-5.0).
 * Dynamically scales 480px base coordinates via getDeviceInfo() and supports
 * both round (Amazfit Balance 2) and square Zepp OS watches safely.
 */
import { getDeviceInfo, SCREEN_SHAPE_SQUARE } from '@zos/device'
import {
  setWakeUpRelaunch,
  setPageBrightTime,
  pauseDropWristScreenOff,
  resetPageBrightTime,
  resetDropWristScreenOff
} from '@zos/display'

export function getScreenLayout(baseWidth = 480) {
  let width = 480
  let height = 480
  let isSquare = false
  try {
    const info = getDeviceInfo()
    if (info && info.width) width = Number(info.width)
    if (info && info.height) height = Number(info.height)
    isSquare = info && info.screenShape === SCREEN_SHAPE_SQUARE
  } catch (_) {}

  const scale = Math.min(width, height) / baseWidth
  const xOffset = Math.round((width - baseWidth * scale) / 2)
  const yOffset = Math.round((height - baseWidth * scale) / 2)

  return {
    width,
    height,
    isSquare,
    scale,
    sx: (v) => Math.round(xOffset + v * scale),
    sy: (v) => Math.round(yOffset + v * scale),
    sw: (v) => Math.max(1, Math.round(v * scale)),
    sh: (v) => Math.max(1, Math.round(v * scale)),
    sf: (v) => Math.max(12, Math.round(v * scale))
  }
}

export function enableWatchKeepAwake(brightMs = 60000) {
  try {
    setWakeUpRelaunch({ relaunch: true })
  } catch (_) {}
  try {
    setPageBrightTime({ brightTime: brightMs })
  } catch (_) {}
  try {
    pauseDropWristScreenOff({ duration: brightMs })
  } catch (_) {}
}

export function releaseWatchKeepAwake() {
  try {
    resetPageBrightTime()
  } catch (_) {}
  try {
    resetDropWristScreenOff()
  } catch (_) {}
}
