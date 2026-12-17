import test from 'node:test'
import assert from 'node:assert/strict'
import { updateStatusLabel, updateStatusTone } from '../views/admin/admin-format.js'

test('政策更新状态：失败类状态均为红色，未核验与未覆盖为橙色，只有 ok 是绿色', () => {
  assert.equal(updateStatusLabel('ok'), '回归通过')
  assert.equal(updateStatusTone('ok'), 'green')
  assert.equal(updateStatusLabel('eval-failed'), '评测执行失败')
  assert.equal(updateStatusTone('eval-failed'), 'red')
  assert.equal(updateStatusLabel('judge-failed'), '引用评审失败')
  assert.equal(updateStatusTone('judge-failed'), 'red')
  assert.equal(updateStatusLabel('not-published'), '发布未落地')
  assert.equal(updateStatusTone('not-published'), 'red')
  assert.equal(updateStatusLabel('unverified'), '发布未核验')
  assert.equal(updateStatusTone('unverified'), 'amber')
  assert.equal(updateStatusTone('no-affected-cases'), 'amber')
})
