/**
 * Shared constants, OverBolt Carbon Obsidian palette (24-bit integers) & BLE RPC methods
 * for OverBolt Wrist (Amazfit Balance 2 & Zepp OS 3.0-5.0 watches).
 */

export const COLORS = {
  BG: 0x0b0f14,
  CARD: 0x151b25,
  CARD_ALT: 0x1c2431,
  BORDER: 0x2e3a4d,
  CYAN: 0x00e5ff,
  EMERALD: 0x00e676,
  GOLD: 0xffc32b,
  CORAL: 0xff6b6b,
  PURPLE: 0xb08aff,
  TEXT: 0xf1f6fb,
  SUBTEXT: 0x9fb2c9,
  DIM: 0x6f8299,
  DARK_CYAN_BG: 0x00363d,
  DARK_GOLD_BG: 0x3d3000,
  DARK_EMERALD_BG: 0x003d1f,
  DARK_CORAL_BG: 0x421515
}

export function hexToInt(hexStr, fallback = COLORS.CYAN) {
  if (typeof hexStr === 'number' && Number.isFinite(hexStr)) return hexStr
  if (typeof hexStr !== 'string') return fallback
  const clean = hexStr.trim().replace(/^#/, '').replace(/^0x/i, '')
  const parsed = parseInt(clean, 16)
  return Number.isNaN(parsed) ? fallback : parsed
}

export const RPC = {
  GET_STATUS: 'OVERBOLT_GET_STATUS',
  CLASSIFY_TRIP: 'OVERBOLT_CLASSIFY_TRIP',
  REMOTE_CLIMATE: 'OVERBOLT_REMOTE_CLIMATE',
  FAMILY_PASS: 'OVERBOLT_FAMILY_PASS',
  TRAFFIC_STOP: 'OVERBOLT_TRAFFIC_STOP',
  SHIFT_AUDIT_COMPLETED: 'SHIFT_AUDIT_COMPLETED',
  CHECK_GEOFENCE_ARM: 'CHECK_GEOFENCE_ARM'
}

export const SETTINGS_KEYS = {
  BRIDGE_URL: 'overbolt_bridge_url',
  BRIDGE_TOKEN: 'overbolt_bridge_token',
  ESP32_DIRECT_URL: 'overbolt_esp32_direct_url',
  ESP32_DIRECT_TOKEN: 'overbolt_esp32_direct_token',
  DCFC_HAPTICS_ENABLED: 'overbolt_dcfc_haptics',
  AUTO_REFRESH_ENABLED: 'overbolt_auto_refresh',
  LAST_CACHED_STATUS: 'overbolt_last_cached_status',
  PENDING_SHIFT_AUDITS: 'overbolt_pending_shift_audits_v1'
}

export const DEFAULTS = {
  BRIDGE_URL: 'http://127.0.0.1:8765',
  REFRESH_MS: 8000
}

export const WATCH_BUILD = {
  VERSION_CODE: 2000,
  VERSION_NAME: '2.2.0',
  DISPLAY_NAME: '2.2.0-local',
  BUILT_AT_UTC: 'local'
}

