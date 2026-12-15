/**
 * =========================================================================================
 * OVERBOLT WRIST — ZEPP APP COMPANION SETTINGS PAGE
 * =========================================================================================
 *
 * Appears inside the Zepp mobile app under OverBolt Wrist -> Settings so you can configure:
 *  - OverBolt Android Loopback Bridge URL (default: http://127.0.0.1:8765)
 *  - Optional X-OverBolt-Watch-Token matching Vault Settings in OverBolt OS
 *  - Optional direct LILYGO ESP32-S3 URL & token fallback for Remote Pre-Heat
 *  - DCFC 55% / 68% cliff wrist vibration alerts & 8s auto-refresh toggle
 */
import { SETTINGS_KEYS, DEFAULTS } from '../shared/constants'

AppSettingsPage({
  build(props) {
    const store = props.settingsStorage
    const bridgeUrl = store.getItem(SETTINGS_KEYS.BRIDGE_URL) || DEFAULTS.BRIDGE_URL
    const bridgeToken = store.getItem(SETTINGS_KEYS.BRIDGE_TOKEN) || ''
    const esp32Url = store.getItem(SETTINGS_KEYS.ESP32_DIRECT_URL) || ''
    const esp32Token = store.getItem(SETTINGS_KEYS.ESP32_DIRECT_TOKEN) || ''
    const dcfcHaptics = (store.getItem(SETTINGS_KEYS.DCFC_HAPTICS_ENABLED) || 'true') === 'true'
    const autoRefresh = (store.getItem(SETTINGS_KEYS.AUTO_REFRESH_ENABLED) || 'true') === 'true'

    return Section(
      {
        style: {
          padding: '16px',
          backgroundColor: '#0B0F14',
          color: '#F1F6FB'
        }
      },
      [
        Text({
          paragraph: true,
          bold: true,
          style: { fontSize: '18px', color: '#00E5FF', marginBottom: '6px' }
        }, 'OverBolt OS — Amazfit Balance 2 Setup'),

        Text({
          paragraph: true,
          style: { fontSize: '13px', color: '#9FB2C9', marginBottom: '14px' }
        }, 'Connects locally to OverBolt OS running on your OnePlus 13 (127.0.0.1) with zero cloud servers.'),

        TextInput({
          label: 'OverBolt Phone Bridge URL',
          placeholder: DEFAULTS.BRIDGE_URL,
          value: bridgeUrl,
          onChange: (val) => {
            store.setItem(SETTINGS_KEYS.BRIDGE_URL, (val || DEFAULTS.BRIDGE_URL).trim())
          }
        }),

        TextInput({
          label: 'Watch Bridge Token (optional, matches Vault tab)',
          placeholder: 'Leave blank if no token set in OverBolt Vault',
          value: bridgeToken,
          onChange: (val) => {
            store.setItem(SETTINGS_KEYS.BRIDGE_TOKEN, (val || '').trim())
          }
        }),

        TextInput({
          label: 'Optional Direct ESP32-S3 Fallback URL',
          placeholder: 'http://192.168.1.180',
          value: esp32Url,
          onChange: (val) => {
            store.setItem(SETTINGS_KEYS.ESP32_DIRECT_URL, (val || '').trim())
          }
        }),

        TextInput({
          label: 'Optional Direct ESP32-S3 Auth Token',
          placeholder: 'Matches X-OverBolt-Token in firmware/secrets.h',
          value: esp32Token,
          onChange: (val) => {
            store.setItem(SETTINGS_KEYS.ESP32_DIRECT_TOKEN, (val || '').trim())
          }
        }),

        Toggle({
          label: 'Buzz Wrist at 55% & 68% Bolt DCFC Cliffs',
          value: dcfcHaptics,
          onChange: (val) => {
            store.setItem(SETTINGS_KEYS.DCFC_HAPTICS_ENABLED, val ? 'true' : 'false')
          }
        }),

        Toggle({
          label: 'Auto-Refresh Live Telemetry (every 8s)',
          value: autoRefresh,
          onChange: (val) => {
            store.setItem(SETTINGS_KEYS.AUTO_REFRESH_ENABLED, val ? 'true' : 'false')
          }
        })
      ]
    )
  }
})
