// 只把可打开的网页地址显示为链接。
export function webUrl(value) {
  try {
    const url = new URL(value)
    return ['http:', 'https:'].includes(url.protocol) && !url.username && !url.password ? url.href : ''
  } catch { return '' }
}

export function evidenceLocation(value = '') {
  const location = String(value)
  if (!location) return '正文摘录'
  const page = location.match(/第\s*(\d+)\s*页/)
  if (page) return `第 ${page[1]} 页`
  // CSS选择器用于机器定位，不能作为段落序号解释。
  if (/nth-child|[>#]|\.[\w-]+|\b(?:html|body|article)\b/i.test(location)) return '网页正文摘录'
  return location
}

export function evidenceSources(sources = []) {
  if (!Array.isArray(sources)) return []
  const seen = new Set()
  return sources.filter(source => source && /^E\d+$/.test(source.id) && !seen.has(source.id) && seen.add(source.id))
    .map(source => {
      const url = webUrl(source.url || source.sourceUrl)
      return { ...source, url, title: source.title || '未命名资料',
        site: url ? new URL(url).hostname : '官方链接待补',
        label: evidenceLocation(source.location), number: source.id.slice(1) }
    })
}

export function answerWithSources(text, sources) {
  const items = evidenceSources(sources)
  if (!items.length) return text
  return `${text}\n\n依据资料：\n${items.map(source =>
    `[${source.id}] ${source.title}\n${source.url || '官方链接待补'}${source.text ? `\n原文：${source.text}` : ''}`).join('\n\n')}`
}
