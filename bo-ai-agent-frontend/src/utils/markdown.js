import { marked } from 'marked'
import DOMPurify from 'dompurify'
import { evidenceSources, webUrl } from './evidence.js'

export function renderAnswer(text, sources = [], prefix = 'answer') {
  const template = document.createElement('template')
  template.innerHTML = DOMPurify.sanitize(marked.parse(text || '', { breaks: true, gfm: true }), {
    FORBID_TAGS: ['style', 'form', 'input', 'button'], FORBID_ATTR: ['style', 'id', 'name']
  })
  // 模型偶尔把链接或引用写进反引号，仍按资料入口展示。
  for (const code of template.content.querySelectorAll('code')) {
    if (code.closest('pre')) continue
    const value = code.textContent.trim()
    const url = webUrl(value)
    if (url) {
      const link = document.createElement('a')
      link.href = url
      link.textContent = '打开来源网页'
      code.replaceWith(link)
    } else if (/^\[E\d+(?:\s*[-–—、,，]\s*E?\d+)*\]$/.test(value)) code.replaceWith(document.createTextNode(value))
  }
  for (const link of template.content.querySelectorAll('a')) {
    let href = ''
    try { href = webUrl(new URL(link.getAttribute('href'), window.location.origin).href) } catch { /* 无效链接仅保留文字。 */ }
    if (!href) link.replaceWith(document.createTextNode(link.textContent))
    else { link.href = href; link.target = '_blank'; link.rel = 'noopener noreferrer' }
  }
  const known = new Map(evidenceSources(sources).map(source => [source.id, source]))
  const walker = document.createTreeWalker(template.content, NodeFilter.SHOW_TEXT)
  const nodes = []
  while (walker.nextNode()) nodes.push(walker.currentNode)
  for (const node of nodes) {
    if (node.parentElement?.closest('pre,code,a')) continue
    const matches = [...node.textContent.matchAll(/\[(E\d+(?:\s*[-–—、,，]\s*E?\d+)*)\]/g)]
    if (!matches.length) continue
    const replacement = document.createDocumentFragment()
    let offset = 0
    for (const match of matches) {
      replacement.append(node.textContent.slice(offset, match.index))
      const range = match[1].match(/^E(\d+)\s*[-–—]\s*E?(\d+)$/)
      let ids = match[1].split(/\s*[、,，]\s*/).map(id => id.startsWith('E') ? id : `E${id}`)
      if (range) {
        const start = Number(range[1]), end = Number(range[2])
        ids = end >= start && end - start <= 20 ? Array.from({ length: end - start + 1 }, (_, index) => `E${start + index}`) : []
      }
      let linked = false
      for (const id of ids) {
        const source = known.get(id)
        if (!source) continue
        const link = document.createElement('a')
        link.className = 'evidence-citation'
        link.href = `#${prefix}-${source.id}`
        link.dataset.evidenceTarget = `${prefix}-${source.id}`
        link.textContent = `[${source.number}]`
        link.setAttribute('aria-label', `查看依据 ${source.number}：${source.title}`)
        replacement.append(link)
        linked = true
      }
      if (!linked) replacement.append('〔来源待核对〕')
      offset = match.index + match[0].length
    }
    replacement.append(node.textContent.slice(offset))
    node.replaceWith(replacement)
  }
  return template.innerHTML
}

export function followEvidence(event) {
  const link = event.target.closest('a[data-evidence-target]')
  if (!link) return
  event.preventDefault()
  const source = document.getElementById(link.dataset.evidenceTarget)
  source?.scrollIntoView({ behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth', block: 'center' })
  source?.focus({ preventScroll: true })
}
