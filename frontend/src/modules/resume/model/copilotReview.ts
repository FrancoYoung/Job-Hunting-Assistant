import type { CopilotConversation, CopilotResult } from '@/modules/ai-tools'
import type { ResumeSnapshot } from '../api/types'

export function reviewForSnapshot(conversation: CopilotConversation, snapshot: ResumeSnapshot): CopilotResult {
  if (conversation.source !== 'MODULE_SNAPSHOT' || conversation.base.resumeId !== snapshot.resumeId ||
      conversation.base.versionId !== snapshot.versionId || conversation.base.revision !== snapshot.revision)
    throw new Error('这份优化建议对应的简历已变化，请基于当前保存版本重新优化。')
  if (conversation.state !== 'ENDED' || !conversation.result) throw new Error('本轮优化尚未生成候选，请返回 AI 优化完成讨论。')
  return conversation.result
}
