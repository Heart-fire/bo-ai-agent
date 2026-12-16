// 根据 changes.json / apply-update 结果中的 NEW/CHANGED 条目，匹配受影响的评测题。
export function normalizeChangedItems(raw) {
  const list = Array.isArray(raw) ? raw : Array.isArray(raw?.items) ? raw.items : []
  return list.map((item) => ({
    externalId: String(item.external_id ?? item.externalId ?? ''),
    url: String(item.url ?? ''),
    title: String(item.title ?? ''),
    documentNo: String(item.document_no ?? item.documentNo ?? ''),
    changeType: String(item.change_type ?? item.changeType ?? ''),
    changedFields: Array.isArray(item.changed_fields ?? item.changedFields) ? (item.changed_fields ?? item.changedFields) : []
  })).filter((item) => item.changeType === 'NEW' || item.changeType === 'CHANGED')
}

export function matchAffectedCases(evalSet, rawItems) {
  const items = normalizeChangedItems(rawItems)
  const haystacks = items.map((item) => ({
    item,
    hay: [item.title, item.url, item.documentNo, item.externalId].filter(Boolean).join('\n').toLowerCase()
  }))
  const affected = []
  for (const item of evalSet?.cases || []) {
    const markers = Array.isArray(item.expectedSourceAnyOf) ? item.expectedSourceAnyOf.filter(Boolean) : []
    if (!markers.length) continue
    const matchedBy = []
    for (const { item: changed, hay } of haystacks) {
      for (const marker of markers) {
        const needle = String(marker).toLowerCase()
        if (needle && hay.includes(needle)) {
          matchedBy.push({ marker: String(marker), externalId: changed.externalId, changeType: changed.changeType, title: changed.title })
        }
      }
    }
    if (matchedBy.length) affected.push({ id: item.id, category: item.category, mode: item.mode, matchedBy })
  }
  return { items, affected }
}
