/**
 * =========================================================================================
 * OVERBOLT WRIST — ZEPP OS APP-SIDE SERVICE (RUNS INSIDE ZEPP APP ON ONEPLUS 13)
 * =========================================================================================
 *
 * Bridges BLE requests from the Amazfit Balance 2 watch directly to the OverBolt OS Android
 * loopback bridge (`http://127.0.0.1:8765`) running on the same phone — zero cloud servers,
 * zero external tracking, settingsStorage offline caching, and optional direct ESP32-S3 fallback.
 */
import { BaseSideService } from '@zeppos/zml/base-side'
import { RPC, SETTINGS_KEYS, DEFAULTS, WATCH_BUILD } from '../shared/constants'

function getSetting(key, fallback = '') {
  try {
    const raw = settings.settingsStorage.getItem(key)
    if (raw === null || raw === undefined || raw === '') return fallback
    return String(raw).trim()
  } catch (_) {
    return fallback
  }
}

function setSetting(key, value) {
  try {
    settings.settingsStorage.setItem(key, String(value))
  } catch (_) {}
}

function getBoolSetting(key, fallback = true) {
  const val = getSetting(key, '')
  if (val === '') return fallback
  return val === 'true' || val === '1'
}

function normalizeBaseUrl(rawUrl, fallback) {
  const clean = (rawUrl || fallback || '').trim().replace(/\/+$/, '')
  if (!clean.startsWith('http://') && !clean.startsWith('https://')) {
    return fallback
  }
  return clean
}

function parseBody(body) {
  if (!body) return {}
  if (typeof body === 'string') {
    try {
      return JSON.parse(body)
    } catch (_) {
      return { raw: body }
    }
  }
  return body
}

function loadCachedStatus() {
  try {
    const raw = getSetting(SETTINGS_KEYS.LAST_CACHED_STATUS, '')
    if (!raw) return null
    const parsed = JSON.parse(raw)
    if (parsed && typeof parsed === 'object') {
      return { ...parsed, ok: true, staleCache: true }
    }
  } catch (_) {}
  return null
}

function saveCachedStatus(status) {
  try {
    if (status && status.ok) {
      setSetting(SETTINGS_KEYS.LAST_CACHED_STATUS, JSON.stringify({
        ...status,
        cachedAtMs: Date.now()
      }))
    }
  } catch (_) {}
}

function loadPendingShiftAudits() {
  try {
    const raw = getSetting(SETTINGS_KEYS.PENDING_SHIFT_AUDITS, '')
    if (!raw) return []
    const parsed = JSON.parse(raw)
    return Array.isArray(parsed) ? parsed : []
  } catch (_) {
    return []
  }
}

function savePendingShiftAudits(list) {
  try {
    setSetting(SETTINGS_KEYS.PENDING_SHIFT_AUDITS, JSON.stringify(list || []))
  } catch (_) {}
}

AppSideService(
  BaseSideService({
    onInit() {
      // Automatically flush any shift audits captured while phone bridge was sleeping
      this.flushPendingShiftAudits()
    },

    async flushPendingShiftAudits() {
      const queue = loadPendingShiftAudits()
      if (!queue.length) return { flushed: 0, remaining: 0 }
      const remaining = []
      let flushed = 0
      for (let i = 0; i < queue.length; i++) {
        try {
          await this.callOverBoltBridge('/api/watch/shift-audit', 'POST', queue[i])
          flushed++
        } catch (_) {
          remaining.push(queue[i])
        }
      }
      savePendingShiftAudits(remaining)
      return { flushed, remaining: remaining.length }
    },

    async doFetch(reqOpts) {
      if (typeof this.fetch === 'function') {
        return await this.fetch(reqOpts)
      }
      return await fetch(reqOpts)
    },

    async callOverBoltBridge(path, method = 'GET', payloadObj = null) {
      const baseUrl = normalizeBaseUrl(
        getSetting(SETTINGS_KEYS.BRIDGE_URL, DEFAULTS.BRIDGE_URL),
        DEFAULTS.BRIDGE_URL
      )
      const token = getSetting(SETTINGS_KEYS.BRIDGE_TOKEN, '')
      const headers = {
        'Content-Type': 'application/json',
        'X-OverBolt-Watch-Version-Code': String(WATCH_BUILD.VERSION_CODE || 0),
        'X-OverBolt-Watch-Version-Name': String(WATCH_BUILD.DISPLAY_NAME || WATCH_BUILD.VERSION_NAME || '')
      }
      if (token) {
        headers['X-OverBolt-Watch-Token'] = token
      }

      const reqOpts = {
        url: `${baseUrl}${path}`,
        method,
        headers
      }
      if (payloadObj !== null) {
        reqOpts.body = JSON.stringify(payloadObj)
      }

      const resp = await this.doFetch(reqOpts)
      const data = parseBody(resp && resp.body)
      if (resp && resp.status >= 200 && resp.status < 300) {
        return data
      }
      throw new Error(data.error || data.message || `OverBolt HTTP ${resp ? resp.status : 0}`)
    },

    async triggerDirectEsp32Fallback() {
      const espUrl = getSetting(SETTINGS_KEYS.ESP32_DIRECT_URL, '')
      if (!espUrl) {
        throw new Error('OverBolt phone app offline & no direct ESP32 URL configured')
      }
      const cleanBase = normalizeBaseUrl(espUrl, '')
      if (!cleanBase) {
        throw new Error('Invalid direct ESP32 URL in Zepp Settings')
      }
      const espToken = getSetting(SETTINGS_KEYS.ESP32_DIRECT_TOKEN, '')
      const headers = { 'Content-Type': 'application/json' }
      if (espToken) {
        headers['X-OverBolt-Token'] = espToken
      }
      const resp = await this.doFetch({
        url: `${cleanBase}/api/remote-climate`,
        method: 'POST',
        headers,
        body: '{}'
      })
      if (resp && resp.status >= 200 && resp.status < 300) {
        return { ok: true, message: 'Pre-heat sent directly to ESP32-S3!' }
      }
      throw new Error(`ESP32-S3 HTTP ${resp ? resp.status : 0}`)
    },

    async onRequest(req, res) {
      const method = req && req.method ? req.method : ''
      const params = (req && req.params) || {}

      try {
        if (method === RPC.GET_STATUS) {
          try {
            const status = await this.callOverBoltBridge('/api/watch/status', 'GET')
            status.dcfcHapticsEnabled = getBoolSetting(SETTINGS_KEYS.DCFC_HAPTICS_ENABLED, true)
            status.autoRefreshEnabled = getBoolSetting(SETTINGS_KEYS.AUTO_REFRESH_ENABLED, true)
            status.staleCache = false
            saveCachedStatus(status)
            res(null, status)
          } catch (liveErr) {
            const cached = loadCachedStatus()
            if (cached) {
              cached.dcfcHapticsEnabled = getBoolSetting(SETTINGS_KEYS.DCFC_HAPTICS_ENABLED, true)
              cached.autoRefreshEnabled = getBoolSetting(SETTINGS_KEYS.AUTO_REFRESH_ENABLED, true)
              cached.cacheNotice = (liveErr && liveErr.message) ? liveErr.message : 'Phone offline (cached)'
              res(null, cached)
            } else {
              throw liveErr
            }
          }
          return
        }

        if (method === RPC.CLASSIFY_TRIP) {
          const classification = params.classification || 'BUSINESS'
          const result = await this.callOverBoltBridge('/api/watch/classify', 'POST', { classification })
          res(null, result)
          return
        }

        if (method === RPC.REMOTE_CLIMATE) {
          try {
            const result = await this.callOverBoltBridge('/api/watch/remote-climate', 'POST', {})
            res(null, result)
          } catch (_) {
            // If OverBolt phone app isn't open, optionally try direct ESP32-S3 LAN URL
            const fallbackRes = await this.triggerDirectEsp32Fallback()
            res(null, fallbackRes)
          }
          return
        }

        if (method === RPC.FAMILY_PASS) {
          const minutes = Number(params.minutes || 10)
          const result = await this.callOverBoltBridge('/api/watch/family-pass', 'POST', { minutes })
          res(null, result)
          return
        }

        if (method === RPC.TRAFFIC_STOP) {
          // Activate-only emergency trigger (stop remains locked to Primary Personal Phone)
          const result = await this.callOverBoltBridge('/api/watch/traffic-stop', 'POST', {})
          res(null, result)
          return
        }

        if (method === RPC.CHECK_GEOFENCE_ARM) {
          // Also flush any queued shift audits whenever the watch checks work geofence arm state
          await this.flushPendingShiftAudits()
          try {
            const state = await this.callOverBoltBridge('/api/watch/shift-state', 'GET')
            res(null, state)
          } catch (_) {
            res(null, { ok: true, armShift: false, offline: true })
          }
          return
        }

        if (method === RPC.SHIFT_AUDIT_COMPLETED) {
          const payload = (params && typeof params === 'object') ? params : {}
          try {
            const result = await this.callOverBoltBridge('/api/watch/shift-audit', 'POST', payload)
            await this.flushPendingShiftAudits()
            res(null, { ...result, synced: true })
          } catch (_) {
            // Queue locally in Zepp settingsStorage so zero FLSA audit punches are ever lost
            const queue = loadPendingShiftAudits()
            queue.push({ ...payload, queuedAtUtc: Date.now() })
            savePendingShiftAudits(queue)
            res(null, {
              ok: true,
              synced: false,
              queuedCount: queue.length,
              message: 'Phone bridge sleeping — shift audit queued safely for auto-sync'
            })
          }
          return
        }

        res(null, { ok: false, error: `Unknown watch RPC: ${method}` })
      } catch (err) {
        res(null, {
          ok: false,
          offline: true,
          error: (err && err.message) ? err.message : 'Open OverBolt OS on phone to sync'
        })
      }
    },

    onDestroy() {}
  })
)
