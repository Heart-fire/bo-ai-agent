#!/usr/bin/env node
/**
 * 政策更新定向回归：读取 changes.json 或 apply-update 结果报告，
 * 匹配受影响评测题 → 只跑受影响题 → 对子集跑引用评审 → 与基线对比。
 * 用法：
 *   node scripts/policy-update-eval.mjs --changes <changes.json|update-result.json>
 *     [--baseline eval/reports/xxx.json] [--baseline-judge eval/reports/judge-xxx.json]
 *     [--model deepseek-flash] [--concurrency 2] [--out eval/reports/update-regression.json]
 * 环境变量：需要模型服务与 judge 凭据（与 policy-eval / judge-citations 一致）。
 */
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { spawnSync } from 'node:child_process'
import { matchAffectedCases } from './update-match.mjs'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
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
const dataset = JSON.parse(fs.readFileSync(path.join(root, 'eval', 'policy-eval-set.json'), 'utf8'))
const baselinePath = opt('--baseline', '') ? path.resolve(root, opt('--baseline', '')) : ''
const baselineJudgePath = opt('--baseline-judge', '') ? path.resolve(root, opt('--baseline-judge', '')) : ''
const model = opt('--model', process.env.POLICY_EVAL_MODEL || 'deepseek-flash')
const concurrency = opt('--concurrency', '2')
const stamp = new Date().toISOString().replace(/[:.]/g, '-')
const outDir = path.join(root, 'eval', 'reports')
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
  comparison: [],
  summary: null
}

function writeReport() {
  fs.writeFileSync(outFile, JSON.stringify(report, null, 2) + '\n')
}

if (!affected.length) {
  report.summary = { affectedCaseCount: 0, status: 'no-affected-cases', message: '变更条目未匹配到任何评测题' }
  writeReport()
  console.log('未匹配到受影响评测题，跳过评测；报告：' + outFile)
  process.exit(0)
}

const ids = affected.map((item) => item.id)
console.log(`匹配到 ${ids.length} 道受影响题：${ids.join(', ')}`)
const evalRun = spawnSync(process.execPath, [
  path.join(root, 'scripts', 'policy-eval.mjs'),
  '--cases', ids.join(','), '--model', model, '--concurrency', String(concurrency), '--out', evalOut
], { cwd: root, stdio: 'inherit' })
if (!fs.existsSync(evalOut)) {
  console.error(`评测未生成报告（exit=${evalRun.status}）`)
  process.exit(2)
}
report.evalReport = path.relative(root, evalOut)
const evalAfter = JSON.parse(fs.readFileSync(evalOut, 'utf8'))

const qaIds = affected.filter((item) => item.mode !== 'writing').map((item) => item.id)
let judgeAfter = null
if (qaIds.length) {
  const judgeRun = spawnSync(process.execPath, [
    path.join(root, 'scripts', 'judge-citations.mjs'), '--report', evalOut, '--out', judgeOut
  ], { cwd: root, stdio: 'inherit' })
  if (fs.existsSync(judgeOut)) {
    judgeAfter = JSON.parse(fs.readFileSync(judgeOut, 'utf8'))
    report.judgeReport = path.relative(root, judgeOut)
  } else {
    console.warn(`引用评审未生成报告（exit=${judgeRun.status}），继续输出机械校验对比`)
  }
} else {
  console.log('受影响题均为写作模式，跳过引用评审')
}

const byId = (list) => new Map((list || []).map((item) => [item.id, item]))
const beforeEval = baselinePath && fs.existsSync(baselinePath) ? byId(JSON.parse(fs.readFileSync(baselinePath, 'utf8')).results) : new Map()
const beforeJudge = baselineJudgePath && fs.existsSync(baselineJudgePath)
  ? byId(JSON.parse(fs.readFileSync(baselineJudgePath, 'utf8')).results) : new Map()
const afterEval = byId(evalAfter.results)
const afterJudge = byId(judgeAfter?.results)

let rulePassedBefore = 0, rulePassedAfter = 0, ruleRegressions = 0
let judgeUnsupportedBefore = 0, judgeUnsupportedAfter = 0, judgeRegressions = 0
for (const item of affected) {
  const b = beforeEval.get(item.id)
  const a = afterEval.get(item.id)
  const bj = beforeJudge.get(item.id)
  const aj = afterJudge.get(item.id)
  const beforePass = b ? b.pass === true : null
  const afterPass = a ? a.pass === true : null
  if (beforePass === true) rulePassedBefore++
  if (afterPass === true) rulePassedAfter++
  const ruleRegressed = beforePass === true && afterPass === false
  if (ruleRegressed) ruleRegressions++
  const beforeBad = bj?.counts ? (bj.counts.unsupported || 0) + (bj.counts.contradicted || 0) : null
  const afterBad = aj?.counts ? (aj.counts.unsupported || 0) + (aj.counts.contradicted || 0) : null
  if (beforeBad !== null) judgeUnsupportedBefore += beforeBad
  if (afterBad !== null) judgeUnsupportedAfter += afterBad
  const judgeRegressed = beforeBad !== null && afterBad !== null && afterBad > beforeBad
  if (judgeRegressed) judgeRegressions++
  report.comparison.push({
    id: item.id,
    category: item.category,
    rule: { beforePass, afterPass, regressed: ruleRegressed },
    judge: {
      before: bj?.counts || null,
      after: aj?.counts || null,
      regressed: judgeRegressed
    }
  })
}
report.summary = {
  affectedCaseCount: affected.length,
  status: ruleRegressions > 0 || judgeRegressions > 0 ? 'regression' : 'ok',
  rule: { passedBefore: baselinePath ? rulePassedBefore : null, passedAfter: rulePassedAfter, regressions: ruleRegressions },
  judge: judgeAfter ? {
    unsupportedOrContradictedBefore: baselineJudgePath ? judgeUnsupportedBefore : null,
    unsupportedOrContradictedAfter: judgeUnsupportedAfter,
    regressions: judgeRegressions,
    supportedRate: judgeAfter.metrics?.supportedRate ?? null,
    groundedRate: judgeAfter.metrics?.groundedRate ?? null
  } : null
}
writeReport()
console.log(`\n定向回归：${summaryLine(report.summary)}`)
console.log(`报告：${outFile}`)
function summaryLine(summary) {
  const rule = `机械校验 before=${summary.rule.passedBefore ?? '-'} after=${summary.rule.passedAfter} regressions=${summary.rule.regressions}`
  const judge = summary.judge
    ? `；引用评审 unsupported/contradicted before=${summary.judge.unsupportedOrContradictedBefore ?? '-'} after=${summary.judge.unsupportedOrContradictedAfter} regressions=${summary.judge.regressions} supportedRate=${(summary.judge.supportedRate * 100).toFixed(1)}%`
    : ''
  return `${summary.status}（${rule}${judge}）`
}
process.exit(report.summary.status === 'regression' ? 1 : 0)
