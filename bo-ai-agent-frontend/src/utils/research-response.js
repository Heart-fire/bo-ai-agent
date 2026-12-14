import { webUrl } from './evidence.js'

// 研究只展示工具真实返回的网页来源。
export function addResearchCards(message, cards = []) {
  if (!Array.isArray(cards)) return
  const sources = (message.sources ||= [])
  for (const item of cards) {
    const card = item?.card || item
    if (!card) continue
    const links = card.url
      ? [{ url: card.url, title: card.title }]
      : card.links || []
    for (const link of links) {
      const url = webUrl(link.url)
      if (!url || sources.some((source) => source.url === url)) continue
      sources.push({
        id: `E${sources.length + 1}`,
        title: link.title || card.title || '网页来源',
        url,
        text: card.text || card.description || '',
        location: '联网查证资料'
      })
    }
  }
}

export function applyResearchEvent(message, event) {
  switch (event.type) {
    case 'step':
      message.researchSteps.push({
        label: `查证第 ${event.stepNumber || event.number || message.researchSteps.length + 1} 步`
      })
      break
    case 'action':
      for (const item of Array.isArray(event.data) ? event.data : []) {
        const names = {
          loadSkill: '加载政策查证流程',
          readOfficialPage: '读取官方原文',
          webSearch: '搜索政策资料',
          webSearchAdvanced: '搜索政策资料',
          doTerminate: '结束查证'
        }
        message.researchSteps.push({
          label: names[item.toolName || event.tool] || '整理查证结果'
        })
      }
      addResearchCards(message, event.data)
      break
    case 'summary':
      message.summaryText = event.conclusion || ''
      if (!message.content) message.content = message.summaryText
      addResearchCards(message, event.cards)
      break
    case 'summary_stream':
      if (!message.summaryStreaming) {
        message.content = ''
        message.summaryStreaming = true
      }
      message.content += event.content || ''
      break
    case 'error':
      message.error = event.message || '本次分析未完成，请重试。'
      break
  }
}
