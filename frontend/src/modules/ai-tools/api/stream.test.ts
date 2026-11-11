import { describe, expect, it } from 'vitest'
import { consumeAgentStream } from './stream'
function response(text: string, size = 1) {
  const bytes = new TextEncoder().encode(text)
  return new Response(new ReadableStream({ start(controller) { for (let i = 0; i < bytes.length; i += size) controller.enqueue(bytes.slice(i, i + size)); controller.close() } }), { headers: { 'Content-Type': 'text/event-stream' } })
}
describe('真实 SSE 客户端协议', () => {
  it('跨 UTF-8 字节、CRLF 和事件边界读取增量与最终结果', async () => {
    const events: string[] = []
    const done = { id: 'c1', messages: [], base: { resumeId: 'r1' } }
    const value = await consumeAgentStream(response('event: delta\r\ndata: {"text":"你好🌱"}\r\n\r\nevent: done\r\ndata: ' + JSON.stringify(done) + '\r\n\r\n'), e => events.push(String(e.data.text || e.event)))
    expect(events).toEqual(['你好🌱', 'done']); expect(value.id).toBe('c1')
  })
  it('断流或服务端错误不能把临时文字视为成功', async () => {
    await expect(consumeAgentStream(response('event: delta\ndata: {"text":"临时回复"}\n\n'), () => {})).rejects.toThrow('连接在回复完成前断开')
    await expect(consumeAgentStream(response('event: error\ndata: {"status":503,"code":"AI_NOT_CONFIGURED","message":"尚未配置"}\n\n'), () => {})).rejects.toThrow('尚未配置')
  })
  it('无效 done 不能宣称会话已保存', async () => {
    await expect(consumeAgentStream(response('event: done\ndata: {"id":"c1"}\n\n'), () => {})).rejects.toThrow('不完整')
  })
})
