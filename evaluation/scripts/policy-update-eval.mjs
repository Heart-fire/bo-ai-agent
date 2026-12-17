#!/usr/bin/env node
/**
 * 政策更新定向回归：读取 changes.json 或 apply-update 结果报告，
 * 匹配受影响评测题 → 只跑受影响题 → 对子集跑引用评审 → 核对本批发布 → 与基线对比。
 * 用法：
 *   node evaluation/scripts/policy-update-eval.mjs --changes <changes.json|update-result.json>
 *     [--update-result <apply-update 结果报告>]
 *     [--baseline evaluation/reports/xxx.json] [--baseline-judge evaluation/reports/judge-xxx.json]
 *     [--model deepseek-flash] [--concurrency 2] [--out evaluation/reports/update-regression.json]
 * 状态：ok(0) / regression(1) / eval-failed(2) / judge-failed(2) / not-published(3) /
 *       unverified(4) / no-affected-cases(0，仅表示未覆盖，不代表通过)。
 * 环境变量：需要模型服务与 judge 凭据（与 policy-eval / judge-citations 一致）。
 */
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { spawnSync } from 'node:child_process'
import { matchAffectedCases } from './update-match.mjs'
import {
  classifyUpdateRun,
  compareAgainstBaseline,
  validateEvalReport,
  validateJudgeReport,
  verifyPublication
} from './policy-update-eval-lib.mjs'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..')
const args = process.argv.slice(2)
const opt = (name, fallback) => {
  const i = args.indexOf(name)
  return i >= 0 && args[i + 1] ? args[i + 1] : fallback
}
const changesArg = opt('--changes', '')
if (!changesArg) {
  console.error('缺少 --changes <changes.json 或 apply-update 结果 JSON>')
  process.exit(2)
}
const changesPath = path.resolve(root, changesArg)
const changesData = JSON.parse(fs.readFileSync(changesPath, 'utf8'))
const dataset = JSON.parse(fs.readFileSync(path.join(root, 'evaluation', 'policy-eval-set.json'), 'utf8'))
const baselinePath = opt('--baseline', '') ? path.resolve(root, opt('--baseline', '')) : ''
const baselineJudgePath = opt('--baseline-judge', '') ? path.resolve(root, opt('--baseline-judge', '')) : ''
const updateResultArg = opt('--update-result', '')
const model = opt('--model', process.env.POLICY_EVAL_MODEL || 'deepseek-flash')
const concurrency = opt('--concurrency', '2')
const stamp = new Date().toISOString().replace(/[:.]/g, '-')
const outDir = path.join(root, 'evaluation', 'reports')
fs.mkdirSync(outDir, { recursive: true })
const evalOut = opt('--eval-out', path.join(outDir, `update-${stamp}-eval.json`))
const judgeOut = opt('--judge-out', path.join(outDir, `update-${stamp}-judge.json`))
const outFile = opt('--out', path.join(outDir, `update-${stamp}-regression.json`))

const { items, affected } = matchAffectedCases(dataset, changesData)
const field = (snake, camel) => changesData?.[snake] ?? changesData?.[camel] ?? null
const declaredNew = field('new_count', 'newCount')
const declaredChanged = field('changed_count', 'changedCount')
const report = {
  generatedAt: new Date().toISOString(),
  sourceId: field('source_id', 'sourceId'),
  batchId: field('batch_id', 'batchId'),
  manifestKey: field('manifest_key', 'manifestKey'),
  newCount: Number.isFinite(Number(declaredNew)) ? Number(declaredNew) : items.filter((i) => i.changeType === 'NEW').length,
  changedCount: Number.isFinite(Number(declaredChanged)) ? Number(declaredChanged) : items.filter((i) => i.changeType === 'CHANGED').length,
  unchangedCount: Number(field('unchanged_count', 'unchangedCount') ?? 0),
  changesFile: path.relative(root, changesPath),
  changedItems: items,
  affectedCases: affected.map((item) => ({ id: item.id, category: item.category, mode: item.mode, matchedBy: item.matchedBy })),
  baseline: baselinePath ? path.relative(root, baselinePath) : null,
  baselineJudge: baselineJudgePath ? path.relative(root, baselineJudgePath) : null,
  evalReport: null,
  judgeReport: null,
  evalStatus: null,
  judgeStatus: null,
  publication: null,
  comparison: [],
  summary: null
}

function writeReport() {
  fs.writeFileSync(outFile, JSON.stringify(report, null, 2) + '\n')
}

function readJsonIfExists(file) {
  if (!file || !fs.existsSync(file)) return null
  try {
    return JSON.parse(fs.readFileSync(file, 'utf8'))
  } catch {
    return null
  }
}

if (!affected.length) {
  report.summary = {
    affectedCaseCount: 0,
    status: 'no-affected-cases',
    exitCode: 0,
    message: '变更条目未匹配到任何评测题'
  }
  writeReport()
  console.log('未匹配到受影响评测题，跳过评测；报告：' + outFile)
  process.exit(0)
}

// 发布核验：优先用显式 --update-result；--changes 本身是 apply-update 结果时直接复用。
let updateResult = null
let updateResultError = null
if (updateResultArg) {
  const updateResultPath = path.resolve(root, updateResultArg)
  if (!fs.existsSync(updateResultPath)) updateResultError = 'update-result-missing'
  else {
    try {
      updateResult = JSON.parse(fs.readFileSync(updateResultPath, 'utf8'))
    } catch {
      updateResultError = 'update-result-invalid'
    }
  }
} else if (Array.isArray(changesData?.publication)) {
  updateResult = changesData
}
const publication = updateResultError
  ? { state: 'failed', targets: [], failures: [{ reason: updateResultError }], entries: [] }
  : verifyPublication({ changesData, updateResult })
report.publication = publication

const ids = affected.map((item) => item.id)
console.log(`匹配到 ${ids.length} 道受影响题：${ids.join(', ')}`)
const evalRun = spawnSync(process.execPath, [
  path.join(root, 'evaluation', 'scripts', 'policy-eval.mjs'),
  '--cases', ids.join(','), '--model', model, '--concurrency', String(concurrency), '--out', evalOut
], { cwd: root, stdio: 'inherit' })
const evalStatus = { ok: false, failures: [] }
let evalAfter = null
if (evalRun.error) {
  evalStatus.failures.push({ reason: 'eval-spawn-error', error: String(evalRun.error?.message || evalRun.error) })
} else if (!fs.existsSync(evalOut)) {
  evalStatus.failures.push({ reason: 'missing-eval-report', exitStatus: evalRun.status ?? null })
} else {
  evalAfter = readJsonIfExists(evalOut)
  if (evalAfter) {
    report.evalReport = path.relative(root, evalOut)
    evalStatus.failures.push(...validateEvalReport({ affectedIds: ids, report: evalAfter }).failures)
  } else {
    evalStatus.failures.push({ reason: 'invalid-eval-report' })
  }
}
evalStatus.ok = evalStatus.failures.length === 0
report.evalStatus = evalStatus

const qaIds = affected.filter((item) => item.mode !== 'writing').map((item) => item.id)
const judgeStatus = { required: qaIds.length > 0, ok: true, failures: [] }
let judgeAfter = null
let comparisonResult = null

if (evalStatus.ok) {
  if (qaIds.length) {
    const judgeRun = spawnSync(process.execPath, [
      path.join(root, 'scripts', 'judge-citations.mjs'), '--report', evalOut, '--out', judgeOut
    ], { cwd: root, stdio: 'inherit' })
    if (judgeRun.error) {
      judgeStatus.failures.push({ reason: 'judge-spawn-error', error: String(judgeRun.error?.message || judgeRun.error) })
    } else if (!fs.existsSync(judgeOut)) {
      judgeStatus.failures.push({ reason: 'missing-judge-report', exitStatus: judgeRun.status ?? null })
    } else {
      judgeAfter = readJsonIfExists(judgeOut)
      if (judgeAfter) {
        report.judgeReport = path.relative(root, judgeOut)
        judgeStatus.failures.push(...validateJudgeReport({ qaIds, report: judgeAfter }).failures)
      } else {
        judgeStatus.failures.push({ reason: 'invalid-judge-report' })
      }
    }
  } else {
    console.log('受影响题均为写作模式，跳过引用评审')
  }
  judgeStatus.ok = judgeStatus.failures.length === 0

  const beforeEval = readJsonIfExists(baselinePath)
  const beforeJudge = readJsonIfExists(baselineJudgePath)
  comparisonResult = compareAgainstBaseline({
    affected,
    beforeEvalResults: beforeEval?.results ?? null,
    beforeJudgeResults: beforeJudge?.results ?? null,
    afterEvalResults: evalAfter?.results,
    afterJudgeResults: judgeAfter?.results
  })
  report.comparison = comparisonResult.comparison
} else {
  judgeStatus.failures.push({ reason: 'skipped-after-eval-failed' })
  judgeStatus.ok = !judgeStatus.required
}
report.judgeStatus = judgeStatus

const classification = classifyUpdateRun({
  affectedCount: affected.length,
  evalFailed: !evalStatus.ok,
  judgeRequired: judgeStatus.required,
  judgeFailed: !judgeStatus.ok,
  publication,
  ruleRegressions: comparisonResult?.ruleRegressions ?? 0,
  judgeRegressions: comparisonResult?.judgeRegressions ?? 0
})

report.summary = {
  affectedCaseCount: affected.length,
  status: classification.status,
  exitCode: classification.exitCode,
  eval: { ok: evalStatus.ok, failures: evalStatus.failures },
  publication: {
    state: publication.state,
    targets: publication.targets.length,
    failures: publication.failures
  },
  rule: evalStatus.ok
    ? comparisonResult.rule
    : { passedBefore: null, passedAfter: null, regressions: 0 },
  judge: judgeAfter
    ? {
        ...comparisonResult.judge,
        ok: judgeStatus.ok,
        failures: judgeStatus.failures,
        supportedRate: judgeAfter.metrics?.supportedRate ?? null,
        groundedRate: judgeAfter.metrics?.groundedRate ?? null
      }
    : null
}
writeReport()
console.log(`\n定向回归：${summaryLine(report.summary)}`)
console.log(`报告：${outFile}`)

function summaryLine(summary) {
  const rule = `机械校验 before=${summary.rule.passedBefore ?? '-'} after=${summary.rule.passedAfter} regressions=${summary.rule.regressions}`
  const judge = summary.judge
    ? `；引用评审 unsupported/contradicted before=${summary.judge.unsupportedOrContradictedBefore ?? '-'} after=${summary.judge.unsupportedOrContradictedAfter} regressions=${summary.judge.regressions} supportedRate=${summary.judge.supportedRate == null ? '-' : (summary.judge.supportedRate * 100).toFixed(1) + '%'}`
    : (summary.eval?.ok === false ? '' : '；引用评审未执行')
  const pub = `；发布核验 ${summary.publication.state}（目标 ${summary.publication.targets}，问题 ${summary.publication.failures.length}）`
  return `${summary.status}（${rule}${judge}${pub}）`
}

process.exit(report.summary.exitCode)
