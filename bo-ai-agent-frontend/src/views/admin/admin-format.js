const timeFormat = new Intl.DateTimeFormat('zh-CN', {
  dateStyle: 'medium',
  timeStyle: 'short',
  timeZone: 'Asia/Shanghai'
})

export function formatAdminTime(value) {
  if (!value) return '—'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? '—' : timeFormat.format(date)
}

export function formatCount(value) {
  return value == null ? '—' : Number(value).toLocaleString('zh-CN')
}

export const batchStatus = {
  PENDING: { label: '待执行', tone: 'slate' },
  RUNNING: { label: '抓取中', tone: 'blue' },
  SUCCESS: { label: '成功', tone: 'green' },
  PARTIAL: { label: '部分成功', tone: 'amber' },
  FAILED: { label: '失败', tone: 'red' },
  STOPPED: { label: '已停止', tone: 'slate' }
}

const updateStatuses = {
  ok: { label: '回归通过', tone: 'green' },
  regression: { label: '发现回退', tone: 'red' },
  'no-affected-cases': { label: '未命中评测题', tone: 'amber' }
}

export function updateStatusLabel(status) {
  return updateStatuses[status]?.label || status || '未知'
}

export function updateStatusTone(status) {
  return updateStatuses[status]?.tone || 'slate'
}
