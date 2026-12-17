import { batchStatus } from './admin-format'

export const STAGE_STEPS = [
  { code: 'INDEX', label: '索引列表' },
  { code: 'GUIDE', label: '详情抓取' },
  { code: 'FINALIZE', label: '生成清单' }
]

const STAGE_LABELS = {
  INIT: '准备中',
  ROOT: '准备中',
  INDEX: '索引列表',
  GUIDE: '详情抓取',
  ATTACHMENT: '附件下载',
  FINALIZE: '生成清单',
  DONE: '已完成'
}

export function stageLabel(value) {
  if (value === 'STOPPED') return '已停止'
  if (value === 'FAILED') return '失败'
  return STAGE_LABELS[value] || (value ? String(value) : '—')
}

export function isActiveStatus(status) {
  return status === 'PENDING' || status === 'RUNNING'
}

export function canResumeStatus(status) {
  return ['PARTIAL', 'FAILED', 'STOPPED'].includes(status)
}

/** 列表阶段列：进行中显示当前阶段，中断显示中断阶段，结束显示已完成。 */
export function runStageText(run) {
  if (!run) return '—'
  if (run.stage === 'DONE' || run.status === 'SUCCESS') return '已完成'
  if (run.status === 'PENDING') return '等待中'
  if (isActiveStatus(run.status)) return stageLabel(run.stage || 'ROOT')
  if (run.stage === 'STOPPED' || run.stage === 'FAILED' || !run.stage) return stageLabel(run.stage || run.status)
  return `中断于 ${stageLabel(run.stage)}`
}

export function statusInfo(status) {
  return batchStatus[status] || { label: status || '—', tone: 'slate' }
}

const TRIGGER_LABELS = { MANUAL: '手动', SCHEDULE: '定时', SCHEDULED: '定时', API: 'API' }
export function triggerLabel(v) {
  return TRIGGER_LABELS[v] || v || '—'
}

const VECTOR_INFO = {
  NONE: { label: '未触发', tone: 'slate' },
  TRIGGERING: { label: '触发中', tone: 'blue' },
  SUCCESS: { label: '成功', tone: 'green' },
  FAILED: { label: '失败', tone: 'red' }
}
export function vectorInfo(v) {
  return VECTOR_INFO[v || 'NONE'] || { label: v || '未触发', tone: 'slate' }
}

const CHANGE_INFO = {
  NEW: { label: '新增', tone: 'green' },
  CHANGED: { label: '变更', tone: 'amber' },
  UNCHANGED: { label: '未变', tone: 'slate' }
}
export function changeInfo(v) {
  return CHANGE_INFO[v] || { label: v || '—', tone: 'slate' }
}

const VALIDITY_LABELS = { VALID: '有效', INVALID: '失效', REVISED: '已修订', ABOLISHED: '已废止', UNKNOWN: '未知' }
export function validityLabel(v) {
  return VALIDITY_LABELS[v] || v || '—'
}

/** 阶段步骤条状态：done / active / error / '' */
export function stepClass(status, stage, idx) {
  if (status === 'SUCCESS' || stage === 'DONE') return 'done'
  const order = STAGE_STEPS.map((s) => s.code)
  let cur = 0
  if (stage && stage !== 'ROOT' && stage !== 'INIT') {
    cur = order.indexOf(stage)
    if (cur < 0) return ''
  }
  if (idx < cur) return 'done'
  if (idx === cur) return isActiveStatus(status) ? 'active' : 'error'
  return ''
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
