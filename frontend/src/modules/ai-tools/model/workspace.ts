import type { ResumeSummary } from '@/modules/resume'
import type { ConversationSummary } from '../api/copilot'
export interface ResumeGroup { id: string; name: string; available: boolean; conversations: ConversationSummary[] }
export function groupConversations(resumes: ResumeSummary[], conversations: ConversationSummary[], keyword = ''): ResumeGroup[] {
  const groups = new Map<string, ResumeGroup>(resumes.map(r => [r.id, { id: r.id, name: r.name, available: true, conversations: [] }]))
  for (const row of conversations) {
    const id = row.resumeId || '__independent__'
    if (!groups.has(id)) groups.set(id, { id, name: row.resumeId ? '历史简历（已不可用）' : '独立资料会话', available: false, conversations: [] })
    groups.get(id)!.conversations.push(row)
  }
  const needle = keyword.trim().toLocaleLowerCase()
  return [...groups.values()].map(group => ({ ...group, conversations: group.conversations
    .filter(c => !needle || group.name.toLocaleLowerCase().includes(needle) || c.title.toLocaleLowerCase().includes(needle))
    .sort((a, b) => b.createdAt.localeCompare(a.createdAt)) }))
    .filter(group => !needle || group.name.toLocaleLowerCase().includes(needle) || group.conversations.length > 0)
}
export const conversationStateLabel = (state: string) => ({ OPEN: '讨论中', CHATTING: '正在回复', ENDING: '生成中', END_FAILED: '可重试', ENDED: '已完成' }[state] || '待刷新')
