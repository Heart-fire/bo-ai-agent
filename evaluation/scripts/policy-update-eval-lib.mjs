// 政策更新定向回归的纯判定逻辑：状态机、报告完整性校验与基线对比。
import { normalizeChangedItems } from './update-match.mjs'

export const UPDATE_STATUS_EXIT_CODES = {
  ok: 0,
  regression: 1,
  'eval-failed': 2,
  'judge-failed': 2,
  'not-published': 3,
  unverified: 4,
  'no-affected-cases': 0
}

/** 按阻塞程度给出唯一结论；只有全部校验通过才是 ok。 */
export function classifyUpdateRun({
  affectedCount,
  evalFailed = false,
  judgeRequired = false,
  judgeFailed = false,
  publication = null,
  ruleRegressions = 0,
  judgeRegressions = 0
}) {
  let status
  if (!affectedCount) status = 'no-affected-cases'
  else if (evalFailed) status = 'eval-failed'
  else if (judgeRequired && judgeFailed) status = 'judge-failed'
  else if (publication?.state === 'failed') status = 'not-published'
  else if (ruleRegressions > 0 || judgeRegressions > 0) status = 'regression'
  else if (publication?.state !== 'verified') status = 'unverified'
  else status = 'ok'
  return { status, exitCode: UPDATE_STATUS_EXIT_CODES[status] }
}

/** 核对 apply-update 结果报告：本批 NEW/CHANGED 是否已索引且元数据快照与清单一致。 */
export function verifyPublication({ changesData, updateResult }) {
  const targets = normalizeChangedItems(changesData).map((item) => item.externalId)
  if (!updateResult) {
    return { state: 'unverified', targets, failures: [{ reason: 'missing-update-result' }], entries: [] }
  }
  const failures = []
  const list = Array.isArray(updateResult.publication) ? updateResult.publication : null
  if (list === null) failures.push({ reason: 'missing-publication-section' })
  if (Number(updateResult.failed || 0) > 0) failures.push({ reason: 'import-failed', count: Number(updateResult.failed) })
  const byId = new Map((list || []).map((entry) => [String(entry.externalId ?? entry.external_id ?? ''), entry]))
  const entries = []
  for (const externalId of targets) {
    const entry = byId.get(externalId)
    if (!entry) {
      failures.push({ externalId, reason: 'missing-publication-check' })
      continue
    }
    entries.push(entry)
    if (!entry.found) failures.push({ externalId, reason: 'document-not-found' })
    else if (!entry.indexed) failures.push({ externalId, reason: 'not-indexed' })
    else if (!entry.metadataMatches) {
      failures.push({
        externalId,
        reason: 'metadata-mismatch',
        expected: entry.expectedMetadataSha256 ?? null,
        actual: entry.metadataSha256 ?? null,
        abolitionDate: entry.abolitionDate ?? null,
        validityStatus: entry.validityStatus ?? null
      })
    }
  }
  return { state: failures.length ? 'failed' : 'verified', targets, failures, entries }
}

/** 受影响题必须每题都有可判定的机械校验结果，否则视为评测执行失败。 */
export function validateEvalReport({ affectedIds, report }) {
  const failures = []
  if (!report || !Array.isArray(report.results)) {
    return { failed: true, failures: [{ reason: 'missing-eval-report' }] }
  }
  const byId = new Map(report.results.map((item) => [item.id, item]))
  for (const id of affectedIds) {
    const item = byId.get(id)
    if (!item) failures.push({ id, reason: 'missing-case-result' })
    else if (item.error) failures.push({ id, reason: 'case-error', error: String(item.error) })
    else if (item.skipped === true) failures.push({ id, reason: 'case-skipped' })
    else if (typeof item.pass !== 'boolean') failures.push({ id, reason: 'missing-pass-flag' })
  }
  return { failed: failures.length > 0, failures }
}

/** 需要引用评审的问答题必须每题都有计数结果且无题级错误。 */
export function validateJudgeReport({ qaIds, report }) {
  const failures = []
  if (!report || !Array.isArray(report.results)) {
    return { failed: true, failures: [{ reason: 'missing-judge-report' }] }
  }
  if (Number(report.failedCases || 0) > 0) {
    failures.push({ reason: 'judge-case-errors', count: Number(report.failedCases) })
  }
  const byId = new Map(report.results.map((item) => [item.id, item]))
  for (const id of qaIds) {
    const item = byId.get(id)
    if (!item) failures.push({ id, reason: 'missing-judge-result' })
    else if (item.error) failures.push({ id, reason: 'judge-error', error: String(item.error) })
    else if (!item.counts) failures.push({ id, reason: 'missing-counts' })
  }
  return { failed: failures.length > 0, failures }
}

/** 与基线逐题对比，统计机械校验与引用评审的回退数。 */
export function compareAgainstBaseline({
  affected,
  beforeEvalResults,
  beforeJudgeResults,
  afterEvalResults,
  afterJudgeResults
}) {
  const byId = (list) => new Map((Array.isArray(list) ? list : []).map((item) => [item.id, item]))
  const beforeEval = byId(beforeEvalResults)
  const beforeJudge = byId(beforeJudgeResults)
  const afterEval = byId(afterEvalResults)
  const afterJudge = byId(afterJudgeResults)
  const beforeEvalAvailable = Array.isArray(beforeEvalResults)
  const beforeJudgeAvailable = Array.isArray(beforeJudgeResults)
  let rulePassedBefore = 0
  let rulePassedAfter = 0
  let ruleRegressions = 0
  let judgeUnsupportedBefore = 0
  let judgeUnsupportedAfter = 0
  let judgeRegressions = 0
  const comparison = []
  for (const item of affected) {
    const before = beforeEval.get(item.id)
    const after = afterEval.get(item.id)
    const beforeJudgeItem = beforeJudge.get(item.id)
    const afterJudgeItem = afterJudge.get(item.id)
    const beforePass = before ? before.pass === true : null
    const afterPass = after ? after.pass === true : null
    if (beforePass === true) rulePassedBefore++
    if (afterPass === true) rulePassedAfter++
    const ruleRegressed = beforePass === true && afterPass === false
    if (ruleRegressed) ruleRegressions++
    const beforeBad = beforeJudgeItem?.counts
      ? (beforeJudgeItem.counts.unsupported || 0) + (beforeJudgeItem.counts.contradicted || 0) : null
    const afterBad = afterJudgeItem?.counts
      ? (afterJudgeItem.counts.unsupported || 0) + (afterJudgeItem.counts.contradicted || 0) : null
    if (beforeBad !== null) judgeUnsupportedBefore += beforeBad
    if (afterBad !== null) judgeUnsupportedAfter += afterBad
    const judgeRegressed = beforeBad !== null && afterBad !== null && afterBad > beforeBad
    if (judgeRegressed) judgeRegressions++
    comparison.push({
      id: item.id,
      category: item.category,
      rule: { beforePass, afterPass, regressed: ruleRegressed },
      judge: {
        before: beforeJudgeItem?.counts || null,
        after: afterJudgeItem?.counts || null,
        regressed: judgeRegressed
      }
    })
  }
  return {
    comparison,
    rule: {
      passedBefore: beforeEvalAvailable ? rulePassedBefore : null,
      passedAfter: rulePassedAfter,
      regressions: ruleRegressions
    },
    judge: {
      unsupportedOrContradictedBefore: beforeJudgeAvailable ? judgeUnsupportedBefore : null,
      unsupportedOrContradictedAfter: judgeUnsupportedAfter,
      regressions: judgeRegressions
    },
    ruleRegressions,
    judgeRegressions
  }
}
