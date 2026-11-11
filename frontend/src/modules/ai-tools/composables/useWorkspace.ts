import { inject, onMounted, onUnmounted, provide, ref, watch, type InjectionKey } from 'vue'
import { useAccountSession } from '@/modules/account'
import { listResumes, type ResumeSummary } from '@/modules/resume'
import { listConversations, openCopilotSession, type ConversationSummary, type CopilotInfo } from '../api/copilot'

export function createWorkspace() {
  const account = useAccountSession(), resumes = ref<ResumeSummary[]>([]), conversations = ref<ConversationSummary[]>([])
  const info = ref<CopilotInfo | null>(null), loading = ref(false), error = ref(''), drafts = new Map<string, string>()
  const pending = new Map<string, { id: string; text: string }>()
  let serial = 0
  async function refresh() {
    const run = ++serial, epoch = account.epoch.value; loading.value = true; error.value = ''
    const results = await Promise.allSettled([listResumes(), listConversations(), openCopilotSession()])
    if (run !== serial || epoch !== account.epoch.value) return
    const [r, c, i] = results
    if (r.status === 'fulfilled') resumes.value = r.value
    if (c.status === 'fulfilled') conversations.value = c.value
    if (i.status === 'fulfilled') info.value = i.value
    error.value = results.filter(x => x.status === 'rejected').map(x => x.status === 'rejected' ? String(x.reason?.message || '服务暂不可用') : '').join('；')
    loading.value = false
  }
  watch(account.epoch, () => { serial++; resumes.value = []; conversations.value = []; info.value = null; error.value = ''; loading.value = false; drafts.clear(); pending.clear() })
  onMounted(() => { void refresh() })
  onUnmounted(() => { serial++; drafts.clear(); pending.clear() })
  return { resumes, conversations, info, loading, error, drafts, pending, refresh }
}
type Workspace = ReturnType<typeof createWorkspace>
const key: InjectionKey<Workspace> = Symbol('resume-ai-workspace')
export function provideWorkspace() { const workspace = createWorkspace(); provide(key, workspace); return workspace }
export function useWorkspace() { const value = inject(key); if (!value) throw new Error('AI workspace is unavailable'); return value }
