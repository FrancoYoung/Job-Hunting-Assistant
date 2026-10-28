<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import * as api from '../api/business'
import type { MatchView } from '../model/matching'
import { useJobsAvailability } from '../model/useJobsAvailability'
import PostingEditor from '../components/PostingEditor.vue'
import JobsNavigation from '../components/JobsNavigation.vue'
import JobsAvailabilityNotice from '../components/JobsAvailabilityNotice.vue'
import TargetSavedNotice from '../components/TargetSavedNotice.vue'
import MatchResultPanel from '../components/MatchResultPanel.vue'
const route = useRoute(), router = useRouter()
const { capabilities, checking, availabilityError, signedIn, isAdmin, matchingMessage, canMatch, refreshAvailability } = useJobsAvailability()
const raw = ref(''), draft = ref<api.Resource<api.Draft> | null>(null), busy = ref(false), error = ref(''), snapshotId = ref(''), dirty = ref(false)
const view = ref<MatchView>({ state: 'idle' })
function resetResult() { snapshotId.value = ''; view.value = { state: 'idle' } }
async function action(work: () => Promise<void>) {
  if (!signedIn.value || busy.value) return
  busy.value = true; error.value = ''
  try { await work() } catch (e) { error.value = api.messageOf(e) } finally { busy.value = false }
}
async function create() { await action(async () => { draft.value = await api.createJd(raw.value); dirty.value = false; resetResult(); await router.replace({ query: { analysis: draft.value.id } }) }) }
async function parse() {
  if (!capabilities.value?.aiConfigured || dirty.value) return
  await action(async () => { if (draft.value) { draft.value = await api.parseJd(draft.value); dirty.value = false; resetResult() } })
}
async function confirm(value: api.Posting) { await action(async () => { if (draft.value) { draft.value = await api.confirmJd(draft.value, value); dirty.value = false; resetResult() } }) }
async function select() {
  if (dirty.value || draft.value?.value.status !== 'CONFIRMED') return
  await action(async () => { if (draft.value) snapshotId.value = (await api.selectTarget('JD', draft.value.id, draft.value.revision)).id })
}
async function match() {
  if (!canMatch.value || dirty.value || draft.value?.value.status !== 'CONFIRMED') return
  await action(async () => {
    if (!draft.value) return
    view.value = { state: 'loading' }
    try {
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
  if (signedIn.value && typeof route.query.analysis === 'string') void action(async () => {
    draft.value = await api.getJd(route.query.analysis as string); raw.value = draft.value.value.rawText
  })
})
</script>
<template>
  <h1>粘贴 JD，核对岗位要求</h1>
  <p>JD 就是招聘信息中的岗位描述。将原文整理为核心要求和加分项，确认后可以匹配自己的经历，也可以直接保存岗位目标。</p>
  <JobsNavigation :admin="isAdmin" />
  <ol class="flow"><li>粘贴原文并创建分析</li><li>手工填写或使用 AI 提取，逐项核对并确认</li><li>分析经历匹配，或直接保存目标</li></ol>
  <JobsAvailabilityNotice :signed-in="signedIn" :checking="checking" :message="matchingMessage" :error="availabilityError" :storage="capabilities?.storage" @refresh="refreshAvailability" />
  <p v-if="capabilities && !capabilities.aiConfigured">AI 提取尚未配置。登录后可创建分析，手工填写岗位名称、能力要求及对应的原文引文，再确认保存。</p>
  <form v-if="!draft" @submit.prevent="create">
    <label for="raw-jd">岗位描述原文</label>
    <textarea id="raw-jd" v-model="raw" required minlength="10" maxlength="15000" rows="6" :disabled="busy || !signedIn" placeholder="粘贴公司招聘要求，例如：熟悉 Java，了解 Spring Boot；Redis 使用经验优先。"></textarea>
    <button :disabled="busy || !signedIn">保存原文并开始核对</button>
    <p v-if="!signedIn">请先登录，再粘贴和保存原文；游客目前可以浏览公开岗位。</p>
  </form>
  <p v-if="error" role="alert">{{ error }}</p><p v-if="busy" role="status">正在处理，请稍候…</p>
  <section v-if="draft">
    <h2>{{ draft.value.status === 'CONFIRMED' && !dirty ? '岗位要求已确认' : '核对岗位要求' }}</h2>
    <p>每项要求都要填写原文中的对应引文。未写明的城市、学历和年级保持留空。</p>
    <p v-if="draft.value.status === 'FAILED'" role="alert">AI 未完成解析（{{ draft.value.errorCode }}）。原文已保留，可以手工填写，或在服务恢复后重试。</p>
    <button :disabled="busy || dirty || !capabilities?.aiConfigured" @click="parse">使用 AI 提取／重新提取</button>
    <p v-if="dirty" role="status">当前修改尚未确认。请先确认岗位要求，再匹配或保存目标；重新提取也需要先保存当前修改。</p>
    <PostingEditor :value="draft.value.candidate" mode="jd" :busy="busy" @save="confirm" @change="changed" @cancel="newAnalysis" />
    <div v-if="draft.value.status === 'CONFIRMED'" class="actions">
      <button :disabled="busy || dirty || !canMatch" :title="matchingMessage" @click="match">分析经历匹配</button>
      <button :disabled="busy || dirty" @click="select">保存为岗位目标</button>
    </div>
    <TargetSavedNotice :id="snapshotId" :title="draft.value.candidate.title" />
    <MatchResultPanel v-if="draft.value.status === 'CONFIRMED' && !dirty" :view="view" @supplement="router.push('/profile')" />
    <button :disabled="busy" @click="newAnalysis">分析另一份 JD</button>
  </section>
</template>
<style scoped>
.flow { line-height: 1.9; padding-left: 24px; }
textarea { display: block; box-sizing: border-box; width: 100%; padding: 12px; margin: 10px 0; border: 1px solid #acc5ba; border-radius: 8px; font: inherit; }
button { padding: 10px 16px; border: 1px solid #7ca38f; border-radius: 6px; background: #f0f7f3; color: #234c3b; cursor: pointer; } button:disabled { opacity: .5; cursor: default; }
.actions { display: flex; flex-wrap: wrap; gap: 12px; margin: 20px 0; } p { line-height: 1.7; } [role="alert"] { color: #a03333; }
</style>
