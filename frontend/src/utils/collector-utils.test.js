import test from 'node:test'
import assert from 'node:assert/strict'
import { vectorReasonLabel, vectorReasonTone, vectorResultSummary } from '../views/admin/collector-utils.js'

test('向量发布核验摘要：通过/失败/无需导入三类结论', () => {
  assert.equal(
    vectorResultSummary({
      verified: true,
      publicationSummary: { targets: 2, published: 2, notIndexed: 0, metadataMismatch: 0 }
    }),
    '发布核验通过：目标 2 条，已发布 2 条，未索引 0 条，元数据不一致 0 条'
  )
  assert.equal(
    vectorResultSummary({
      verified: false,
      publicationSummary: { targets: 2, published: 0, notIndexed: 1, metadataMismatch: 1 }
    }),
    '发布核验未通过：目标 2 条，已发布 0 条，未索引 1 条，元数据不一致 1 条'
  )
  assert.equal(
    vectorResultSummary({ skipped: true, message: '本批无 NEW/CHANGED 条目，无需导入' }),
    '本批无 NEW/CHANGED 条目，无需导入'
  )
})

test('逐条失败原因：只有已发布是绿色，其余原因明确可读', () => {
  assert.equal(vectorReasonLabel('PUBLISHED'), '已发布')
  assert.equal(vectorReasonTone('PUBLISHED'), 'green')
  assert.equal(vectorReasonLabel('METADATA_MISMATCH'), '元数据不一致')
  assert.equal(vectorReasonLabel('NOT_INDEXED'), '未索引')
  assert.equal(vectorReasonLabel('DOCUMENT_NOT_FOUND'), '文档未找到')
  assert.equal(vectorReasonTone('METADATA_MISMATCH'), 'red')
})
