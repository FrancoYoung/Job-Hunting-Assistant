import { computed, nextTick, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAccountSession, useJobJourney } from '@/modules/account'
import { getResume, type ResumeVersion } from '@/modules/resume'
import { ApiError } from '@/shared/api/http'
import { analyzeExperiences, deleteConversation, endCopilot, getConversation, sendCopilotMessage, startCopilot, type CopilotConversation } from '../api/copilot'
import { useWorkspace } from './useWorkspace'

export function useResumeChat() {
  const workspace = useWorkspace(), account = useAccountSession(), journey = useJobJourney(), route = useRoute(), router = useRouter()
  const current = ref<CopilotConversation | null>(null), version = ref<ResumeVersion | null>(null), resumeName = ref('')
  const message = ref(''), consent = ref(false), loading = ref(false), busy = ref(false), extraBusy = ref(false), error = ref(''), details = ref(false)
  const transcript = ref<HTMLElement>(), deleteConfirm = ref(false)
  const resumeId = computed(() => typeof route.query.resumeId === 'string' ? route.query.resumeId : '')
  const conversationId = computed(() => typeof route.query.conversationId === 'string' ? route.query.conversationId : '')
  const selected = computed(() => workspace.resumes.value.find(r => r.id === resumeId.value))
  const scope = computed(() => conversationId.value ? `conversation:${conversationId.value}` : `resume:${resumeId.value}`)
  const locked = computed(() => loading.value || busy.value || extraBusy.value || ['CHATTING', 'ENDING'].includes(current.value?.state || ''))
  const canSend = computed(() => !locked.value && (current.value ? current.value.state === 'OPEN' : !!version.value && consent.value) && workspace.info.value?.configured === true)
  const pending = workspace.pending
  let serial = 0, alive = true, lastScope = '', lastEpoch = account.epoch.value
  const valid = (run: number, epoch: number) => alive && serial === run && account.epoch.value === epoch
  async function scroll() { await nextTick(); transcript.value?.scrollTo({ top: transcript.value.scrollHeight, behavior: 'smooth' }) }
  function keepDraft() { if (account.epoch.value === lastEpoch && lastScope) workspace.drafts.set(lastScope, message.value) }
  async function load() {
    keepDraft()
    const run = ++serial, epoch = account.epoch.value; lastEpoch = epoch; lastScope = scope.value
    message.value = workspace.drafts.get(scope.value) || ''; consent.value = false; current.value = null; version.value = null; resumeName.value = ''
    loading.value = true; busy.value = false; extraBusy.value = false; error.value = ''; deleteConfirm.value = false
    try {
      if (conversationId.value) {
        const value = await getConversation(conversationId.value)
        if (!valid(run, epoch)) return
        if (resumeId.value && value.base.resumeId !== resumeId.value) throw new Error('会话不属于所选简历，请从侧栏重新选择。')
        current.value = value
        journey.conversation(value.id, value.base.resumeId, value.base.versionId, value.base.targetId)
      } else if (resumeId.value) {
        const value = await getResume(resumeId.value)
        if (!valid(run, epoch)) return
        const requested = typeof route.query.versionId === 'string' ? route.query.versionId : value.currentVersionId
        const saved = value.versions.find(v => v.id === requested)
        if (!saved) throw new Error('该简历版本已不可用，请返回工作台重新选择。')
        version.value = saved; resumeName.value = value.name
      }
      if (valid(run, epoch)) await scroll()
    } catch (e) { if (valid(run, epoch)) error.value = e instanceof Error ? e.message : '读取失败，请重试。' }
    finally { if (valid(run, epoch)) loading.value = false }
  }
  watch(() => [route.query.resumeId, route.query.conversationId, route.query.versionId, account.epoch.value], () => {
    if (account.epoch.value !== lastEpoch) pending.clear()
    void load()
  }, { immediate: true })
  async function send() {
    if (!canSend.value || !message.value.trim()) return
    const run = serial, epoch = account.epoch.value, text = message.value.trim(), base = version.value
    let conversation = current.value, created = false
    busy.value = true; error.value = ''
    try {
      if (!conversation) {
        if (!base || !consent.value) return
        conversation = await startCopilot({ resumeId: resumeId.value, versionId: base.id, externalProcessingConsent: true, localConfirmed: false })
        created = true
        workspace.drafts.set(`conversation:${conversation.id}`, text)
        if (!valid(run, epoch)) return
        current.value = conversation
      }
      const key = conversation.id
      if (pending.get(key)?.text !== text) pending.set(key, { id: crypto.randomUUID(), text })
      const request = pending.get(key)!
      const value = await sendCopilotMessage(key, request.id, text)
      pending.delete(key); workspace.drafts.delete(`conversation:${key}`)
      if (!valid(run, epoch)) return
      current.value = value; message.value = ''; workspace.drafts.delete(lastScope)
      await scroll()
    } catch (e) { if (valid(run, epoch)) error.value = e instanceof Error ? e.message : '消息发送失败，文本已保留。' }
    finally {
      if (valid(run, epoch)) {
        busy.value = false
        if (created && conversation) {
          workspace.drafts.set(`conversation:${conversation.id}`, message.value)
          const failure = error.value
          await router.replace({ path: '/ai-tools', query: { resumeId: conversation.base.resumeId, conversationId: conversation.id } })
          if (failure && account.epoch.value === epoch) error.value = failure
        }
      }
      if (alive && account.epoch.value === epoch) void workspace.refresh()
    }
  }
  async function act(kind: 'finish' | 'analyze' | 'refresh' | 'delete') {
    if (!current.value || busy.value || loading.value || extraBusy.value || locked.value && kind !== 'refresh') return
    const id = current.value.id, run = serial, epoch = account.epoch.value
    busy.value = true; error.value = ''
    try {
      if (kind === 'delete') {
        await deleteConversation(id)
        if (!valid(run, epoch)) return
        workspace.drafts.delete(`conversation:${id}`); pending.delete(id); message.value = ''
        await router.replace({ path: '/ai-tools', query: resumeId.value ? { resumeId: resumeId.value } : {} })
      } else {
        const value = kind === 'finish' ? await endCopilot(id) : kind === 'analyze' ? await analyzeExperiences(id) : await getConversation(id)
        if (!valid(run, epoch)) return
        current.value = value
        if (kind === 'finish') {
          const refreshed = await getConversation(id)
          if (!valid(run, epoch)) return
          current.value = refreshed
        }
        if (!valid(run, epoch)) return
        await scroll()
      }
      if (account.epoch.value === epoch) void workspace.refresh()
    } catch (e) {
      if (valid(run, epoch)) {
        error.value = e instanceof Error ? e.message : '操作失败，请重试。'
        if (e instanceof ApiError && e.status === 404) current.value = null
      }
    } finally { if (valid(run, epoch)) busy.value = false }
  }
  async function acceptSuggestion(value: CopilotConversation, fromConversationId: string) {
    if (current.value?.id !== fromConversationId) return
    if (current.value && value.base.resumeId !== current.value.base.resumeId) { error.value = '建议会话属于其他简历，未切换。'; return }
    const epoch = account.epoch.value
    await workspace.refresh()
    if (!alive || epoch !== account.epoch.value || current.value?.id !== fromConversationId) return
    await router.push({ path: '/ai-tools', query: { ...(value.source === 'MODULE_SNAPSHOT' ? { resumeId: value.base.resumeId } : {}), conversationId: value.id } })
  }
  function supplement(requirement: string, ids: string[]) { message.value = `针对“${requirement}”，请基于已确认经历 ${ids.join('、')} 补入当前简历遗漏的内容，保留单位和日期，不添加未经证实的技能或成果。` }
  onUnmounted(() => { keepDraft(); alive = false; serial++ })
  return { workspace, current, version, resumeId, selected, resumeName, message, consent, loading, busy, locked, canSend, error, details, extraBusy, transcript, deleteConfirm, send, act, supplement, acceptSuggestion, load }
}
