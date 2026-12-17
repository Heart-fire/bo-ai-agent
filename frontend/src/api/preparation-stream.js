// 使用请求体传递申请情况，避免放进URL。
export function openPreparationStream(url, payload, fetcher = fetch) {
  const controller = new AbortController()
  const listeners = new Map()
  let closed = false
  const connection = {
    onmessage: null, onerror: null,
    addEventListener(name, callback) { listeners.set(name, callback) },
    close() { closed = true; controller.abort() }
  }
  const emit = (name, data) => {
    const event = { data }
    if (name === 'message') connection.onmessage?.(event)
    else listeners.get(name)?.(event)
  }
  Promise.resolve().then(async () => {
    const response = await fetcher(url, { method: 'POST', credentials: 'include', signal: controller.signal,
      headers: { 'Content-Type': 'application/json', 'X-Policy-Request': '1', Accept: 'text/event-stream' },
      body: JSON.stringify(payload) })
    if (!response.ok) {
      const detail = await response.json().catch(() => ({}))
      throw new Error(detail.message || '清单请求未完成')
    }
    if (!response.body || !response.headers.get('content-type')?.includes('text/event-stream')) throw new Error('服务未返回清单事件')
    const reader = response.body.getReader(), decoder = new TextDecoder()
    let buffer = ''
    try {
      while (!closed) {
        const { value, done } = await reader.read()
        buffer += done ? decoder.decode() : decoder.decode(value, { stream: true })
        if (buffer.length > 200_000) throw new Error('清单响应过长，请缩小办理范围')
        let boundary
        while ((boundary = /\r?\n\r?\n/.exec(buffer))) {
          const block = buffer.slice(0, boundary.index)
          buffer = buffer.slice(boundary.index + boundary[0].length)
          let name = 'message'
          const data = []
          for (const line of block.split(/\r?\n/)) {
            if (line.startsWith('event:')) name = line.slice(6).trim()
            if (line.startsWith('data:')) data.push(line.slice(5).replace(/^ /, ''))
          }
          if (data.length && !closed) emit(name, data.join('\n'))
        }
        if (done) { if (!closed) throw new Error('清单连接提前结束，可刷新检查草稿或重试'); break }
      }
    } finally { await reader.cancel().catch(() => {}); reader.releaseLock() }
  }).catch(error => { if (!closed) connection.onerror?.(error) })
  return connection
}
