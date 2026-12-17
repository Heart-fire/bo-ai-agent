export const STATUS_LABELS = {
  PENDING: '等待中',
  RUNNING: '运行中',
  SUCCESS: '成功',
  PARTIAL: '部分成功',
  FAILED: '失败',
  STOPPED: '已停止'
}

export const STATUS_TAG_TYPES = {
  PENDING: 'info',
  RUNNING: 'primary',
  SUCCESS: 'success',
  PARTIAL: 'warning',
  FAILED: 'danger',
  STOPPED: 'info'
}

export const STAGE_LABELS = {
  INIT: '准备中',
  ROOT: '准备中',
  INDEX: '索引列表',
  GUIDE: '详情抓取',
  ATTACHMENT: '附件下载',
  FINALIZE: '生成清单',
  DONE: '已完成'
}

/** 抓取阶段流程（不展示 root 信息）。 */
export const STAGE_STEPS = [
  { code: 'INDEX', label: '索引列表' },
  { code: 'GUIDE', label: '详情抓取' },
  { code: 'FINALIZE', label: '生成清单' }
]

export function stageLabel(v) {
  if (v === 'STOPPED') return '已停止'
  if (v === 'FAILED') return '失败'
  return STAGE_LABELS[v] || (v ? String(v) : '—')
}

export function isActiveStatus(status) {
  return status === 'PENDING' || status === 'RUNNING'
}

export function canResumeStatus(status) {
  return ['PARTIAL', 'FAILED', 'STOPPED'].includes(status)
}

/** 行内阶段文案：进行中显示当前阶段，中断显示中断阶段，完成显示已完成。 */
export function runStageText(run) {
  if (!run) return '—'
  if (run.stage === 'DONE' || run.status === 'SUCCESS') return '已完成'
  if (run.status === 'PENDING') return '等待中'
  if (isActiveStatus(run.status)) return stageLabel(run.stage || 'ROOT')
  // 历史批次（升级前 finish 会把 stage 覆盖成 STOPPED/FAILED）无法还原具体阶段
  if (run.stage === 'STOPPED' || run.stage === 'FAILED' || !run.stage) return stageLabel(run.stage || run.status)
  return `中断于 ${stageLabel(run.stage)}`
}

const SENSITIVE_KEY = /^(roots?|.*url|.*_url|.*Url|raw_?path|.*_key|.*Key)$/

/** 展示 JSON 前移除内部抓取地址、存储键和 root 信息。 */
export function sanitizeForDisplay(value) {
  if (Array.isArray(value)) return value.map(sanitizeForDisplay)
  if (value && typeof value === 'object') {
    const out = {}
    Object.entries(value).forEach(([k, v]) => {
      if (SENSITIVE_KEY.test(k)) return
      out[k] = sanitizeForDisplay(v)
    })
    return out
  }
  return value
}

export const CHANGE_LABELS = { NEW: '新增', CHANGED: '变更', UNCHANGED: '未变' }
export const CHANGE_TAG_TYPES = { NEW: 'success', CHANGED: 'warning', UNCHANGED: 'info' }

export const TRIGGER_LABELS = { MANUAL: '手动', SCHEDULE: '定时', SCHEDULED: '定时', API: 'API' }

export const VECTOR_LABELS = { NONE: '未触发', TRIGGERING: '触发中', SUCCESS: '成功', FAILED: '失败' }
export const VECTOR_TAG_TYPES = { NONE: 'info', TRIGGERING: 'warning', SUCCESS: 'success', FAILED: 'danger' }

export function vectorLabel(v) {
  return VECTOR_LABELS[v || 'NONE'] || v || '未触发'
}

export function vectorTagType(v) {
  return VECTOR_TAG_TYPES[v || 'NONE'] || 'info'
}

export const VALIDITY_LABELS = {
  VALID: '有效',
  INVALID: '失效',
  REVISED: '已修订',
  ABOLISHED: '已废止',
  UNKNOWN: '未知'
}

export function formatTime(value) {
  if (!value) return '—'
  const d = new Date(value)
  if (Number.isNaN(d.getTime())) return String(value)
  const pad = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}

export function statusLabel(v) {
  return STATUS_LABELS[v] || v || '—'
}

export function statusTagType(v) {
  return STATUS_TAG_TYPES[v] || 'info'
}

export function changeLabel(v) {
  return CHANGE_LABELS[v] || v || '—'
}

export function changeTagType(v) {
  return CHANGE_TAG_TYPES[v] || 'info'
}

export function triggerLabel(v) {
  return TRIGGER_LABELS[v] || v || '—'
}

export function validityLabel(v) {
  return VALIDITY_LABELS[v] || v || '—'
}

export function hostOf(url) {
  try {
    return new URL(url).host
  } catch {
    return url || '—'
  }
}

export function pretty(obj) {
  return JSON.stringify(obj, null, 2)
}

export async function copyText(text) {
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(text)
      return true
    }
  } catch {
    /* fall through */
  }
  const ta = document.createElement('textarea')
  ta.value = text
  ta.style.position = 'fixed'
  ta.style.opacity = '0'
  document.body.appendChild(ta)
  ta.select()
  const ok = document.execCommand('copy')
  document.body.removeChild(ta)
  return ok
}
