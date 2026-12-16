<script setup lang="ts">
import { reviewSectionTitle, reviewText } from '../model/reviewText'
import { computed, onMounted, onUnmounted, ref, nextTick, watch } from 'vue'
import { useAccountSession, useJobJourney } from '@/modules/account'
import { JobsTargetPicker, type JobTargetDetails } from '@/modules/jobs'
import { listResumes, getResume, type ResumeSummary } from '@/modules/resume'
import { useRoute } from 'vue-router'
import ResumeScorePanel from './ResumeScorePanel.vue'
import { ApiError } from '@/shared/api/http'
import { openCopilotSession, startCopilot, getConversation, listConversations, sendCopilotMessage, endCopilot, deleteConversation,
  analyzeExperiences, type CopilotInfo, type CopilotConversation, type CopilotStart, type CopilotResult, type ConversationSummary } from '../api/copilot'
const props = defineProps<{ resumeId?: string; versionId?: string }>()
const emit = defineEmits<{ proposal: [value: CopilotResult] }>()
const route = useRoute()
const info = ref<CopilotInfo | null>(null), current = ref<CopilotConversation | null>(null)
const history = ref<ConversationSummary[]>([])
const busy = ref(false), error = ref(''), message = ref('')
const scoringRequests = ref(0), discussion = ref<HTMLElement | null>(null)
const source = ref<'local' | 'module'>('module')
const resumeId = ref(props.resumeId ?? (typeof route.query.resumeId === 'string' ? route.query.resumeId : '')), versionId = ref(props.versionId ?? (typeof route.query.versionId === 'string' ? route.query.versionId : ''))
const title = ref('项目经历'), content = ref(''), facts = ref('')
const confirmed = ref(false), consent = ref(false), autoSave = ref(false), shareContact = ref(false), resumeRevision = ref('')
watch([source, resumeId, versionId, resumeRevision, () => current.value?.id], () => {
  consent.value = false; autoSave.value = false; shareContact.value = false
})
const storageKey = 'ai-tools.copilot.conversation'
const account = useAccountSession()
const journey = useJobJourney()
watch(current, value => { if (value?.source === 'MODULE_SNAPSHOT') journey.conversation(value.id, value.base.resumeId, value.base.versionId, value.base.targetId) })
const resumes = ref<ResumeSummary[]>([]), targetId = ref(''), savedTargetId = ref('')
const chosenTarget = ref<JobTargetDetails | null>(null)
const targetNeedsSave = computed(() => source.value === 'module' && targetId.value !== savedTargetId.value)
watch(account.epoch, () => {
  current.value = null; message.value = ''; content.value = ''; facts.value = ''; consent.value = false; confirmed.value = false; autoSave.value = false; shareContact.value = false
  pendingMessage = null; error.value = ''; sessionStorage.removeItem(storageKey)
  history.value = []; resumeRevision.value = ''; resumeId.value = ''; versionId.value = ''
  resumes.value = []; targetId.value = ''; savedTargetId.value = ''; chosenTarget.value = null
})
let pendingMessage: { id: string; text: string } | null = null
const processing = computed(() => busy.value || scoringRequests.value > 0 || ['CHATTING', 'ENDING'].includes(current.value?.state ?? ''))
const canSend = computed(() => current.value?.state === 'OPEN' && !processing.value)
const result = computed(() => current.value?.result)
const adopted = computed(() => current.value?.adoption?.status === 'ADOPTED')
const autoProcessing = computed(() => current.value?.adoption?.status === 'NOT_ADOPTED' &&
  ['PENDING', 'RUNNING', 'DONE'].includes(current.value.autoAdoption?.state || ''))
const manualReview = computed(() => current.value?.adoption?.status === 'NOT_ADOPTED' && !autoProcessing.value)
const statusLabel = computed(() => ({ OPEN: '讨论中', CHATTING: '正在回复', ENDING: '正在提取需求与校验', END_FAILED: '生成失败，可重试', ENDED: '建议已生成' })[current.value?.state ?? 'OPEN'])
async function run(action: () => Promise<void>) {
  busy.value = true; error.value = ''
  try { await action() } catch (e) {
    error.value = e instanceof Error ? e.message : '请求失败，请重试。'
    if (e instanceof ApiError && e.status === 404) { current.value = null; sessionStorage.removeItem(storageKey) }
  } finally { busy.value = false }
}
async function restore() {
  await run(async () => {
    info.value = await openCopilotSession()
    history.value = await listConversations()
    resumes.value = await listResumes()
    const id = current.value?.id ?? (typeof route.query.conversationId === 'string' ? route.query.conversationId : sessionStorage.getItem(storageKey))
    if (id) {
      const value = await getConversation(id)
      if (!resumeId.value || (value.base.resumeId === resumeId.value && (!versionId.value || value.base.versionId === versionId.value))) current.value = value
    }
    if (resumeId.value) await readResumeTarget()
  })
}
onMounted(() => { void restore(); window.addEventListener('focus', refreshAdoption); document.addEventListener('visibilitychange', refreshAdoption) })
onUnmounted(() => { window.removeEventListener('focus', refreshAdoption); document.removeEventListener('visibilitychange', refreshAdoption) })
let refreshingAdoption = false
async function refreshAdoption() {
  if (document.visibilityState === 'hidden' || busy.value || refreshingAdoption || !current.value?.result || current.value.source !== 'MODULE_SNAPSHOT') return
  const id = current.value.id, epoch = account.epoch.value
  refreshingAdoption = true
  try {
    const value = await getConversation(id)
    if (account.epoch.value === epoch && current.value?.id === id) current.value = value
  } catch {
    if (account.epoch.value === epoch && current.value?.id === id) current.value.adoption = {
      status: 'UNAVAILABLE', resumeId: current.value.base.resumeId, versionId: null, versionNumber: 0, label: null, savedAt: null, currentVersion: false,
    }
  } finally { refreshingAdoption = false }
}
async function selectConversation(id: string) {
  await run(async () => {
    current.value = await getConversation(id); pendingMessage = null; message.value = ''
    sessionStorage.setItem(storageKey, id)
  })
}
function newConversation() {
  consent.value = false; autoSave.value = false; shareContact.value = false
  current.value = null; pendingMessage = null; message.value = ''; error.value = ''
  sessionStorage.removeItem(storageKey)
}
async function readResumeTarget() {
  if (!resumeId.value) { savedTargetId.value = ''; return }
  const value = await getResume(resumeId.value)
  const version = value.versions.find(v => v.id === (props.versionId ?? (typeof route.query.versionId === 'string' && route.query.resumeId === resumeId.value ? route.query.versionId : value.currentVersionId)))
  if (!version) throw new Error('所选简历版本已不可用，请返回工作台重新选择。')
  versionId.value = version.id; resumeRevision.value = version.snapshot.revision; savedTargetId.value = version.snapshot.targetId
  targetId.value = typeof route.query.targetId === 'string' ? route.query.targetId : savedTargetId.value
}
async function chooseResume() { await run(readResumeTarget) }
function chooseTarget(value: JobTargetDetails | null) { chosenTarget.value = value; targetId.value = value?.target.targetId ?? '' }
async function start() {
  await run(async () => {
    if (targetNeedsSave.value) throw new Error('请先在简历工作台保存所选公司岗位，再开启优化。')
    const input: CopilotStart = { localConfirmed: confirmed.value, externalProcessingConsent: consent.value, allowAutonomousChanges: source.value === 'module' && autoSave.value, ...(targetId.value ? { targetId: targetId.value } : {}) }
    if (source.value === 'module') {
      input.resumeId = resumeId.value.trim(); input.versionId = versionId.value.trim()
      input.shareResumeContact = shareContact.value
      input.expectedResumeRevision = resumeRevision.value || undefined
    }
    else {
      const rows = facts.value.split('\n').map(value => value.trim()).filter(Boolean)
      if (!content.value.trim() || !title.value.trim() || !rows.length || !confirmed.value) throw new Error('请填写当前简历、事实资料并确认已核对。')
      const revision = crypto.randomUUID()
      const factIds = rows.map((_, i) => `f${i + 1}`)
      input.localFacts = { profileId: 'local-input', revision, facts: rows.map((originalText, i) => ({ factId: factIds[i]!, module: 'local', originalText, confirmed: true })) }
      input.localResume = { resumeId: `local-${crypto.randomUUID()}`, versionId: `local-${crypto.randomUUID()}`, revision,
        language: 'zh-CN', targetId: '', targetRevision: '', profileRevision: revision,
        sections: [{ sectionId: 's1', title: title.value.trim(), content: content.value.trim(), factIds }] }
    }
    if (!consent.value) throw new Error('请先确认允许发送本轮资料至 DeepSeek。')
    current.value = await startCopilot(input)
    sessionStorage.setItem(storageKey, current.value.id)
    history.value = await listConversations()
  })
}
async function send() {
  if (!current.value || !message.value.trim() || !canSend.value) return
  if (!pendingMessage || pendingMessage.text !== message.value.trim()) pendingMessage = { id: crypto.randomUUID(), text: message.value.trim() }
  const pending = pendingMessage
  await run(async () => {
    current.value = await sendCopilotMessage(current.value!.id, pending.id, pending.text)
    pendingMessage = null; message.value = ''
  })
}
async function end() {
  if (!current.value) return
  await run(async () => {
    current.value = await endCopilot(current.value!.id)
    if (current.value.source === 'MODULE_SNAPSHOT') current.value = await getConversation(current.value.id)
    history.value = await listConversations()
  })
}
async function analyze() { if (!current.value) return; await run(async () => { current.value = await analyzeExperiences(current.value!.id) }) }
function supplement(requirement: string, factIds: string[]) {
  message.value = `针对岗位要求“${requirement}”，请从已确认经历 ${factIds.join('、')} 中补入当前简历遗漏的真实经历，保留单位和日期，不添加未经证实的技能或成果。`
  void nextTick(() => discussion.value?.scrollIntoView({ behavior: 'smooth', block: 'start' }))
}
watch(() => (manualReview.value || current.value?.source === 'LOCAL_USER_SUPPLIED')
  ? current.value?.result?.proposal.taskId : null, taskId => {
  if (taskId && current.value?.result) emit('proposal', current.value.result)
})
async function clear() {
  if (!current.value) return
  await run(async () => {
    await deleteConversation(current.value!.id); current.value = null; pendingMessage = null
    sessionStorage.removeItem(storageKey); message.value = ''
    history.value = await listConversations()
  })
}
async function acceptSuggestion(conversation: CopilotConversation) {
  current.value = conversation; message.value = ''; pendingMessage = null; error.value = ''
  sessionStorage.setItem(storageKey, conversation.id)
  history.value = await listConversations()
  await nextTick(); discussion.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}
function example() {
  title.value = '课程项目（虚构联调样例）'; content.value = '在课程项目中负责前端页面开发和接口联调。'
  facts.value = '在课程项目中负责前端页面开发。\n参与课程项目的接口联调。'
  confirmed.value = false
}
function download() {
  if (!result.value || result.value.status !== 'READY' || !result.value.proposal.candidate) return
  const url = URL.createObjectURL(new Blob([JSON.stringify(result.value, null, 2)], { type: 'application/json' }))
  const a = document.createElement('a'); a.href = url; a.download = `resume-proposal-${result.value.proposal.taskId}.json`; a.click(); URL.revokeObjectURL(url)
}
</script>

<template>
  <section class="copilot">
    <header><div><p class="eyebrow">AI 简历优化</p><h2>让真实经历，对应目标岗位</h2><p class="muted">选择简历与岗位，讨论修改方向，审核建议后保存新版本。</p></div></header>
    <nav class="optimization-steps" aria-label="AI 优化步骤"><span><b>1</b> 选择简历与岗位</span><i aria-hidden="true">→</i><span><b>2</b> 讨论并生成建议</span><i aria-hidden="true">→</i><span><b>3</b> 审核后保存新版本</span></nav>
    <details class="storage-details"><summary>记录保存与资料使用说明</summary><p class="muted"><template v-if="info?.storageMode === 'MYSQL'">对话与候选保留 {{ info.retentionDays }} 天，可从历史记录继续查看。</template><template v-else-if="info">当前为内存联调存储，记录保留 2 小时，重启后失效。</template><template v-else>正在确认记录保存方式。</template><template v-if="current?.allowAutonomousChanges">本轮已授权自动采纳通过事实核对的候选，原简历版本会保留。</template><template v-else>优化建议需由你在简历工作台审核后保存。</template></p></details>
    <p v-if="info && !info.configured" class="notice warning">DeepSeek API 密钥尚未配置。可以准备资料、开启会话；发送消息和生成候选会明确提示未配置。</p>
    <p v-else-if="info" class="provider">模型：{{ info.model }} · 服务端调用 DeepSeek</p>
    <p v-if="error" role="alert" class="error">{{ error }}</p>
    <details class="history">
      <summary>历史记录（{{ history.length }}）</summary>
      <div class="actions"><button class="secondary" :disabled="processing" @click="restore">刷新历史记录</button><button class="secondary" :disabled="processing" @click="newConversation">新建会话</button></div>
      <p v-if="!history.length" class="muted">当前账号暂无未过期的记录。</p>
      <ul><li v-for="item in history" :key="item.id"><button class="secondary" :disabled="processing" @click="selectConversation(item.id)">{{ item.title }} · {{ new Date(item.createdAt).toLocaleString('zh-CN') }} · {{ ({ ENDED: '已结束', END_FAILED: '可重试', OPEN: '讨论中', CHATTING: '正在回复', ENDING: '正在生成候选' } as Record<string, string>)[item.state] ?? item.state }}{{ current?.id === item.id ? '（当前）' : '' }}</button></li></ul>
    </details>
    <div v-if="!current" class="setup">
      <h3>1. 选择要优化的简历</h3>
      <label v-if="!props.resumeId">资料来源<select v-model="source" :disabled="busy"><option value="module">选择已保存简历</option><option value="local">手动提供本地资料</option></select></label>
      <template v-if="source === 'local'">
        <p class="muted">手动资料仅用于独立段落润色，结果可下载。要更新账号简历，请先将真实经历保存到经历库。</p>
        <label>段落标题<input v-model="title" maxlength="100" :disabled="busy"></label>
        <label>当前简历内容<textarea v-model="content" rows="5" maxlength="6000" :disabled="busy" placeholder="粘贴需要优化的当前简历段落"></textarea></label>
        <label>事实依据（每行一条）<textarea v-model="facts" rows="5" maxlength="20000" :disabled="busy" placeholder="仅填写你能确认的技能、职责、时间和成果，不补造数字"></textarea></label>
        <label class="check"><input v-model="confirmed" type="checkbox" :disabled="busy">我已核对上述本地事实资料</label>
        <details><summary>查看填写示例</summary><button type="button" class="secondary" :disabled="busy" @click="example">填入虚构示例（需自行替换）</button></details>
      </template>
      <template v-else>
        <p class="muted">从账号读取所选简历和确认经历。</p>
        <label v-if="!props.resumeId">选择简历<select v-model="resumeId" :disabled="busy" @change="chooseResume"><option value="">请选择一份简历</option><option v-for="item in resumes" :key="item.id" :value="item.id">{{ item.name }}</option></select></label>
        <p v-if="!props.resumeId && !resumes.length" class="muted">还没有已保存简历。<RouterLink to="/resumes?new=1">从经历库创建 →</RouterLink></p>
      </template>
      <JobsTargetPicker :target-id="targetId" :disabled="busy" @select="chooseTarget" />
      <p v-if="targetNeedsSave" class="notice">所选目标与当前简历不同。<RouterLink :to="{ path: '/resumes/editor', query: { id: resumeId, targetId } }">先在工作台保存此目标 →</RouterLink></p>
      <p v-else-if="!targetId" class="muted">未指定目标时可进行通用润色；定向经历分析需要选择具体岗位或核对后的 JD。</p>
      <label class="check"><input v-model="consent" type="checkbox" :disabled="busy">允许将简历正文、事实资料、岗位和消息发送至 DeepSeek 处理</label>
      <label v-if="source === 'module'" class="check"><input v-model="shareContact" type="checkbox" :disabled="busy">本轮问答附带简历抬头的姓名、电话、邮箱和城市</label>
      <label v-if="source === 'module'" class="check"><input v-model="autoSave" type="checkbox" :disabled="busy">允许自动采纳通过核对的修改，保存为新版本</label>
      <p v-if="source === 'module' && !autoSave" class="muted">本轮生成候选后，由你逐项选择并确认保存。</p>
      <button class="primary" :disabled="busy || !consent || targetNeedsSave || (source === 'local' ? !confirmed : !resumeId)" @click="start">{{ busy ? '正在开启…' : '开启定向优化' }}</button>
    </div>
    <template v-else>
      <div class="session-bar"><span>{{ statusLabel }} · {{ current.source === 'LOCAL_USER_SUPPLIED' ? '手动核对资料' : '账号资料快照' }}</span><div><button class="secondary" :disabled="busy" @click="restore">刷新状态</button><button class="secondary" :disabled="processing" @click="clear">删除本轮记录</button></div></div>
      <details><summary>本轮基准简历 · {{ current.base.revision }}</summary><article v-for="section in current.base.sections" :key="section.sectionId"><h4>{{ section.title }}</h4><p class="text">{{ section.content }}</p></article></details>
      <section v-if="current.target" class="target-analysis"><p class="eyebrow">目标公司与岗位</p><h3>{{ current.target.company || '公司未说明' }} · {{ current.target.target.title }}</h3><p class="muted">按当前岗位要求分析已确认经历，不推断公司隐藏偏好。</p><button class="primary" :disabled="processing || current.state !== 'OPEN'" @click="analyze">{{ current.analysis ? '查看经历分析' : '分析可补充的经历' }}</button>
        <article v-for="(gap, index) in current.analysis?.gaps" :key="index" class="gap"><span :class="['gap-status', gap.status]">{{ { COVERED: '简历已覆盖', AVAILABLE: '经历库可补入', MISSING: '需要补充事实' }[gap.status] }}</span><h4>{{ gap.requirement }}</h4><p>{{ gap.reason }}</p><p v-if="gap.question">{{ gap.question }}</p><button v-if="gap.status === 'AVAILABLE'" class="secondary" :disabled="!canSend" @click="supplement(gap.requirement, gap.factIds)">带入讨论，生成补入候选</button><RouterLink v-if="gap.status === 'MISSING'" to="/profile">去经历库补充并确认 →</RouterLink></article>
      </section>
      <ResumeScorePanel :key="current.id" :conversation="current" :configured="info?.configured" :disabled="busy || ['CHATTING', 'ENDING'].includes(current.state)" @busy="scoringRequests = Math.max(0, scoringRequests + ($event ? 1 : -1))" @optimize="acceptSuggestion" />
      <h3 ref="discussion">2. 讨论修改方向</h3>
      <p v-if="current.scoreOrigin" class="notice">已带入评分建议（{{ current.scoreOrigin.sectionId }}）。下面第一条消息是你选中的优化需求；可以继续讨论，也可结束生成候选，仍会进行事实校验。</p>
      <div class="messages" aria-live="polite">
        <p v-if="!current.messages.length" class="muted">例如：让项目描述更简洁，突出已有职责，不添加技术栈或成果数字。</p>
        <article v-for="(turn, index) in current.messages" :key="index" :class="['turn', turn.role]"><strong>{{ turn.role === 'user' ? '你' : 'DeepSeek' }}</strong><p class="text">{{ turn.content }}</p></article>
      </div>
      <form @submit.prevent="send"><label>本轮消息<textarea v-model="message" rows="3" maxlength="2000" :disabled="!canSend" placeholder="描述你的修改需求；新增事实请先去经历库确认"></textarea></label><div class="actions"><button class="primary" :disabled="!canSend || !message.trim()">{{ busy ? '处理中…' : '发送消息' }}</button><button type="button" class="secondary" :disabled="processing || !!current.questions?.length || !current.messages.length || !['OPEN', 'END_FAILED'].includes(current.state)" @click="end">{{ current.state === 'END_FAILED' ? '重试生成候选' : '生成修改建议' }}</button></div></form>
      <p v-if="current.errorMessage" class="error">{{ current.errorMessage }}</p>
      <section v-if="result" class="result">
        <h3>3. {{ result.status === 'READY' ? '候选已通过本轮一致性检查' : '候选被拦截，请先解决冲突' }}</h3>
        <p>本轮需求</p><ul><li v-for="item in result.requirements" :key="item">{{ item }}</li></ul>
        <p>修改清单</p><ul><li v-for="item in result.proposal.changes" :key="item">{{ reviewText(current, item) }}</li></ul>
        <ul class="checks"><li v-for="check in result.checks" :key="check.sectionId">{{ reviewSectionTitle(current, check.sectionId) || '相关经历' }} · {{ check.status === 'SUPPORTED' ? '一致' : '未通过' }}：{{ check.reason }}<small>已核对 {{ check.factIds.length }} 条事实</small><blockquote v-for="(evidence, index) in check.evidence" :key="index">“{{ evidence.quote }}”</blockquote></li></ul>
        <ul v-if="result.proposal.conflicts.length" class="error"><li v-for="item in result.proposal.conflicts" :key="item">{{ reviewText(current, item) }}</li></ul>
        <div v-if="result.proposal.candidate" class="comparisons"><article v-for="section in result.proposal.candidate.sections" :key="section.sectionId"><h4>{{ section.title }}</h4><div class="comparison"><div><strong>修改前</strong><p class="text">{{ current.base.sections.find(item => item.sectionId === section.sectionId)?.content }}</p></div><div><strong>候选内容</strong><p class="text">{{ section.content }}</p></div></div></article></div>
        <p v-if="adopted" class="notice" role="status">已采纳所选修改并保存为正式简历 · 版本 {{ current.adoption!.versionNumber }}（{{ current.adoption!.label }}）。{{ current.adoption!.currentVersion ? '这是当前版本。' : '此采纳记录已保留在历史版本中。' }}<RouterLink v-if="current.adoption?.versionId" :to="{ path: '/resumes/versions', query: { id: current.base.resumeId, versionId: current.adoption.versionId } }">查看已保存版本 →</RouterLink></p>
        <RouterLink v-else-if="result.status === 'READY' && current.source === 'MODULE_SNAPSHOT' && manualReview && !props.resumeId" :to="{ path: '/resumes/editor', query: { id: current.base.resumeId, conversationId: current.id } }">前往工作台审核并保存 →</RouterLink>
        <button v-if="result.status === 'READY' && current.source === 'LOCAL_USER_SUPPLIED'" class="secondary" @click="download">下载手动资料候选 JSON</button>
        <p class="muted">任务 {{ result.proposal.taskId }} · 基准版本 {{ result.proposal.baseVersionId }}。<template v-if="autoProcessing">正在确认服务器上的采纳结果。</template><template v-else-if="current.source === 'LOCAL_USER_SUPPLIED' || manualReview">尚未保存为正式简历。</template><template v-else-if="!adopted">暂时无法确认采纳状态，请刷新状态或前往工作台查看。</template>一致性校验不能证明现实经历真实发生。</p>
        <button v-if="current.source === 'MODULE_SNAPSHOT'" class="secondary" :disabled="processing" @click="refreshAdoption">刷新采纳状态</button>
      </section>
    </template>
  </section>
</template>

<style scoped>
.copilot { max-width: 1000px; margin: 24px auto; padding: 28px; border: 1px solid #dbe6df; border-radius: 20px; background: #fff; color: #213f32; }
.optimization-steps{display:flex;align-items:center;justify-content:space-between;gap:12px;background:#f0f5ec;border:1px solid #e0e9db;border-radius:10px;padding:18px;margin:22px 0;color:#65805a;font-size:12px}.optimization-steps span{display:flex;align-items:center;gap:8px}.optimization-steps b{display:grid;place-items:center;background:#dce9d4;border-radius:50%;width:24px;height:24px;font-size:11px}.optimization-steps i{font-style:normal;color:#a6b69c}.storage-details{font-size:11px;color:#8a9783}.copilot header>div>p.muted{margin-bottom:0}.setup{border:1px solid #e0e8db;padding:0 24px 24px;border-radius:12px;margin-top:24px}@media(max-width:640px){.optimization-steps{align-items:flex-start;flex-direction:column;gap:12px}.optimization-steps i{display:none}.setup{padding:0 16px 18px}.copilot{margin:0!important}}
.target-analysis{border:1px solid #dbe6df;padding:18px;border-radius:12px;background:#f8fbf8;margin:20px 0}.target-analysis h3{margin:6px 0}.gap{border-top:1px solid #dce6df;padding:18px 0;font-size:13px;line-height:1.8}.gap h4{margin:8px 0}.gap-status{display:inline-block;border-radius:4px;padding:3px 8px;font-size:11px;background:#e8f2eb;color:#3b7350}.gap-status.MISSING{background:#fff0d6;color:#8a6a35}.gap-status.AVAILABLE{background:#e7f0fa;color:#426b95}
header, .session-bar, .actions { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.eyebrow { font-size: 11px; letter-spacing: 1.8px; color: #597d6a; } h2 { margin: 6px 0 12px; font-size: 26px; } h3 { margin-top: 28px; } h4 { margin-bottom: 8px; }
.notice { background: #f0f6f2; padding: 14px; border-radius: 10px; font-size: 14px; line-height: 1.7; }.warning { background: #fff6e4; color: #795a20; }.muted, small, .provider { color: #66786e; font-size: 13px; line-height: 1.7; }
label { display: block; margin: 15px 0; font-size: 14px; }input:not([type=checkbox]), textarea, select { box-sizing: border-box; display: block; width: 100%; margin-top: 8px; border: 1px solid #cbd9d0; border-radius: 8px; padding: 11px; font: inherit; color: #243d30; background: #fff; }textarea { resize: vertical; line-height: 1.7; }.check { display: flex; align-items: flex-start; gap: 8px; line-height: 1.7; }.check input { margin-top: 5px; }
button { padding: 10px 16px; border-radius: 8px; cursor: pointer; font: inherit; font-size: 14px; }button:disabled { opacity: .5; cursor: not-allowed; }.primary { color: #fff; background: #276749; border: 1px solid #276749; }.secondary { color: #365b45; background: #fff; border: 1px solid #cbd9d0; }.session-bar { padding: 14px 0; border-bottom: 1px solid #e1e9e3; }.session-bar button { margin-left: 8px; }details { margin: 18px 0; }summary { cursor: pointer; overflow-wrap: anywhere; }
.messages { max-height: 560px; overflow: auto; }.turn { padding: 14px 18px; border-radius: 10px; background: #f3f6f4; margin: 12px 0; }.turn.user { background: #e9f4ed; margin-left: 36px; }.text { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.8; }.text:last-child { margin-bottom: 0; }.error { color: #a12f36; overflow-wrap: anywhere; line-height: 1.7; }.result { border-top: 1px solid #dae7de; margin-top: 28px; }.checks { padding: 14px 24px; background: #f3f6f4; line-height: 1.8; }small { display: block; }.comparison { display: grid; grid-template-columns: 1fr 1fr; gap: 20px; }.comparison > div { padding: 16px; background: #f5f7f5; border-radius: 10px; }.comparisons { margin: 20px 0; }a { color: #276749; }
@media(max-width: 640px) { .copilot { margin: 12px; padding: 18px; }h2 { font-size: 22px; }.comparison { grid-template-columns: 1fr; }.turn.user { margin-left: 12px; } }
</style>
