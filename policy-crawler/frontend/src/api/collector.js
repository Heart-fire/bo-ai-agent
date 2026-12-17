const BASE = '/api/collector'

async function request(path, options = {}) {
  const resp = await fetch(BASE + path, {
    headers: { Accept: 'application/json', ...(options.headers || {}) },
    ...options
  })
  const text = await resp.text()
  let data = null
  try {
    data = text ? JSON.parse(text) : null
  } catch {
    data = text
  }
  if (!resp.ok) {
    const msg = (data && (data.message || data.error)) || (typeof data === 'string' && data) || `请求失败（HTTP ${resp.status}）`
    throw new Error(msg)
  }
  return data
}

function query(params) {
  const search = new URLSearchParams()
  Object.entries(params || {}).forEach(([k, v]) => {
    if (v !== undefined && v !== null && v !== '') search.set(k, v)
  })
  const s = search.toString()
  return s ? `?${s}` : ''
}

export const collectorApi = {
  sites: () => request('/sites'),
  siteBatches: (siteCode, limit = 15, offset = 0) =>
    request(`/sites/${encodeURIComponent(siteCode)}/batches${query({ limit, offset })}`),
  siteOverview: (siteCode, policyLimit = 20, policyOffset = 0) =>
    request(`/sites/${encodeURIComponent(siteCode)}/overview${query({ policyLimit, policyOffset })}`),
  batchDetail: (siteCode, id) =>
    request(`/sites/${encodeURIComponent(siteCode)}/batches/${encodeURIComponent(id)}`),
  startRun: (payload) =>
    request('/runs', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    }),
  stopRun: (id) => request(`/runs/${encodeURIComponent(id)}/stop`, { method: 'POST' }),
  resumeRun: (id) => request(`/runs/${encodeURIComponent(id)}/resume`, { method: 'POST' }),
  schedule: () => request('/schedule'),
  updateSchedule: (payload) =>
    request('/schedule', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    }),
  triggerVector: (siteCode, id) =>
    request(`/sites/${encodeURIComponent(siteCode)}/batches/${encodeURIComponent(id)}/vector-trigger`, { method: 'POST' }),
  guides: (params) => request(`/guides${query(params)}`),
  guide: (id) => request(`/guides/${encodeURIComponent(id)}`),
  errors: (params) => request(`/errors${query(params)}`)
}
