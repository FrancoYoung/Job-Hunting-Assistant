<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAccountSession } from '@/modules/account'
import * as api from '../api/business'
import JobsAvailabilityNotice from '../components/JobsAvailabilityNotice.vue'
import TargetSavedNotice from '../components/TargetSavedNotice.vue'
import MatchResultPanel from '../components/MatchResultPanel.vue'
import { useJobsAvailability } from '../model/useJobsAvailability'
import { deadlineDate, jobsReturnLocation, postingDate, sourceLink } from '../model/recruitmentCatalog'
import type { MatchView } from '../model/matching'
const route = useRoute(), router = useRouter(), account = useAccountSession()
const { capabilities, checking, availabilityError, signedIn, matchingMessage, canMatch, refreshAvailability } = useJobsAvailability()
const item = ref<api.Resource<api.Posting> | null>(null), loading = ref(true), busy = ref(false), error = ref(''), actionError = ref(''), snapshotId = ref('')
const matchView = ref<MatchView>({ state: 'idle' })
const back = computed(() => jobsReturnLocation(route.query.returnTo))
const active = computed(() => item.value?.value.status === 'ACTIVE')
const source = computed(() => sourceLink(item.value?.value.sourceUrl ?? ''))
const core = computed(() => item.value?.value.requirements.filter(r => r.group === 'CORE') ?? [])
const bonus = computed(() => item.value?.value.requirements.filter(r => r.group === 'BONUS') ?? [])
let serial = 0
async function load() {
  const ticket = ++serial; loading.value = true; error.value = ''; actionError.value = ''; busy.value = false; item.value = null; snapshotId.value = ''; matchView.value = { state: 'idle' }
  const id = typeof route.params.id === 'string' ? route.params.id : ''
  try {
    if (!/^[a-zA-Z0-9_-]{1,100}$/.test(id)) throw new Error('职位地址无效，请返回列表重新选择。')
    const result = await api.getPosting('recruitments', id)
    if (ticket === serial) item.value = result
  } catch (e) { if (ticket === serial) error.value = api.messageOf(e) }
  finally { if (ticket === serial) loading.value = false }
}
async function action(kind: 'select' | 'match' | 'latest') {
  if (!item.value || busy.value || !signedIn.value || (kind !== 'latest' && !active.value) || (kind === 'match' && !canMatch.value)) return
  const ticket = serial, selected = item.value
  busy.value = true; actionError.value = ''
  if (kind !== 'select') matchView.value = { state: 'loading' }
  try {
    if (kind === 'select') {
      const result = await api.selectTarget('RECRUITMENT', selected.id, selected.revision)
      if (ticket === serial) snapshotId.value = result.id
    } else if (kind === 'match') {
      const result = await api.analyzeTarget('RECRUITMENT', selected.id, selected.revision)
      if (ticket === serial) { snapshotId.value = result.snapshot.id; matchView.value = { state: 'ready', result: result.assessment.value.result, stale: false } }
    } else {
      const result = await api.latestMatch('RECRUITMENT', selected.id)
      if (ticket === serial) matchView.value = { state: 'ready', result: result.assessment.value.result, stale: result.stale }
    }
  } catch (e) { if (ticket === serial) { actionError.value = api.messageOf(e); if (kind !== 'select') matchView.value = { state: 'error', message: actionError.value } } }
  finally { if (ticket === serial) busy.value = false }
}
watch(() => route.params.id, () => { void load() }, { immediate: true })
watch(account.epoch, () => { void load() })
onMounted(() => { window.scrollTo({ top: 0, behavior: 'auto' }) })
onBeforeUnmount(() => { serial++ })
</script>
<template>
  <section class="position-detail"><RouterLink class="back-link" :to="back">{{ back.startsWith('/jobs/recruitment') ? '返回公司详情' : '返回职位列表' }}</RouterLink>
    <div v-if="loading" class="detail-panel" role="status">正在读取职位详情…</div>
    <div v-else-if="error" class="detail-panel detail-error" role="alert"><h1>暂时无法查看该职位</h1><p>{{ error }}</p><button type="button" @click="load">重试</button></div>
    <template v-else-if="item"><header class="detail-panel position-heading"><div><p class="company-name">{{ item.value.company || '公司未说明' }}</p><h1>{{ item.value.title }}</h1><div class="detail-tags"><span v-if="item.value.conditions.city">{{ item.value.conditions.city }}</span><span v-if="item.value.conditions.education">{{ item.value.conditions.education }}</span><span v-if="item.value.conditions.grade">{{ item.value.conditions.grade }}</span><span v-if="item.value.sourceEvidence?.employmentType">{{ item.value.sourceEvidence.employmentType }}</span></div><p class="update-date">更新于 {{ postingDate(item.updatedAt) }}</p></div><span class="position-state">{{ active ? '招聘中' : item.value.status === 'RECHECK' ? '待复核' : '已过期' }}</span></header>
      <p v-if="!active" class="inactive-notice" role="status">该职位已过期或需要复核，请到来源页面核对当前招聘状态。</p>
      <div class="detail-grid"><div class="detail-content"><section class="detail-panel"><h2>岗位职责</h2><p class="preserve-text">{{ item.value.responsibilities || '来源未提供单独的职责说明，请结合岗位描述核对。' }}</p><h2>任职要求</h2><ul v-if="core.length"><li v-for="r in core" :key="r.id">{{ r.label }}</li></ul><p v-else>来源未提供结构化的核心要求。</p><template v-if="bonus.length"><h2>加分项</h2><ul><li v-for="r in bonus" :key="r.id">{{ r.label }}</li></ul></template><template v-if="item.value.rawJd"><h2>岗位描述</h2><p class="preserve-text">{{ item.value.rawJd }}</p></template></section>
        <section class="detail-panel source-panel"><h2>招聘来源</h2><p>{{ item.value.source || '管理员维护' }}</p><template v-if="item.value.sourceEvidence"><p>最近核验：{{ postingDate(item.value.sourceEvidence.retrievedAt) }}</p><p v-if="item.value.sourceEvidence.publishedDate">来源标注日期：{{ item.value.sourceEvidence.publishedDate }}</p></template><p>招聘截止：{{ item.value.validUntil ? deadlineDate(item.value.validUntil) : '来源未披露，请以官方信息为准' }}</p><a v-if="source" :href="source" target="_blank" rel="noopener noreferrer">查看原始招聘信息</a><p class="source-caution">本站内容为整理摘要，完整要求与投递状态请到官方来源核对。</p></section>
        <MatchResultPanel v-if="matchView.state !== 'idle'" :view="matchView" @supplement="router.push('/profile')" />
      </div><aside class="detail-sidebar"><section class="detail-panel"><h2>岗位 AI 服务</h2><JobsAvailabilityNotice :signed-in="signedIn" :checking="checking" :message="matchingMessage" :error="availabilityError" :storage="capabilities?.storage" @refresh="refreshAvailability" /><div class="detail-actions"><button type="button" class="primary-action" :disabled="busy || !canMatch || !active" :title="matchingMessage" @click="action('match')">分析经历匹配</button><button type="button" :disabled="busy || !signedIn" @click="action('latest')">查看最近分析</button><button type="button" :disabled="busy || !signedIn || !active" @click="action('select')">保存为岗位目标</button></div><p v-if="busy" role="status">正在处理…</p><p v-if="actionError" class="detail-error" role="alert">{{ actionError }}</p><p class="action-help">保存目标后，可带入简历工作台或 AI 优化工具。</p><TargetSavedNotice :id="snapshotId" :title="item.value.title" /></section></aside></div>
    </template>
  </section>
</template>
<style scoped>
.position-detail{color:#30473a}.back-link{display:inline-block;color:#3f7b59;font-size:14px;margin:0 0 22px;text-decoration:none}.detail-panel{padding:28px;background:#fff;border-radius:12px;margin-bottom:20px;overflow-wrap:anywhere}.position-heading{display:flex;justify-content:space-between;align-items:flex-start;gap:22px}.company-name{font-size:16px;color:#627368;margin:0 0 8px}.position-heading h1{font-size:28px;line-height:1.5;margin:0 0 16px}.detail-tags{display:flex;gap:10px;flex-wrap:wrap}.detail-tags span{font-size:13px;background:#f1f6f3;padding:5px 10px;color:#627368;border-radius:5px}.position-state{white-space:nowrap;color:#26875d;font-size:13px;background:#edf7f1;padding:7px 12px;border-radius:5px}.update-date{font-size:12px;color:#627368;margin:16px 0 0}.detail-grid{display:grid;grid-template-columns:minmax(0,1fr) 300px;gap:22px}.detail-content{min-width:0}.detail-panel h2{font-size:18px;margin:26px 0 14px}.detail-panel h2:first-child{margin-top:0}.detail-panel p,.detail-panel li{font-size:14px;line-height:1.95}.preserve-text{white-space:pre-wrap}.detail-panel ul{padding-left:22px}.detail-panel li{margin-bottom:10px}.detail-sidebar{position:sticky;top:78px;align-self:start;min-width:0}.detail-sidebar .detail-panel{padding:22px}.detail-actions{display:grid;gap:10px;margin-top:16px}.position-detail button{font:inherit;font-size:14px;padding:10px 15px;border:1px solid #bed3c6;border-radius:7px;background:#fff;color:#36684c;cursor:pointer}.detail-actions .primary-action{background:#256b4c;color:#fff;border-color:#256b4c}.position-detail button:disabled{opacity:.5;cursor:default}.detail-error{color:#a33333}.inactive-notice{padding:14px 18px;background:#fff7e9;border-radius:8px;color:#8e6a28;font-size:14px}.source-panel p{margin:8px 0;color:#627368}.source-panel a{display:inline-block;margin:12px 0;color:#297951}.source-panel .source-caution,.action-help{font-size:12px;color:#627368;line-height:1.8}@media(max-width:900px){.detail-grid{grid-template-columns:1fr}.detail-sidebar{position:static}}@media(max-width:520px){.detail-panel{padding:20px}.position-heading{flex-direction:column;gap:16px}.position-heading h1{font-size:23px}}
</style>
