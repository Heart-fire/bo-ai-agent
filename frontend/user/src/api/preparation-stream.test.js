import test from 'node:test'
import assert from 'node:assert/strict'
import { openPreparationStream } from './preparation-stream.js'

test('POST流可跨网络分片解析中文草稿并在完成后关闭', async () => {
  const text = 'event: phase\r\ndata: {"message":"正在整理"}\r\n\r\nevent: draft\ndata: {"id":"草稿甲"}\n\ndata: [DONE]\n\n'
  const bytes = new TextEncoder().encode(text)
  let sent
  const fakeFetch = async (url, options) => {
    sent = { url, options }
    return new Response(new ReadableStream({ start(controller) {
      for (let i = 0; i < bytes.length; i += 3) controller.enqueue(bytes.slice(i, i + 3))
      controller.close()
    } }), { headers: { 'content-type': 'text/event-stream' } })
  }
  await new Promise((resolve, reject) => {
    const events = []
    const connection = openPreparationStream('/api/test', { input: { applicant: '合成用户条件' } }, fakeFetch)
    connection.addEventListener('phase', event => events.push(JSON.parse(event.data).message))
    connection.addEventListener('draft', event => events.push(JSON.parse(event.data).id))
    connection.onerror = reject
    connection.onmessage = event => {
      assert.equal(event.data, '[DONE]'); connection.close()
      assert.deepEqual(events, ['正在整理', '草稿甲']); resolve()
    }
  })
  assert.equal(sent.options.method, 'POST')
  assert.equal(sent.options.credentials, 'include')
  assert.equal(sent.url.includes('合成用户条件'), false)
  assert.equal(JSON.parse(sent.options.body).input.applicant, '合成用户条件')
})

test('HTTP错误保留中文提示而不是当作成功事件', async () => {
  await new Promise((resolve, reject) => {
    const connection = openPreparationStream('/api/test', {}, async () => new Response(
      JSON.stringify({ message: '需要先打开个人准备空间' }), { status: 401, headers: { 'content-type': 'application/json' } }))
    connection.onmessage = () => reject(new Error('错误响应不应作为草稿'))
    connection.onerror = error => { assert.equal(error.message, '需要先打开个人准备空间'); resolve() }
  })
})

test('没有结束事件的断流提示重试', async () => {
  await new Promise((resolve, reject) => {
    const connection = openPreparationStream('/api/test', {}, async () => new Response(
      'event: phase\ndata: {"message":"进行中"}\n\n', { headers: { 'content-type': 'text/event-stream' } }))
    connection.onmessage = () => reject(new Error('不应生成完成事件'))
    connection.onerror = error => { assert.match(error.message, /提前结束/); resolve() }
  })
})
