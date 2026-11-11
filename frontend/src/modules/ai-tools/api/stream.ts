import { ApiError, requestStream } from '@/shared/api/http'
import type { CopilotConversation } from './copilot'
export interface AgentEvent { event: string; data: Record<string, unknown> }
export async function consumeAgentStream(response: Response, callback: (event: AgentEvent) => void): Promise<CopilotConversation> {
  if (!response.body) throw new Error('流式连接不可用。')
  const reader = response.body.getReader(), decoder = new TextDecoder()
  let buffer = '', received = 0, result: CopilotConversation | null = null
  try {
    while (true) {
      const { done, value } = await reader.read()
      if (done) break
      received += value.byteLength; if (received > 2_000_000) throw new Error('流式响应过大，已停止接收。')
      buffer = (buffer + decoder.decode(value, { stream: true })).replace(/\r\n/g, '\n')
      let boundary: number
      while ((boundary = buffer.indexOf('\n\n')) >= 0) {
        const block = buffer.slice(0, boundary); buffer = buffer.slice(boundary + 2)
        const lines = block.split('\n'), event = lines.find(l => l.startsWith('event:'))?.slice(6).trim() || 'message'
        const data = lines.filter(l => l.startsWith('data:')).map(l => l.slice(5).trimStart()).join('\n')
        if (!data) continue
        const parsed = JSON.parse(data) as Record<string, unknown>
        if (!parsed || typeof parsed !== 'object') throw new Error('流式事件格式无效。')
        if (event === 'error') throw new ApiError(Number(parsed.status) || 502, String(parsed.code || 'AI_STREAM_FAILED'), String(parsed.message || '回复未完成，请重试。'))
        if (event === 'done') {
          if (typeof parsed.id !== 'string' || !Array.isArray(parsed.messages) || !parsed.base) throw new Error('会话结果不完整。')
          result = parsed as unknown as CopilotConversation
        }
        callback({ event, data: parsed })
      }
      if (buffer.length > 512_000) throw new Error('流式事件过大。')
      if (result) break
    }
    if (!result) throw new ApiError(0, 'STREAM_INTERRUPTED', '连接在回复完成前断开，未完成内容不计为已保存，请重试或刷新状态。')
    return result
  } finally { await reader.cancel().catch(() => {}); reader.releaseLock() }
}
export const streamCopilotMessage = (id: string, requestId: string, content: string, signal: AbortSignal, onEvent: (event: AgentEvent) => void) =>
  requestStream(`/api/ai-tools/copilot/conversations/${encodeURIComponent(id)}/messages/stream`, {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ requestId, content }), signal,
  }, response => consumeAgentStream(response, onEvent))
