import test from 'node:test'
import assert from 'node:assert/strict'
import { normalizeChangedItems, matchAffectedCases } from './update-match.mjs'

const evalSet = {
  cases: [
    { id: 'qa-a', category: '时效', mode: 'qa', expectedSourceAnyOf: ['城市更新规划'] },
    { id: 'qa-b', category: '材料', mode: 'qa', expectedSourceAnyOf: ['4762461', 'P020.doc'] },
    { id: 'qa-c', category: '跨区', mode: 'qa' },
    { id: 'qa-d', category: '资格', mode: 'qa', expectedSourceAnyOf: ['不存在'] }
  ]
}

test('只提取 NEW/CHANGED 条目并兼容 changes.json 与 apply-update 结果', () => {
  assert.equal(normalizeChangedItems({
    items: [
      { external_id: '4400940', change_type: 'CHANGED', title: '政策一' },
      { external_id: '4400800', change_type: 'NEW', title: '政策二' },
      { external_id: '4400900', change_type: 'UNCHANGED', title: '政策三' }
    ]
  }).length, 2)
  assert.equal(normalizeChangedItems([
    { externalId: '1', changeType: 'CHANGED' },
    { externalId: '2', changeType: 'UNCHANGED' }
  ]).length, 1)
})

test('按标题、URL、文号和 external_id 子串匹配受影响题', () => {
  const { affected } = matchAffectedCases(evalSet, {
    items: [
      { external_id: 'X1', change_type: 'CHANGED', title: '北京市“十五五”城市更新规划通知' },
      { external_id: '4762461', change_type: 'CHANGED', title: '其他政策' }
    ]
  })
  assert.deepEqual(affected.map((item) => item.id), ['qa-a', 'qa-b'])
  assert.equal(affected[0].matchedBy[0].marker, '城市更新规划')
  assert.equal(affected[1].matchedBy[0].marker, '4762461')
})

test('UNCHANGED 条目不触发题目，无匹配时返回空列表', () => {
  assert.deepEqual(matchAffectedCases(evalSet, { items: [{ external_id: '城市更新规划', change_type: 'UNCHANGED' }] }).affected, [])
  assert.deepEqual(matchAffectedCases(evalSet, { items: [{ external_id: 'X9', change_type: 'NEW', title: '无关政策' }] }).affected, [])
})
