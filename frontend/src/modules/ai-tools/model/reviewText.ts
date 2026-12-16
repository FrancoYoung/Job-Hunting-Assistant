import type { CopilotConversation } from '../api/copilot'

export function reviewSectionTitle(conversation: CopilotConversation, id: string) {
  return conversation.result?.proposal.candidate?.sections.find(s => s.sectionId === id)?.title
    || conversation.base.sections.find(s => s.sectionId === id)?.title
}

/** Generated change summaries start with the exact section ID. Only replace a known ID prefix. */
export function reviewText(conversation: CopilotConversation, text: string) {
  const cleaned = text
    .replace(/目标岗位\s*[（(]\s*companyTarget\s*[)）]/gi, '目标岗位')
    .replace(/[（(]\s*companyTarget\s*[)）]/gi, '（目标公司与岗位）')
    .replace(/\bcompanyTarget\b/gi, '目标公司与岗位')
  const split = cleaned.search(/[：:]/)
  if (split <= 0) return cleaned
  const title = reviewSectionTitle(conversation, cleaned.slice(0, split).trim())
  return title ? title + ' · ' + cleaned.slice(split + 1).trim() : cleaned
}
