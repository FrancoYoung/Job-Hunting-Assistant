<script setup lang="ts">
import { computed, ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import '../jobsWorkspace.css'
import * as api from '../api/business'
import type { MatchView } from '../model/matching'
import { useJobsAvailability } from '../model/useJobsAvailability'
import PostingEditor from '../components/PostingEditor.vue'
import JobsAvailabilityNotice from '../components/JobsAvailabilityNotice.vue'
import TargetSavedNotice from '../components/TargetSavedNotice.vue'
import MatchFeedback from '../components/MatchFeedback.vue'
import MatchResultPanel from '../components/MatchResultPanel.vue'
const route = useRoute(), router = useRouter()
const { capabilities, profileStatus, checking, availabilityError, signedIn, matchingMessage, canMatch, refreshAvailability } = useJobsAvailability()
const raw = ref(''), draft = ref<api.Resource<api.Draft> | null>(null), busy = ref(false), error = ref(''), snapshotId = ref(''), dirty = ref(false)
const history = ref<api.Resource<api.Draft>[]>([])
const view = ref<MatchView>({ state: 'idle' })
const results = ref<InstanceType<typeof MatchResultPanel> | null>(null)
async function loadHistory() {
  if (!signedIn.value) { history.value = []; return }
  try { history.value = await api.listJdAnalyses() } catch { /* ignore history failure */ }
}
const confirmed = computed(() => draft.value?.value.status === 'CONFIRMED' && !dirty.value)
const currentStep = computed(() => !draft.value ? 1 : confirmed.value ? 3 : 2)
const serviceMessage = computed(() => {
  if (!capabilities.value || capabilities.value.aiConfigured) return matchingMessage.value
  const manual = '手工填写岗位名称、能力要求和原文依据，确认后保存目标。'
  if (!signedIn.value) return `AI 提取尚未配置，暂时无法自动匹配。登录后可${manual}`
  if (profileStatus.value === 'READY') return `AI 提取尚未配置，暂时无法自动匹配。可${manual}`
  if (profileStatus.value === 'NOT_READY') return `个人经历服务尚未接入，AI 提取尚未配置。可${manual}`
  return `${matchingMessage.value} AI 提取尚未配置。可${manual}`
})
const steps = [
  { title: '粘贴岗位描述', detail: '保留招聘信息的完整原文。' },
  { title: '核对岗位要求', detail: '为每项核心要求和加分项标注原文依据。' },
  { title: '匹配或保存', detail: '对照个人经历，或直接保存为岗位目标。' },
]
function resetResult() { snapshotId.value = ''; view.value = { state: 'idle' } }
async function action(work: () => Promise<void>) {
  if (!signedIn.value || busy.value) return
  busy.value = true; error.value = ''
  try { await work() } catch (e) { error.value = api.messageOf(e) } finally { busy.value = false }
}
async function create() {
  await action(async () => {
    const created = await api.createJd(raw.value)
    draft.value = created
    dirty.value = false
    resetResult()
    await router.replace({ query: { analysis: created.id } })
    if (capabilities.value?.aiConfigured) {
      try { draft.value = await api.parseJd(created) } catch { /* keep saved draft for manual review */ }
    }
    void loadHistory()
  })
}
async function openDraft(item: api.Resource<api.Draft>) {
  if (busy.value) return
  await action(async () => {
    const current = await api.getJd(item.id)
    draft.value = current
    raw.value = current.value.rawText
    dirty.value = false
    resetResult()
    await router.replace({ query: { analysis: current.id } })
  })
}
async function parse() {
  if (!capabilities.value?.aiConfigured || dirty.value) return
  await action(async () => {
    if (!draft.value) return
    draft.value = await api.parseJd(draft.value)
    dirty.value = false
    resetResult()
    void loadHistory()
  })
}
async function confirm(value: api.Posting) {
  await action(async () => {
    if (!draft.value) return
    draft.value = await api.confirmJd(draft.value, value)
    dirty.value = false
    resetResult()
    void loadHistory()
  })
}
async function select() {
  if (dirty.value || draft.value?.value.status !== 'CONFIRMED') return
  await action(async () => { if (draft.value) snapshotId.value = (await api.selectTarget('JD', draft.value.id, draft.value.revision)).id })
}
async function match(kind: 'match' | 'latest') {
  if (!confirmed.value || (kind === 'match' && !canMatch.value)) return
  await action(async () => {
    if (!draft.value) return
    view.value = { state: 'loading', message: kind === 'latest' ? '正在读取最近分析…' : undefined }
    try {
      if (kind === 'latest') {
        const { assessment, stale } = await api.latestMatch('JD', draft.value.id)
        view.value = { state: 'ready', result: assessment.value.result, stale }
        return
      }
      const { snapshot, assessment } = await api.analyzeTarget('JD', draft.value.id, draft.value.revision)
      snapshotId.value = snapshot.id
      view.value = { state: 'ready', result: assessment.value.result, stale: false }
    } catch (e) { view.value = { state: 'error', message: api.messageOf(e) } }
  })
}
async function newAnalysis() {
  if (busy.value) return
  await router.replace({ query: {} }); draft.value = null; dirty.value = false; raw.value = ''; error.value = ''; resetResult()
}
function changed(value: boolean) { dirty.value = value; if (value) resetResult() }
onMounted(() => {
  void loadHistory()
  if (signedIn.value && typeof route.query.analysis === 'string') void action(async () => {
    draft.value = await api.getJd(route.query.analysis as string); raw.value = draft.value.value.rawText
  })
})
</script>
<template>
  <div class="jobs-workspace jd-page">
    <div class="jobs-workspace-frame">
      <header class="jobs-page-heading jd-heading">
        <div>
          <h1>粘贴 JD 分析</h1>
          <p>从招聘原文中整理岗位要求，与自己的经历逐项核对。</p>
        </div>
        <button v-if="draft" type="button" class="jd-button" :disabled="busy" @click="newAnalysis">分析另一份 JD</button>
      </header>
      <div class="jd-layout">
        <div class="jd-column">
          <p v-if="error" class="feedback error" role="alert">{{ error }}</p>
          <p v-if="busy && view.state !== 'loading'" class="feedback" role="status">正在处理，请稍候…</p>

          <form v-if="!draft" class="jobs-glass-card work-panel" @submit.prevent="create">
            <h2><label for="raw-jd">岗位描述原文</label></h2>
            <p id="raw-help" class="field-help">复制招聘公告中的岗位名称、主要职责和任职要求。</p>
            <textarea id="raw-jd" v-model="raw" required minlength="10" maxlength="15000" rows="9" :disabled="busy || !signedIn"
              aria-describedby="raw-help raw-limits" placeholder="例如：熟悉 Java，了解 Spring Boot，有 Redis 使用经验者优先。"></textarea>
            <div id="raw-limits" class="input-limits"><span>至少输入 10 字</span><span>{{ raw.length.toLocaleString() }} / 15,000 字</span></div>
            <div class="form-footer">
              <button v-if="signedIn" type="submit" class="jd-button primary" :disabled="busy">{{ capabilities?.aiConfigured ? '保存并自动 AI 提取' : '保存原文并开始核对' }}</button>
              <template v-else>
                <RouterLink class="jd-button primary" :to="{ path: '/account', query: { redirect: route.fullPath } }">登录后开始分析</RouterLink>
                <p class="field-help">游客可浏览公开岗位。</p>
              </template>
            </div>
          </form>

          <template v-else>
            <section class="jobs-glass-card work-panel" aria-labelledby="jd-review-title">
              <div class="review-heading">
                <h2 id="jd-review-title">{{ confirmed ? '岗位要求已确认' : '核对岗位要求' }}</h2>
                <button type="button" class="jd-button" :disabled="busy || dirty || !capabilities?.aiConfigured" @click="parse">使用 AI 提取／重新提取</button>
              </div>
              <p class="field-help">每项能力要求都需引用岗位原文。原文未写明的城市、学历和年级可留空。</p>
              <p v-if="draft.value.status === 'FAILED'" class="feedback error" role="alert">AI 暂未完成自动解析，你可以直接手工填写并确认岗位要求，或稍后点击重新提取。</p>
              <p v-if="dirty" class="feedback" role="status">当前修改尚未确认。确认岗位要求后可重新提取、匹配或保存目标。</p>
              <PostingEditor :value="draft.value.candidate" mode="jd" :busy="busy" @save="confirm" @change="changed" @cancel="newAnalysis" />
            </section>
            <section v-if="draft.value.status === 'CONFIRMED'" class="jobs-glass-card work-panel" aria-labelledby="jd-target-title">
              <h2 id="jd-target-title">岗位目标</h2>
              <div class="target-actions">
                <button type="button" class="jd-button primary" :disabled="busy || dirty || !canMatch" :title="matchingMessage" @click="match('match')">分析经历匹配</button>
                <button type="button" class="jd-button" :disabled="busy || dirty" @click="match('latest')">查看最近分析</button>
                <button type="button" class="jd-button" :disabled="busy || dirty" @click="select">保存为岗位目标</button>
              </div>
              <MatchFeedback :view="view" @reveal="results?.reveal()" />
              <TargetSavedNotice :id="snapshotId" :title="draft.value.candidate.title" />
            </section>
            <MatchResultPanel v-if="confirmed" ref="results" class="jobs-glass-card work-panel" :view="view" @supplement="router.push({ path: '/profile', query: snapshotId ? { targetId: snapshotId } : {} })" />
          </template>
        </div>

        <aside class="jd-sidebar" aria-label="分析进度和服务状态">
          <section v-if="draft" class="jobs-glass-card side-panel" aria-labelledby="jd-source-title">
            <h2 id="jd-source-title">JD 原文</h2>
            <div class="source-excerpt" tabindex="0" role="region" aria-labelledby="jd-source-title">{{ draft.value.rawText }}</div>
          </section>
          <section class="jobs-glass-card side-panel" aria-labelledby="jd-steps-title">
            <h2 id="jd-steps-title">分析步骤</h2>
            <ol class="steps" :class="{ compact: draft }">
              <li v-for="(step, i) in steps" :key="step.title" :aria-current="i + 1 === currentStep ? 'step' : undefined">
                <span class="step-index" aria-hidden="true">{{ i + 1 }}</span>
                <div><strong>{{ step.title }}</strong><p v-if="!draft">{{ step.detail }}</p></div>
              </li>
            </ol>
          </section>
          <section v-if="signedIn" class="jobs-glass-card side-panel" aria-labelledby="jd-history-title">
            <h2 id="jd-history-title">最近分析记录</h2>
            <ul v-if="history.length" class="jd-history-list">
              <li v-for="item in history.slice(0, 6)" :key="item.id">
                <button type="button" :class="{ active: draft?.id === item.id }" :disabled="busy" @click="openDraft(item)">
                  <strong>{{ item.value.candidate.title || '未命名岗位' }}</strong>
                  <small>{{ item.value.status === 'CONFIRMED' ? '已确认' : item.value.status === 'NEEDS_CONFIRMATION' ? '待核对' : '草稿' }}</small>
                </button>
              </li>
            </ul>
            <p v-else class="field-help">暂无历史分析记录；提交 JD 后会自动保存在这里，方便随时切回查看或重新匹配。</p>
          </section>
          <section class="jobs-glass-card side-panel" aria-labelledby="jd-service-title">
            <h2 id="jd-service-title">岗位 AI 服务</h2>
            <JobsAvailabilityNotice :signed-in="signedIn" :checking="checking" :message="serviceMessage" :error="availabilityError"
              :storage="capabilities?.storage" @refresh="refreshAvailability" />
          </section>
        </aside>
      </div>
    </div>
  </div>
</template>
<style scoped>
.jd-page .jobs-workspace-frame { padding-block: 32px 48px; }
.jd-heading { margin-bottom: 22px; }
.jd-heading, .review-heading, .input-limits, .form-footer, .target-actions {
  display: flex; align-items: center; gap: 12px;
}
.jd-heading, .review-heading, .input-limits { justify-content: space-between; }
.jd-layout { display: grid; grid-template-columns: minmax(0, 2.15fr) minmax(260px, 1fr); align-items: start; gap: 18px; }
.jd-history-list { list-style: none; margin: 12px 0 0; padding: 0; display: grid; gap: 8px; }
.jd-history-list button { display: flex; justify-content: space-between; align-items: center; gap: 8px; width: 100%; padding: 8px 10px; border: 1px solid var(--detail-line); border-radius: 9px; background: #ffffffb5; color: var(--detail-ink); text-align: left; font-size: 13px; }
.jd-history-list button.active { border-color: var(--detail-accent); background: #eaf3ff; color: var(--detail-accent); }
.jd-history-list small { flex: none; color: var(--detail-muted); font-size: 11px; }
.jd-column, .jd-sidebar { display: grid; min-width: 0; gap: 16px; }
.jd-sidebar { position: sticky; top: 64px; }
@media (max-width: 960px) {
  .jd-layout { grid-template-columns: minmax(0, 1fr); }
  .jd-sidebar { position: static; }
}
.work-panel { padding: 25px 28px; }
.side-panel { padding: 21px 23px; }
.work-panel h2, .side-panel h2 { margin: 0; font-size: 20px; line-height: 1.45; letter-spacing: -.025em; }
.side-panel h2 { font-size: 18px; }
.field-help { color: var(--detail-muted); font-size: 14px; line-height: 1.7; margin: 7px 0 0; }
#raw-jd {
  display: block; box-sizing: border-box; width: 100%; min-height: 220px; margin-top: 20px; padding: 16px 18px; resize: vertical;
  border: 1px solid #acc4df; border-radius: 12px; background: #ffffffb3; box-shadow: inset 0 1px 4px #48739e0a;
  color: var(--detail-ink); font: 15px/1.75 var(--jh-sans);
}
#raw-jd::placeholder { color: #61768d; }
#raw-jd:disabled { background: #f1f6facc; }
#raw-jd:focus-visible { border-color: var(--detail-accent); outline: 3px solid #2562b82e; }
.input-limits { margin-top: 8px; font-size: 12px; color: var(--detail-muted); font-variant-numeric: tabular-nums; }
.form-footer { margin-top: 18px; padding-top: 17px; border-top: 1px solid var(--detail-line); }
.form-footer p { margin: 0; }
.jd-button {
  display: inline-flex; align-items: center; justify-content: center; padding: 8px 14px; border-radius: 9px; border: 1px solid #aec6e2;
  color: var(--detail-accent); background: #ffffffad; font: 550 14px/1.5 var(--jh-sans); text-decoration: none; cursor: pointer;
}
.jd-button.primary { padding: 9px 18px; color: #fff; background: linear-gradient(#3979ed, #2255be); border-color: #396bce; }
.jd-button:hover:not(:disabled) { filter: brightness(.96); }
.jd-button:disabled { opacity: 1; background: #e2ebf6a6; border-color: #c9d7e6; color: #586e86; cursor: default; }
.steps { display: grid; list-style: none; gap: 0; margin: 18px 0 0; padding: 0; }
.steps li { position: relative; display: flex; align-items: flex-start; gap: 11px; padding-bottom: 18px; }
.steps li:last-child { padding-bottom: 0; }
.steps li:not(:last-child)::before { position: absolute; content: ''; top: 27px; left: 12px; bottom: 2px; width: 1px; background: #b6cce2; }
.step-index {
  display: grid; flex: none; place-items: center; width: 25px; height: 25px; border: 1px solid #c2d4e8; border-radius: 50%;
  background: #f7fbff; color: #506984; font-size: 12px; font-weight: 600;
}
.steps [aria-current="step"] .step-index { color: #fff; background: var(--detail-accent); border-color: var(--detail-accent); }
.steps strong { font-size: 14px; line-height: 25px; }
.steps p { margin: 2px 0 0; font-size: 13px; color: var(--detail-muted); line-height: 1.6; }
.steps.compact li:not(:last-child) { padding-bottom: 10px; }
.source-excerpt {
  max-height: 27vh; overflow: auto; margin-top: 14px; padding: 12px 14px; white-space: pre-wrap; overflow-wrap: anywhere;
  border: 1px solid var(--detail-line); border-radius: 9px; background: #ffffff99; color: #304861; font-size: 14px; line-height: 1.75;
}
.source-excerpt:focus-visible { outline: 2px solid var(--detail-accent); outline-offset: 2px; }
.target-actions { margin-top: 14px; flex-wrap: wrap; }
.feedback { margin: 0; padding: 10px 14px; border: 1px solid var(--detail-line); border-radius: 10px; color: var(--detail-ink); background: #edf5ff; font-size: 14px; line-height: 1.65; }
.work-panel .feedback { margin-top: 13px; }
.feedback.error { color: #923f36; border-color: #e7bdb7; background: #fff4f1; }
@media (max-height: 820px) {
  .jd-sidebar:has(.source-excerpt) { position: static; }
}
</style>
