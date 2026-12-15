#!/usr/bin/env node
/**
 * 政策通固定评测基线脚本
 * 用法：node scripts/policy-eval.mjs [--case id] [--model deepseek-flash] [--out file]
 * 研究模式需要登录：设置 EVAL_USERNAME / EVAL_PASSWORD 环境变量。
 */
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const args = process.argv.slice(2)
const opt = (name, fallback) => {
  const i = args.indexOf(name)
  return i >= 0 && args[i + 1] ? args[i + 1] : fallback
}
const baseUrl = (process.env.POLICY_EVAL_BASE_URL || 'http://127.0.0.1:8123/api').replace(/\/$/, '')
const model = opt('--model', process.env.POLICY_EVAL_MODEL || 'deepseek-flash')
const onlyCase = opt('--case', '')
const dataset = JSON.parse(fs.readFileSync(path.join(root, 'eval', 'policy-eval-set.json'), 'utf8'))
const cases = onlyCase ? dataset.cases.filter((c) => c.id === onlyCase) : dataset.cases
if (!cases.length) {
  console.error(`未找到评测用例：${onlyCase}`)
  process.exit(2)
}

async function login() {
  if (!process.env.EVAL_USERNAME || !process.env.EVAL_PASSWORD) return null
  const res = await fetch(`${baseUrl}/ai/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-Policy-Request': '1' },
    body: JSON.stringify({ username: process.env.EVAL_USERNAME, password: process.env.EVAL_PASSWORD })
  })
  if (!res.ok) {
    console.error(`评测登录失败：HTTP ${res.status}`)
    return null
  }
  const cookies = typeof res.headers.getSetCookie === 'function'
    ? res.headers.getSetCookie()
    : [res.headers.get('set-cookie')].filter(Boolean)
  return cookies.map((c) => c.split(';')[0]).join('; ')
}

function endpointFor(c) {
  if (c.mode === 'research') return '/ai/research/chat'
  if (c.mode === 'writing') return '/ai/writing/chat/sse'
  return '/ai/policy_app/chat/sse'
}

async function runCase(c, cookie) {
  const started = Date.now()
  const params = new URLSearchParams({ message: c.question, chatId: `eval-${c.id}-${Date.now()}`, model })
  if (c.mode === 'writing' && c.writingType) params.set('writingType', c.writingType)
  const res = await fetch(`${baseUrl}${endpointFor(c)}?${params}`, {
    headers: cookie ? { Cookie: cookie } : {}
  })
  if (!res.ok) {
    const body = await res.text()
    return { id: c.id, mode: c.mode, ok: false, httpStatus: res.status, error: body.slice(0, 200), latencyMs: Date.now() - started }
  }
  const reader = res.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  let eventName = ''
  let dataLines = []
  let text = ''
  let sources = []
  let doneStatus = ''
  let errorMessage = ''
  const handleEvent = () => {
    if (!dataLines.length) { eventName = ''; return }
    const data = dataLines.join('\n')
    if (eventName === 'sources') {
      try { sources = JSON.parse(data) } catch { sources = [] }
    } else if (eventName === 'done') {
      try { doneStatus = JSON.parse(data).status || '' } catch { doneStatus = '' }
    } else if (eventName === 'run') {
      // 运行控制事件，不计入回答正文
    } else if (data === '[DONE]') {
      // 流结束标记
    } else if (!eventName) {
      try {
        const parsed = JSON.parse(data)
        if (parsed && parsed.type === 'error') errorMessage = parsed.message || data
        else text += data
      } catch {
        text += data
      }
    }
    eventName = ''
    dataLines = []
  }
  while (true) {
    const { done, value } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })
    let idx
    while ((idx = buffer.indexOf('\n')) >= 0) {
      const rawLine = buffer.slice(0, idx).replace(/\r$/, '')
      buffer = buffer.slice(idx + 1)
      if (rawLine === '') { handleEvent(); continue }
      if (rawLine.startsWith('event:')) eventName = rawLine.slice(6).trim()
      else if (rawLine.startsWith('data:')) dataLines.push(rawLine.slice(5).trimStart())
    }
  }
  if (buffer.trim()) {
    if (buffer.startsWith('event:')) eventName = buffer.slice(6).trim()
    else if (buffer.startsWith('data:')) dataLines.push(buffer.slice(5).trimStart())
    handleEvent()
  }
  const latencyMs = Date.now() - started
  const citations = (text.match(/\[E\d+/g) || []).length
  const hits = (c.expectedKeywords || []).filter((k) => text.includes(k))
  const missing = (c.expectedKeywords || []).filter((k) => !text.includes(k))
  const completed = ['COMPLETED', 'FINISHED'].includes(doneStatus) && !errorMessage && text.trim().length > 0
  const pass = completed && missing.length === 0 && (!c.requireCitations || (citations > 0 && sources.length > 0))
  return {
    id: c.id, mode: c.mode, model, pass, completed, doneStatus, error: errorMessage || null,
    keywordHits: hits, keywordMissing: missing, citations, sources: sources.length,
    textChars: text.length, latencyMs, textPreview: text.slice(0, 120).replace(/\s+/g, ' ')
  }
}

const cookie = await login()
const results = []
for (const c of cases) {
  if (c.requireLogin && !cookie) {
    results.push({ id: c.id, mode: c.mode, model, pass: false, skipped: true, reason: '需要设置 EVAL_USERNAME/EVAL_PASSWORD 登录后运行' })
    continue
  }
  try {
    const r = await runCase(c, cookie)
    results.push(r)
    console.log(`${r.pass ? 'PASS' : r.skipped ? 'SKIP' : 'FAIL'} ${r.id} [${r.mode}] ${r.skipped ? r.reason : `完成=${r.completed} 引用=${r.citations}/${r.sources} 缺失关键词=${(r.keywordMissing || []).join(',') || '-'} 耗时=${r.latencyMs}ms`}`)
  } catch (e) {
    results.push({ id: c.id, mode: c.mode, model, pass: false, error: String(e?.message || e) })
    console.log(`ERROR ${c.id}: ${e?.message || e}`)
  }
}
const passed = results.filter((r) => r.pass).length
const skipped = results.filter((r) => r.skipped).length
const summary = {
  datasetVersion: dataset.version,
  model,
  ranAt: new Date().toISOString(),
  total: results.length,
  passed,
  failed: results.length - passed - skipped,
  skipped,
  results
}
const outDir = path.join(root, 'eval', 'reports')
fs.mkdirSync(outDir, { recursive: true })
const outFile = opt('--out', path.join(outDir, `${new Date().toISOString().replace(/[:.]/g, '-')}.json`))
fs.writeFileSync(outFile, JSON.stringify(summary, null, 2) + '\n')
console.log(`\n汇总：${passed}/${results.length} 通过，${summary.failed} 失败，${skipped} 跳过；报告：${outFile}`)
process.exit(summary.failed > 0 ? 1 : 0)
