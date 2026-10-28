<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, shallowRef, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { applyContinuationResolution, getContinuationContext, useAccountSession } from '@/modules/account'
import ProfileLayout from '../components/ProfileLayout.vue'
import ProfileDocumentPreview from '../components/ProfileDocumentPreview.vue'
import { readContinuationReview, createContinuationResolution as signResolution, claimProfileContinuation, inspectProfileContinuation, applyProfileContinuation, inspectAccountProfileContinuation, readProfileContinuations } from '../api/client'
import type { ContinuationStrategy, ProfileLoginReceipt, ProfileContinuationTask } from '../api/types'
import { createContinuationResolution, continuationFailure, transferIdFromQuery, continuationTasks, continuationTaskStatus } from '../domain/server-continuation'
import { clearLoginReceipt, readLoginReceipt } from '../domain/login-receipt'

const route = useRoute(); const session = useAccountSession()
const receipt = shallowRef<ProfileLoginReceipt | null>(null)
const pageError = ref(''); const initializing = ref(false); const claimConfirmed = ref(false); const resolutionConfirmed = ref(false)
const strategy = ref<ContinuationStrategy>('MERGE'); const now = ref(Date.now())
const tasks = shallowRef<ProfileContinuationTask[]>([]); const tasksBusy = ref(false); const tasksError = ref(''); const tasksLoaded = ref(false)
let timer: ReturnType<typeof setInterval> | undefined; let bootVersion = 0; let tasksVersion = 0
const model = createContinuationResolution({
  read: readContinuationReview, sign: signResolution, claim: claimProfileContinuation, inspect: inspectProfileContinuation, inspectAccount: inspectAccountProfileContinuation,
  applyAccount: applyContinuationResolution, applyProfile: applyProfileContinuation,
  identity: () => ({ authenticated: session.isAuthenticated.value, epoch: session.epoch.value }),
  clearReceipt: expected => { clearLoginReceipt(sessionStorage, expected); receipt.value = null },
})
const review = computed(() => model.state.review)
const busy = computed(() => initializing.value || model.state.busy)
const expired = computed(() => !review.value?.expiresAt || Date.parse(review.value.expiresAt) <= now.value)
const receiptExpired = computed(() => Boolean(receipt.value && Date.parse(receipt.value.expiresAt) <= now.value))
const canSubmit = computed(() => session.isAuthenticated.value && !busy.value && !model.state.error && ['PROFILE', 'ACCOUNT'].includes(review.value?.origin ?? '') && Boolean(review.value?.inspectionId) && !review.value?.completed && !expired.value && resolutionConfirmed.value)
const withoutTaskQuery = computed(() => route.query.transferId === undefined && route.query.intentId === undefined)
async function refreshTasks() {
  if (!session.isAuthenticated.value) return
  const request = ++tasksVersion; const epoch = session.epoch.value
  tasksBusy.value = true; tasksError.value = ''
  try {
    const result = continuationTasks(await readProfileContinuations())
    if (request !== tasksVersion || epoch !== session.epoch.value || !session.isAuthenticated.value) return
    tasks.value = result; tasksLoaded.value = true
  } catch (error) {
    if (request === tasksVersion && epoch === session.epoch.value) tasksError.value = continuationFailure(error)
  } finally { if (request === tasksVersion) tasksBusy.value = false }
}
async function bootstrap() {
  const version = ++bootVersion; const epoch = session.epoch.value
  model.reset(); pageError.value = ''; claimConfirmed.value = false; receipt.value = null; initializing.value = false
  tasksVersion++; tasks.value = []; tasksError.value = ''; tasksLoaded.value = false; tasksBusy.value = false
  try { receipt.value = readLoginReceipt(sessionStorage) } catch (error) { pageError.value = continuationFailure(error) }
  if (!session.isAuthenticated.value) return
  if (route.query.intentId !== undefined) {
    const intentId = transferIdFromQuery(route.query.intentId)
    if (!intentId) { pageError.value = '账号接续入口无效，请从原入口重新打开。'; return }
    initializing.value = true
    try {
      const intent = await getContinuationContext(intentId)
      if (version !== bootVersion || epoch !== session.epoch.value) return
      if (!intent.transferId) { pageError.value = '原账号接续任务尚未取得资料迁移任务，请先返回原入口认领和预检。'; return }
      await model.load(intent.transferId, 'ACCOUNT')
    } catch (error) { if (version === bootVersion) pageError.value = continuationFailure(error) }
    finally { if (version === bootVersion) initializing.value = false }
  } else if (route.query.transferId !== undefined) await model.load(route.query.transferId)
  else await refreshTasks()
}
async function claim() {
  if (!claimConfirmed.value || !receipt.value || receiptExpired.value || busy.value) return
  await model.claim(receipt.value)
  if (model.state.review) void refreshTasks()
}
function refresh() { if (model.state.transferId) void model.load(model.state.transferId, review.value?.origin) }
watch(() => [route.query.intentId, route.query.transferId, session.epoch.value, session.isAuthenticated.value], () => { void bootstrap() }, { immediate: true })
watch(() => [review.value?.inspectionId, review.value?.completed], () => { resolutionConfirmed.value = false; strategy.value = 'MERGE' })
watch(() => review.value?.completed, (completed, previous) => {
  if (previous === false && completed === true && session.isAuthenticated.value && withoutTaskQuery.value) void refreshTasks()
})
onMounted(() => { timer = setInterval(() => { now.value = Date.now() }, 1000) })
onUnmounted(() => { bootVersion++; tasksVersion++; model.reset(); if (timer) clearInterval(timer) })
</script>
<template>
  <ProfileLayout title="核对登录资料接续" description="核对来源、目标账号及迁移方案。完成迁移后，经历仍保留原确认状态。" :pending-content="busy">
    <p v-if="pageError" class="error" role="alert">{{ pageError }}</p>
    <p v-if="model.state.error" class="error" role="alert">{{ model.state.error }}</p>
    <p v-if="busy" class="note" role="status">正在读取或处理同一资料接续任务，请稍候…</p>
    <div v-if="!session.isAuthenticated.value" class="card">
      <h2>先登录目标账号</h2><p>登录后仍需明确确认，不会自动覆盖账号资料。请在准备资料的同一标签页完成操作。</p>
      <RouterLink :to="{ name: 'AccountPage', query: { redirect: '/profile/continuation' } }">前往登录</RouterLink>
    </div>
    <section v-if="session.isAuthenticated.value && withoutTaskQuery" class="card" aria-labelledby="owned-continuations-title">
      <h2 id="owned-continuations-title">当前账号的资料接续任务</h2>
      <p class="small">已认领的任务会保存在账号中。即使当前标签页的登录接续引用已过期或丢失，仍可打开原任务继续核对；不会自动迁移。</p>
      <button type="button" class="secondary-button" :disabled="tasksBusy" @click="refreshTasks">{{ tasksBusy ? '正在读取任务…' : '刷新账号任务' }}</button>
      <p v-if="tasksError" class="error" role="alert">{{ tasksError }}</p>
      <p v-if="tasksLoaded && !tasks.length" class="small">当前账号没有已认领的资料接续任务。</p>
      <ul v-if="tasks.length" class="continuation-task-list"><li v-for="task in tasks" :key="task.transferId">
        <RouterLink :to="{ name: 'ProfileContinuationPage', query: { transferId: task.transferId } }">{{ task.origin === 'PROFILE' ? '经历资料接续' : '账号生成流程中的资料接续' }} · {{ continuationTaskStatus(task, now) }}</RouterLink>
        <p class="small">任务 {{ task.transferId }}<template v-if="task.expiresAt"> · 本次预检有效至 {{ task.expiresAt }}</template></p>
      </li></ul>
    </section>
    <div v-if="session.isAuthenticated.value" class="card">
      <h2>当前目标账号</h2><p>{{ session.user.value?.username }}</p>
      <template v-if="!review && !route.query.transferId && !route.query.intentId">
        <template v-if="receipt">
          <p>已在本标签页找到登录前准备的接续引用，有效至 {{ receipt.expiresAt }}。</p>
          <p>接续成功后，服务器游客草稿及上传的 PDF 原件将归当前账号。本机草稿保留。引用只允许绑定一个账号。</p>
          <p v-if="receiptExpired" class="error">接续引用已过期，已有本机资料保留。如需重新准备，可先退出登录进入游客模式，再从经历库上传本机草稿。</p>
          <label class="check"><input v-model="claimConfirmed" type="checkbox" :disabled="busy || receiptExpired">我确认将登录前准备的资料接续到当前账号</label>
          <button type="button" class="primary-button" :disabled="!claimConfirmed || busy || receiptExpired" @click="claim">接续登录前的资料</button>
        </template>
        <p v-else>本标签页没有待接续引用。可以回到经历库继续使用本机资料，或在登录前先保存游客服务器草稿。</p>
      </template>
    </div>
    <section v-if="session.isAuthenticated.value && review" class="card" aria-labelledby="continuation-review-title">
      <h2 id="continuation-review-title">{{ review.completed ? '资料迁移已完成' : '核对资料差异' }}</h2>
      <p class="small">任务 {{ review.transferId }} · {{ review.origin === 'PROFILE' ? '经历资料接续' : review.origin === 'ACCOUNT' ? '账号生成流程中的资料接续' : '任务来源待确认' }}</p>
      <template v-if="review.completed"><p class="success">已保存账号修订 {{ review.result?.revision }}，无需重复提交。本机草稿仍保留。</p><details v-if="review.result"><summary>查看迁移后保存的账号资料</summary><ProfileDocumentPreview :document="review.result" label="迁移后保存的账号资料" /></details></template>
      <template v-else>
        <p>登录前草稿修订 {{ review.guest.revision }}，共 {{ review.guest.experiences.length }} 条经历；账号当前修订 {{ review.account.revision }}，共 {{ review.account.experiences.length }} 条经历。</p>
        <div class="grid"><details><summary>查看登录前草稿</summary><ProfileDocumentPreview :document="review.guest" label="登录前草稿" /></details><details><summary>查看账号已有资料</summary><ProfileDocumentPreview :document="review.account" label="账号已有资料" /></details></div>
        <p class="small">{{ review.expiresAt ? `本次预检有效至 ${review.expiresAt}` : '当前还没有有效预检。' }}</p>
        <p v-if="expired" class="note">请点击“重新检查差异”获取最新来源和账号修订，再选择迁移方案。</p>
        <label class="check"><input v-model="strategy" name="profile-continuation-strategy" type="radio" value="MERGE" :disabled="busy">保留账号基本信息和偏好，合并新增经历</label>
        <label class="check"><input v-model="strategy" name="profile-continuation-strategy" type="radio" value="REPLACE" :disabled="busy">用登录前草稿替换账号当前资料，保留历史修订</label>
        <label class="check"><input v-model="resolutionConfirmed" type="checkbox" :disabled="busy || expired">我已核对两份资料，确认按所选方案迁移</label>
        <div class="actions"><button type="button" class="primary-button" :disabled="!canSubmit" @click="model.submit(strategy, resolutionConfirmed)">确认方案并迁移</button><button type="button" class="secondary-button" :disabled="busy" @click="model.inspect">重新检查差异</button></div>
      </template>
      <div class="actions"><button type="button" class="secondary-button" :disabled="busy" @click="refresh">重新读取任务</button></div>
    </section>
    <p v-if="model.state.message" :class="review?.completed ? 'success' : 'note'" role="status">{{ model.state.message }}</p>
    <p class="small">这里仅处理经历资料和原件接续。岗位选择、正式简历生成及完整账号生成接续需要对应模块就绪。</p>
    <RouterLink to="/profile">返回经历库</RouterLink>
  </ProfileLayout>
</template>
