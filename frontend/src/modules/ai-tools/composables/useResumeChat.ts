import { computed, nextTick, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAccountSession, useJobJourney } from '@/modules/account'
import { getResume, type ResumeVersion } from '@/modules/resume'
import { ApiError } from '@/shared/api/http'
import { analyzeExperiences, deleteConversation, endCopilot, getConversation, startCopilot, syncCopilotAnswers, type AnswerSubmission, type CopilotConversation } from '../api/copilot'
import { useWorkspace } from './useWorkspace'
import { streamCopilotMessage } from '../api/stream'

export const QUESTION_UNCERTAIN = '暂不确定，请先基于已有确认事实处理'

export function toggleQuestionOptionValues(selected: string[], option: string) {
  return selected.includes(option) ? selected.filter(value => value !== option) : [...selected, option]
}

export function composeQuestionAnswer(selected: string[], customAnswer: string | undefined) {
  return [...selected, customAnswer?.trim() || ''].filter(Boolean).join('；')
}

export function useResumeChat() {
  const workspace = useWorkspace(), account = useAccountSession(), journey = useJobJourney(), route = useRoute(), router = useRouter()
  const current = ref<CopilotConversation | null>(null), version = ref<ResumeVersion | null>(null), resumeName = ref('')
  const message = ref(''), consent = ref(false), autoSave = ref(false), shareContact = ref(false), factSyncConsent = ref(false), loading = ref(false), busy = ref(false), extraBusy = ref(false), error = ref(''), details = ref(false)
  const transcript = ref<HTMLElement>(), deleteConfirm = ref(false)
  const streamingText = ref(''), streamActive = ref(false), agentSteps = ref<{ step: string; message: string }[]>([]), questionAnswers = ref<Record<string, string>>({}), questionSelections = ref<Record<string, string[]>>({})
  let streamAbort: AbortController | null = null
  const resumeId = computed(() => typeof route.query.resumeId === 'string' ? route.query.resumeId : '')
  const conversationId = computed(() => typeof route.query.conversationId === 'string' ? route.query.conversationId : '')
  const targetId = computed(() => typeof route.query.targetId === 'string' ? route.query.targetId : '')
  const selected = computed(() => workspace.resumes.value.find(r => r.id === resumeId.value))
  const scope = computed(() => conversationId.value ? `conversation:${conversationId.value}` : `resume:${resumeId.value}`)
  const locked = computed(() => loading.value || busy.value || extraBusy.value || ['CHATTING', 'ENDING'].includes(current.value?.state || ''))
  const canSend = computed(() => !locked.value && (current.value ? current.value.state === 'OPEN' : !!version.value && consent.value) && workspace.info.value?.configured === true)
  const pending = workspace.pending
  const structuredAnswers = computed(() => {
    const version = /^resume-agent-\d{8}-v(\d+)$/.exec(workspace.info.value?.promptVersion || '')
    return Number(version?.[1]) >= 2
  })
  const canSyncFacts = computed(() => structuredAnswers.value && current.value?.source === 'MODULE_SNAPSHOT'
    && current.value.questions?.some(question => question.kind === 'FACT'))
  const pendingAnswers = computed(() => current.value && workspace.answerSubmissions.get(current.value.id))
  const questionSet = computed(() => JSON.stringify((current.value?.questions || []).map(q => [q.id, q.prompt, q.options, q.kind])))
  watch([() => current.value?.id, questionSet, () => current.value?.messages.length], () => {
    questionAnswers.value = {}; questionSelections.value = {}; factSyncConsent.value = false
  })
  function cardAnswer(id: string) { return composeQuestionAnswer(questionSelections.value[id] || [], questionAnswers.value[id]) }
  let serial = 0, alive = true, lastScope = '', lastEpoch = account.epoch.value
  const valid = (run: number, epoch: number) => alive && serial === run && account.epoch.value === epoch
  async function scroll(behavior: ScrollBehavior = 'smooth') {
    const ticket = serial
    await nextTick()
    if (alive && ticket === serial) transcript.value?.scrollTo({ top: transcript.value.scrollHeight, behavior })
  }
  function keepDraft() { if (account.epoch.value === lastEpoch && lastScope) workspace.drafts.set(lastScope, message.value) }
  async function load() {
    streamAbort?.abort(); streamAbort = null
    keepDraft()
    const run = ++serial, epoch = account.epoch.value; lastEpoch = epoch; lastScope = scope.value
    message.value = workspace.drafts.get(scope.value) || ''; consent.value = false; autoSave.value = false; shareContact.value = false; factSyncConsent.value = false; current.value = null; version.value = null; resumeName.value = ''
    loading.value = true; busy.value = false; extraBusy.value = false; error.value = ''; deleteConfirm.value = false
    streamingText.value = ''; streamActive.value = false; agentSteps.value = []; questionAnswers.value = {}; questionSelections.value = {}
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
      if (valid(run, epoch)) {
        // Mount the transcript before measuring it. While loading, it only contains the spinner.
        loading.value = false
        await scroll('instant')
      }
    } catch (e) { if (valid(run, epoch)) error.value = e instanceof Error ? e.message : '读取失败，请重试。' }
    finally { if (valid(run, epoch)) loading.value = false }
  }
  watch(() => [route.query.resumeId, route.query.conversationId, route.query.versionId, route.query.targetId, account.epoch.value], () => {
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
        conversation = await startCopilot({
          resumeId: resumeId.value,
          versionId: base.id,
          externalProcessingConsent: consent.value,
          localConfirmed: false,
          allowAutonomousChanges: autoSave.value,
          shareResumeContact: shareContact.value,
          expectedResumeRevision: base.snapshot.revision,
          ...(targetId.value ? { targetId: targetId.value } : {}),
        })
        if (!valid(run, epoch)) return
        created = true
        workspace.drafts.set(`conversation:${conversation.id}`, text)
        current.value = conversation
      }
      const key = conversation.id
      if (pending.get(key)?.text !== text) pending.set(key, { id: crypto.randomUUID(), text })
      const request = pending.get(key)!
      const controller = new AbortController(); streamAbort = controller; streamActive.value = true; streamingText.value = ''; agentSteps.value = []
      const value = await streamCopilotMessage(key, request.id, text, controller.signal, event => {
        if (!valid(run, epoch)) return
        if (event.event === 'delta' && typeof event.data.text === 'string') { streamingText.value += event.data.text; void scroll() }
        if (event.event === 'status' && typeof event.data.step === 'string' && typeof event.data.message === 'string') agentSteps.value.push({ step: event.data.step, message: event.data.message })
      })
      if (value.id !== key || value.base.resumeId !== conversation.base.resumeId) throw new ApiError(502, 'INVALID_RESPONSE', '流式结果不属于当前简历会话，已停止显示。')
      agentSteps.value = agentSteps.value.map(step => ({ ...step, message: step.step === 'read' ? '简历与确认经历已读取' : step.step === 'edit'
        ? value.result ? '修改需求分析已完成' : '候选生成未完成，可重试'
        : step.step === 'check' ? value.result?.status === 'READY' ? '修改内容已通过本轮一致性核对' : value.result ? '一致性核对发现冲突，请先处理' : '核对未完成，可重试' : step.message }))
      pending.delete(key); workspace.drafts.delete(`conversation:${key}`)
      if (!valid(run, epoch)) return
      current.value = value; message.value = ''; workspace.drafts.delete(lastScope)
      await scroll()
    } catch (e) { if (valid(run, epoch)) {
      error.value = e instanceof Error && e.name === 'AbortError' ? '已停止接收，未完成回复不计为已保存。原文保留，可重试或刷新状态。' : e instanceof Error ? e.message : '消息发送失败，文本已保留。'
      agentSteps.value = agentSteps.value.map(step => ({ ...step, message: step.step === 'read' ? '简历与确认经历已读取' : '本轮处理已中止，尚未确认完成' }))
    } }
    finally {
      if (valid(run, epoch)) {
        busy.value = false
        streamingText.value = ''; streamActive.value = false; streamAbort = null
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
    if (kind === 'finish' && current.value.questions?.length) { error.value = '请先回答本轮澄清问题。'; return }
    const id = current.value.id, run = serial, epoch = account.epoch.value
    busy.value = true; error.value = ''
    try {
      if (kind === 'delete') {
        await deleteConversation(id)
        if (!valid(run, epoch)) return
        workspace.drafts.delete(`conversation:${id}`); pending.delete(id); workspace.answerSubmissions.delete(id); message.value = ''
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
  function toggleQuestionOption(questionId: string, option: string) {
    const selected = questionSelections.value[questionId] || []
    questionSelections.value = { ...questionSelections.value, [questionId]: toggleQuestionOptionValues(selected, option) }
    if (questionAnswers.value[questionId] === QUESTION_UNCERTAIN) questionAnswers.value = { ...questionAnswers.value, [questionId]: '' }
  }
  function chooseQuestionUncertain(questionId: string) {
    questionSelections.value = { ...questionSelections.value, [questionId]: [] }
    questionAnswers.value = { ...questionAnswers.value, [questionId]: QUESTION_UNCERTAIN }
  }
  function clearQuestionUncertain(questionId: string) {
    if (questionAnswers.value[questionId] === QUESTION_UNCERTAIN) questionAnswers.value = { ...questionAnswers.value, [questionId]: '' }
  }
  async function submitAnswers() {
    const conversation = current.value
    if (!conversation || !canSend.value) return
    let submission = workspace.answerSubmissions.get(conversation.id)
    if (!submission) {
      const questions = conversation.questions || []
      const answers = questions.map(q => ({
        id: q.id, question: q.prompt,
        answer: cardAnswer(q.id),
      }))
      if (!questions.length || answers.some(a => !a.answer)) { error.value = '请逐项回答，也可以选择“暂不确定”。'; return }
      const longAnswer = answers.findIndex(a => a.answer.length > 400)
      if (longAnswer >= 0) {
        error.value = `第 ${longAnswer + 1} 题的选项和文字合计 ${answers[longAnswer]!.answer.length} 字，请缩短至 400 字以内。`
        return
      }
      if (!structuredAnswers.value) {
        message.value = '针对你刚才的问题，我的回答是：\n' + answers.map(a => `${a.question.slice(0, 160)}\n答：${a.answer}`).join('\n\n')
        await send()
        return
      }
      const allowProfileSync = Boolean(canSyncFacts.value && factSyncConsent.value && questions.some((q, i) =>
        q.kind === 'FACT' && answers[i]!.answer !== QUESTION_UNCERTAIN))
      submission = { requestId: crypto.randomUUID(), answers, allowProfileSync }
      workspace.answerSubmissions.set(conversation.id, submission)
    }
    await continueAnswers(conversation.id, submission)
  }
  async function continueAnswers(id: string, submission: AnswerSubmission) {
    const run = serial, epoch = account.epoch.value
    busy.value = true; error.value = ''
    try {
      const value = await syncCopilotAnswers(id, submission)
      if (!valid(run, epoch)) return
      if (value.id !== id || value.base.resumeId !== current.value?.base.resumeId) throw new Error('返回的问答不属于当前会话，请重新读取。')
      current.value = value
      workspace.answerSubmissions.delete(id)
      if (value.state !== 'OPEN' || value.questions?.length || value.messages.at(-1)?.role === 'assistant') return
      message.value = '请基于刚才的问题和回答，继续处理本轮简历需求。'
      pending.set(id, { id: `continue-${submission.requestId}`, text: message.value })
      busy.value = false
      await send()
    } catch (e) {
      if (!valid(run, epoch)) return
      if (e instanceof ApiError && e.status >= 400 && e.status < 500 && e.status !== 408) workspace.answerSubmissions.delete(id)
      error.value = e instanceof Error ? e.message : '回答提交未确认，请重试。'
    } finally { if (valid(run, epoch)) busy.value = false }
  }
  onUnmounted(() => { keepDraft(); alive = false; serial++; streamAbort?.abort() })
  return { workspace, current, version, resumeId, targetId, selected, resumeName, message, consent, autoSave, shareContact, loading, busy, locked, canSend, error, details, extraBusy, transcript, deleteConfirm, send, act, supplement, acceptSuggestion, load,
    streamingText, streamActive, agentSteps, questionAnswers, questionSelections, canSyncFacts, factSyncConsent, pendingAnswers, cardAnswer, toggleQuestionOption, chooseQuestionUncertain, clearQuestionUncertain, submitAnswers, stop: () => streamAbort?.abort() }
}
