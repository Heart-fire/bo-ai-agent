#!/usr/bin/env node
/**
 * 本地演示：管理员登录 → 发起真实抓取批次 → 轮询到抓取完成 → 触发向量更新 → 轮询发布核验并打印结果。
 * 需要主应用、抓取服务、PostgreSQL/Redis/MinIO 已按 README 启动，且 .env 配置了管理员与 POLICY_INTERNAL_TOKEN。
 *
 * 用法：
 *   set -a; . ./.env; set +a
 *   node evaluation/scripts/demo-vector-update.mjs [--limit 10] [--batch-id demo-bj-20261217]
 * 环境变量：POLICY_EVAL_BASE_URL（默认 http://127.0.0.1:8123/api）、
 *   POLICY_AUTH_DEFAULT_ADMIN_USERNAME / POLICY_AUTH_DEFAULT_ADMIN_PASSWORD、
 *   DEMO_CRAWL_TIMEOUT_MS（默认 180000）、DEMO_VECTOR_TIMEOUT_MS（默认 300000）
 */
const args = process.argv.slice(2)
const opt = (name, fallback) => {
  const i = args.indexOf(name)
  return i >= 0 && args[i + 1] ? args[i + 1] : fallback
}
const baseUrl = (process.env.POLICY_EVAL_BASE_URL || 'http://127.0.0.1:8123/api').replace(/\/$/, '')
const limit = Number(opt('--limit', '10'))
const batchId = opt('--batch-id', `demo-bj-${new Date().toISOString().replace(/[-:T.Z]/g, '').slice(0, 14)}`)
const crawlTimeout = Number(process.env.DEMO_CRAWL_TIMEOUT_MS || 180000)
const vectorTimeout = Number(process.env.DEMO_VECTOR_TIMEOUT_MS || 300000)
const siteCode = 'bjpolicy'

const username = process.env.POLICY_AUTH_DEFAULT_ADMIN_USERNAME
const password = process.env.POLICY_AUTH_DEFAULT_ADMIN_PASSWORD
if (!username || !password) {
  console.error('缺少 POLICY_AUTH_DEFAULT_ADMIN_USERNAME / POLICY_AUTH_DEFAULT_ADMIN_PASSWORD，请先加载 .env')
  process.exit(2)
}
if (!Number.isInteger(limit) || limit < 1 || limit > 100) {
  console.error('--limit 需为 1-100 的整数')
  process.exit(2)
}

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))

async function login() {
  const res = await fetch(`${baseUrl}/ai/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-Policy-Request': '1' },
    body: JSON.stringify({ username, password })
  })
  if (!res.ok) throw new Error(`管理员登录失败：HTTP ${res.status}`)
  const cookies = typeof res.headers.getSetCookie === 'function'
    ? res.headers.getSetCookie()
    : [res.headers.get('set-cookie')].filter(Boolean)
  const cookie = cookies.map((c) => c.split(';')[0]).join('; ')
  if (!cookie) throw new Error('管理员登录未返回会话 Cookie')
  return cookie
}

async function api(path, { cookie, method = 'GET', body } = {}) {
  const headers = { Cookie: cookie }
  if (method !== 'GET') headers['X-Policy-Request'] = '1'
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  const res = await fetch(`${baseUrl}${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body)
  })
  const text = await res.text()
  if (!res.ok) throw new Error(`${method} ${path} 失败：HTTP ${res.status} ${text.slice(0, 200)}`)
  return text ? JSON.parse(text) : {}
}

async function waitFor(fetchFn, doneFn, timeoutMs, label) {
  const deadline = Date.now() + timeoutMs
  while (Date.now() < deadline) {
    const value = await fetchFn()
    if (doneFn(value)) return value
    await sleep(2000)
  }
  throw new Error(`${label} 超时（${timeoutMs}ms）`)
}

async function main() {
  const cookie = await login()
  console.log(`[1/4] 管理员登录成功，开始抓取批次 ${batchId}（limit=${limit}）`)
  const started = await api('/ai/admin/runs', {
    cookie, method: 'POST', body: { siteCode, limit, batchId, triggerType: 'MANUAL' }
  })
  const runId = started.id
  if (!runId) throw new Error('创建抓取批次未返回 runId')
  console.log(`      runId=${runId}`)

  const crawled = await waitFor(
    () => api(`/ai/admin/sources/${siteCode}/batches/${runId}`, { cookie }),
    (b) => ['SUCCESS', 'PARTIAL', 'FAILED', 'STOPPED'].includes(b.status),
    crawlTimeout, '抓取')
  console.log(`[2/4] 抓取结束：status=${crawled.status} success=${crawled.successCount ?? '-'} failed=${crawled.failedCount ?? '-'}`)
  if (crawled.status !== 'SUCCESS' && crawled.status !== 'PARTIAL') {
    throw new Error(`抓取未成功（status=${crawled.status}），不触发向量更新`)
  }

  await api(`/ai/admin/sources/${siteCode}/batches/${runId}/vector-trigger`, { cookie, method: 'POST' })
  console.log('[3/4] 已触发向量更新，等待发布核验…')
  const updated = await waitFor(
    () => api(`/ai/admin/sources/${siteCode}/batches/${runId}`, { cookie }),
    (b) => b.vectorStatus && b.vectorStatus !== 'TRIGGERING' && b.vectorStatus !== 'NONE',
    vectorTimeout, '向量更新')
  const result = updated.vectorResult || {}
  const summary = result.publicationSummary || {}
  console.log(`[4/4] 向量更新结束：vectorStatus=${updated.vectorStatus} status=${result.status ?? '-'} verified=${result.verified} ` +
    `targets=${summary.targets ?? 0} published=${summary.published ?? 0} notIndexed=${summary.notIndexed ?? 0} ` +
    `metadataMismatch=${summary.metadataMismatch ?? 0}`)
  if (result.message) console.log(`      message=${result.message}`)
  for (const entry of result.publication || []) {
    console.log(`      - ${entry.externalId} ${entry.changeType || ''} ${entry.reason} ${entry.title || ''}`)
  }
  if (updated.vectorStatus !== 'SUCCESS' || result.verified !== true) {
    console.error(`向量更新未通过发布核验：vectorError=${updated.vectorError || '-'}`)
    process.exit(1)
  }
  console.log(`演示通过：可在管理后台查看批次 ${runId} 的「向量发布核验」，也可在首页提问该批次政策验证引用。`)
}

main().catch((e) => {
  console.error(`演示失败：${e.message}`)
  process.exit(1)
})
