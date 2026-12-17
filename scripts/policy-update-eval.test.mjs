import test from 'node:test'
import assert from 'node:assert/strict'
import {
  classifyUpdateRun,
  compareAgainstBaseline,
  validateEvalReport,
  validateJudgeReport,
  verifyPublication
} from './policy-update-eval-lib.mjs'

const changed = {
  items: [
    { external_id: 'X1', url: 'https://example.gov.cn/a', title: '政策一', change_type: 'CHANGED', changed_fields: ['abolitionDate'] },
    { external_id: 'X2', url: 'https://example.gov.cn/b', title: '政策二', change_type: 'UNCHANGED' }
  ]
}

const publishedEntry = {
  externalId: 'X1', found: true, indexed: true, metadataMatches: true,
  expectedMetadataSha256: 'a'.repeat(64), metadataSha256: 'a'.repeat(64)
}

const okUpdateResult = { failed: 0, publication: [publishedEntry] }

test('发布核验：目标全部索引且元数据一致才算 verified', () => {
  const result = verifyPublication({ changesData: changed, updateResult: okUpdateResult })
  assert.equal(result.state, 'verified')
  assert.deepEqual(result.targets, ['X1'])
  assert.deepEqual(result.failures, [])
})

test('发布核验：未提供更新结果时是 unverified 而不是 verified', () => {
  const result = verifyPublication({ changesData: changed, updateResult: null })
  assert.equal(result.state, 'unverified')
})

test('发布核验：缺条目、未索引、元数据不一致、导入失败都归为 failed', () => {
  assert.equal(verifyPublication({ changesData: changed, updateResult: { failed: 0, publication: [] } }).state, 'failed')
  assert.equal(verifyPublication({
    changesData: changed,
    updateResult: { failed: 0, publication: [{ ...publishedEntry, found: false, indexed: false, metadataMatches: false }] }
  }).failures[0].reason, 'document-not-found')
  assert.equal(verifyPublication({
    changesData: changed,
    updateResult: { failed: 0, publication: [{ ...publishedEntry, indexed: false, metadataMatches: false }] }
  }).failures[0].reason, 'not-indexed')
  const mismatch = verifyPublication({
    changesData: changed,
    updateResult: { failed: 0, publication: [{ ...publishedEntry, metadataMatches: false, abolitionDate: '2027-12-31' }] }
  })
  assert.equal(mismatch.state, 'failed')
  assert.equal(mismatch.failures[0].reason, 'metadata-mismatch')
  assert.equal(verifyPublication({
    changesData: changed,
    updateResult: { failed: 1, publication: [publishedEntry] }
  }).failures[0].reason, 'import-failed')
})

test('评测报告校验：缺题、题级错误、跳过、缺 pass 标志都判失败', () => {
  assert.equal(validateEvalReport({ affectedIds: ['qa-1'], report: { results: [{ id: 'qa-1', pass: true }] } }).failed, false)
  assert.equal(validateEvalReport({ affectedIds: ['qa-1', 'qa-2'], report: { results: [{ id: 'qa-1', pass: true }] } }).failures[0].reason, 'missing-case-result')
  assert.equal(validateEvalReport({ affectedIds: ['qa-1'], report: { results: [{ id: 'qa-1', error: 'timeout' }] } }).failures[0].reason, 'case-error')
  assert.equal(validateEvalReport({ affectedIds: ['qa-1'], report: { results: [{ id: 'qa-1', skipped: true }] } }).failures[0].reason, 'case-skipped')
  assert.equal(validateEvalReport({ affectedIds: ['qa-1'], report: null }).failed, true)
})

test('引用评审校验：报告缺失、失败题、缺题或计数都判失败', () => {
  assert.equal(validateJudgeReport({ qaIds: ['qa-1'], report: { failedCases: 0, results: [{ id: 'qa-1', counts: { unsupported: 0, contradicted: 0 } }] } }).failed, false)
  assert.equal(validateJudgeReport({ qaIds: ['qa-1'], report: null }).failures[0].reason, 'missing-judge-report')
  assert.equal(validateJudgeReport({ qaIds: ['qa-1'], report: { failedCases: 1, results: [] } }).failures[0].reason, 'judge-case-errors')
  assert.equal(validateJudgeReport({ qaIds: ['qa-1'], report: { failedCases: 0, results: [] } }).failures[0].reason, 'missing-judge-result')
  assert.equal(validateJudgeReport({ qaIds: ['qa-1'], report: { failedCases: 0, results: [{ id: 'qa-1' }] } }).failures[0].reason, 'missing-counts')
})

test('状态机：唯一绿色 ok 需要评测、评审、发布核验和基线对比全部通过', () => {
  const base = {
    affectedCount: 1, evalFailed: false, judgeRequired: true, judgeFailed: false,
    publication: { state: 'verified' }, ruleRegressions: 0, judgeRegressions: 0
  }
  assert.deepEqual(classifyUpdateRun(base), { status: 'ok', exitCode: 0 })
  assert.deepEqual(classifyUpdateRun({ ...base, affectedCount: 0 }), { status: 'no-affected-cases', exitCode: 0 })
  assert.deepEqual(classifyUpdateRun({ ...base, evalFailed: true }), { status: 'eval-failed', exitCode: 2 })
  assert.deepEqual(classifyUpdateRun({ ...base, judgeFailed: true }), { status: 'judge-failed', exitCode: 2 })
  assert.deepEqual(classifyUpdateRun({ ...base, publication: { state: 'failed' } }), { status: 'not-published', exitCode: 3 })
  assert.deepEqual(classifyUpdateRun({ ...base, ruleRegressions: 1 }), { status: 'regression', exitCode: 1 })
  assert.deepEqual(classifyUpdateRun({ ...base, judgeRegressions: 1 }), { status: 'regression', exitCode: 1 })
  assert.deepEqual(classifyUpdateRun({ ...base, publication: { state: 'unverified' } }), { status: 'unverified', exitCode: 4 })
  // 写作模式题不需要引用评审
  assert.deepEqual(classifyUpdateRun({ ...base, judgeRequired: false, judgeFailed: false }), { status: 'ok', exitCode: 0 })
  // 阻塞优先级：评测失败 > 评审失败 > 发布未落地 > 回退 > 未核验
  assert.equal(classifyUpdateRun({ ...base, evalFailed: true, judgeFailed: true, publication: { state: 'failed' } }).status, 'eval-failed')
  assert.equal(classifyUpdateRun({ ...base, judgeFailed: true, publication: { state: 'failed' } }).status, 'judge-failed')
  assert.equal(classifyUpdateRun({ ...base, publication: { state: 'failed' }, ruleRegressions: 1 }).status, 'not-published')
  assert.equal(classifyUpdateRun({ ...base, publication: { state: 'unverified' }, ruleRegressions: 1 }).status, 'regression')
})

test('基线对比：机械校验与引用评审的回退分别统计', () => {
  const affected = [{ id: 'qa-1', category: '时效' }, { id: 'qa-2', category: '材料' }]
  const result = compareAgainstBaseline({
    affected,
    beforeEvalResults: [{ id: 'qa-1', pass: true }, { id: 'qa-2', pass: true }],
    beforeJudgeResults: [{ id: 'qa-1', counts: { unsupported: 0, contradicted: 0 } }, { id: 'qa-2', counts: { unsupported: 0, contradicted: 0 } }],
    afterEvalResults: [{ id: 'qa-1', pass: true }, { id: 'qa-2', pass: false }],
    afterJudgeResults: [{ id: 'qa-1', counts: { unsupported: 1, contradicted: 0 } }, { id: 'qa-2', counts: { unsupported: 0, contradicted: 0 } }]
  })
  assert.equal(result.rule.passedBefore, 2)
  assert.equal(result.rule.passedAfter, 1)
  assert.equal(result.ruleRegressions, 1)
  assert.equal(result.judgeRegressions, 1)
  assert.equal(result.comparison.find((row) => row.id === 'qa-2').rule.regressed, true)
  // 无基线时不误报回退
  const noBaseline = compareAgainstBaseline({
    affected,
    beforeEvalResults: null,
    beforeJudgeResults: null,
    afterEvalResults: [{ id: 'qa-1', pass: false }, { id: 'qa-2', pass: true }],
    afterJudgeResults: []
  })
  assert.equal(noBaseline.rule.passedBefore, null)
  assert.equal(noBaseline.ruleRegressions, 0)
  assert.equal(noBaseline.judgeRegressions, 0)
})
