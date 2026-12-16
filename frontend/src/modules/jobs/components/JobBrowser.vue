<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useAccountSession } from '@/modules/account'
import * as api from '../api/business'
import type { MatchView } from '../model/matching'
import MatchResultPanel from './MatchResultPanel.vue'
import JobsAvailabilityNotice from './JobsAvailabilityNotice.vue'
import TargetSavedNotice from './TargetSavedNotice.vue'
import RecommendationEvidence from './RecommendationEvidence.vue'
import { useJobsAvailability } from '../model/useJobsAvailability'
import { deadlineDate } from '../model/recruitmentCatalog'
const props = defineProps<{ kind: api.Kind }>()
const router = useRouter()
const account = useAccountSession()
const items = ref<api.Resource<api.Posting>[]>([]), categories = ref<api.Resource<api.Category>[]>([]), directions = ref<api.Resource<api.Posting>[]>([])
const selected = ref<api.Resource<api.Posting> | null>(null)
const query = ref(''), city = ref(''), categoryId = ref(''), directionId = ref(''), page = ref(1), total = ref(0)
const loading = ref(false), busy = ref(false), error = ref(''), snapshotId = ref(''), metadataError = ref('')
const { capabilities, checking, signedIn, matchingMessage, canMatch, recommendationMessage, canRecommend, refreshAvailability } = useJobsAvailability()
const hasFilters = computed(() => Boolean(query.value || city.value || categoryId.value || directionId.value || page.value > 1))
const view = ref<MatchView>({ state: 'idle' }), ranked = ref<api.Recommendation[] | null>(null)
let sequence = 0
async function load() {
  const current = ++sequence; loading.value = true; busy.value = false; error.value = ''; selected.value = null; ranked.value = null; snapshotId.value = ''; view.value = { state: 'idle' }
  try { const data = await api.listPostings(props.kind, { keyword: query.value, city: city.value, categoryId: categoryId.value, directionId: directionId.value, page: String(page.value), size: '20' }); if (current === sequence) { items.value = data.items; total.value = data.total } }
  catch (e) { if (current === sequence) { error.value = api.messageOf(e); items.value = []; total.value = 0 } }
  finally { if (current === sequence) loading.value = false }
}
function choose(item: api.Resource<api.Posting>) { selected.value = item; snapshotId.value = ''; view.value = { state: 'idle' } }
async function select() {
  if (!selected.value || !signedIn.value || busy.value) return
  const current = sequence
  busy.value = true; error.value = ''
  try {
    const snapshot = await api.selectTarget(props.kind === 'profiles' ? 'CATALOG' : 'RECRUITMENT', selected.value.id, selected.value.revision)
    if (current === sequence) snapshotId.value = snapshot.id
  } catch (e) { if (current === sequence) error.value = api.messageOf(e) }
  finally { if (current === sequence) busy.value = false }
}
async function match() {
  if (!selected.value || !canMatch.value || busy.value) return
  const current = sequence
  busy.value = true; view.value = { state: 'loading' }; error.value = ''
  try {
    const { snapshot, assessment: result } = await api.analyzeTarget(props.kind === 'profiles' ? 'CATALOG' : 'RECRUITMENT', selected.value.id, selected.value.revision)
    if (current !== sequence) return
    snapshotId.value = snapshot.id
    view.value = { state: 'ready', result: result.value.result, stale: false }
  } catch (e) { if (current === sequence) view.value = { state: 'error', message: api.messageOf(e) } }
  finally { if (current === sequence) busy.value = false }
}
async function latest() {
  if (!selected.value || !signedIn.value || busy.value) return
  const current = sequence
  busy.value = true; view.value = { state: 'loading' }
  try {
    const data = await api.latestMatch(props.kind === 'profiles' ? 'CATALOG' : 'RECRUITMENT', selected.value.id)
    if (current === sequence) view.value = { state: 'ready', result: data.assessment.value.result, stale: data.stale }
  } catch (e) { if (current === sequence) view.value = { state: 'error', message: api.messageOf(e) } }
  finally { if (current === sequence) busy.value = false }
}
async function recommend() {
  if (!canRecommend.value || busy.value || loading.value) return
  const current = ++sequence
  busy.value = true; error.value = ''; ranked.value = null; selected.value = null; snapshotId.value = ''; view.value = { state: 'idle' }
  try {
    const result = await api.recommend(props.kind, {
      keyword: query.value, categoryId: categoryId.value, city: city.value, directionId: directionId.value,
    }, { includeAlternatives: true })
    if (current === sequence) ranked.value = result
  } catch (e) { if (current === sequence) error.value = api.messageOf(e) }
  finally { if (current === sequence) busy.value = false }
}
onMounted(async () => {
  void load()
  const results = await Promise.allSettled([api.categories(), api.listPostings('profiles', { size: '100' })])
  if (results[0].status === 'fulfilled') categories.value = results[0].value
  if (results[1].status === 'fulfilled') directions.value = results[1].value.items
  if (results.some(result => result.status === 'rejected')) metadataError.value = '分类或岗位方向加载失败，请刷新页面后重试。'
})
function resetFilters() { query.value = ''; city.value = ''; categoryId.value = ''; directionId.value = ''; page.value = 1; void load() }
watch([() => props.kind, account.epoch], () => { page.value = 1; void load() })
onBeforeUnmount(() => { sequence++ })
</script>
<template>
  <section>
    <ol class="flow"><li>筛选并选择{{ kind === 'profiles' ? '岗位方向' : '公司职位' }}</li><li>查看核心要求与加分项</li><li>匹配已确认经历，或直接保存岗位目标</li></ol>
    <JobsAvailabilityNotice :signed-in="signedIn" :checking="checking" :message="recommendationMessage || '优先展示有经历依据的岗位，其次展示符合求职偏好或可探索的岗位。'" error="" :storage="capabilities?.storage" @refresh="refreshAvailability" />
    <p v-if="kind === 'recruitments'">职位来自企业官方公开信息或管理员发布；已导入内容为整理摘要，请到原始来源核对完整要求和投递状态。</p>
    <p v-if="kind === 'profiles'">有来源的方向画像由公开校招要求整理，仅用于了解能力方向，不代表某家公司的完整招聘标准。</p>
    <p v-if="metadataError" role="alert">{{ metadataError }}</p>
    <form @submit.prevent="page = 1; load()"><fieldset class="filters" :disabled="busy || loading"><legend class="sr-label">筛选岗位</legend><label>关键词<input v-model="query" maxlength="100" placeholder="岗位或公司"></label>
      <label v-if="kind === 'profiles'">分类<select v-model="categoryId"><option value="">全部分类</option><option v-for="c in categories" :key="c.id" :value="c.id">{{ c.value.name }}</option></select></label>
      <template v-else><label>岗位方向<select v-model="directionId"><option value="">全部方向</option><option v-for="d in directions" :key="d.id" :value="d.id">{{ d.value.title }}</option></select></label><label>城市<input v-model="city" placeholder="留空为不限"></label></template>
      <button type="submit">筛选</button><button :disabled="!canRecommend" type="button" @click="recommend">根据我的经历推荐</button>
      <button v-if="hasFilters" type="button" @click="resetFilters">清除筛选</button></fieldset>
    </form>
    <p v-if="error" role="alert">{{ error }}</p><p v-if="loading" role="status">正在加载岗位…</p>
    <div v-else class="layout"><section aria-label="岗位列表">
      <template v-if="ranked !== null">
        <article v-for="r in ranked" :key="r.posting.id" class="job-card"><button :disabled="busy" @click="choose(r.posting)">{{ r.posting.value.title }}</button><p v-if="r.match">能力匹配：{{ r.match.score ?? '不可计算' }}</p><RecommendationEvidence :recommendation="r" /></article>
        <div v-if="!ranked.length" role="status">
          <p>{{ hasFilters ? '当前筛选下没有可推荐的岗位，请放宽筛选条件。' : '暂时没有可推荐的岗位。' }}</p>
          <button v-if="hasFilters" type="button" @click="resetFilters">清除筛选</button>
        </div>
      </template>
      <template v-else><article v-for="item in items" :key="item.id" class="job-card"><button :disabled="busy" @click="choose(item)">{{ item.value.title }}</button><p>{{ item.value.company }}</p><p>{{ item.value.conditions?.city || '城市未说明' }}</p><p v-if="item.value.sourceEvidence" class="source-note">{{ item.value.sourceEvidence.employmentType }} · 核验于 {{ new Date(item.value.sourceEvidence.retrievedAt).toLocaleDateString() }}</p></article>
        <div v-if="!items.length && !error" role="status"><p>{{ hasFilters ? '没有符合当前筛选条件的岗位，请清除或调整筛选。' : kind === 'profiles' ? '还没有已发布的岗位方向。管理员需要先添加方向草稿，核对要求后发布。' : '还没有已发布的有效招聘职位。管理员可先手工录入并发布。' }}</p><p v-if="!hasFilters">有具体招聘描述时，也可以从“粘贴 JD 分析”开始。</p></div>
        <div class="pagination"><button :disabled="page <= 1 || busy" @click="page--; load()">上一页</button><span>第 {{ page }} 页 · 共 {{ total }} 条</span><button :disabled="page * 20 >= total || busy" @click="page++; load()">下一页</button></div>
      </template>
    </section>
    <section v-if="selected" class="detail"><h2>{{ selected.value.title }}</h2><p>{{ selected.value.company }}</p><p class="text">{{ selected.value.responsibilities }}</p>
      <ul><li v-for="r in selected.value.requirements" :key="r.id">{{ r.group === 'CORE' ? '核心' : '加分' }}：{{ r.label }}</li></ul>
      <p>学历：{{ selected.value.conditions?.education || '未说明' }} · 年级：{{ selected.value.conditions?.grade || '未说明' }}</p>
      <p>来源：{{ selected.value.source || '管理员维护' }} · 更新：{{ new Date(selected.updatedAt).toLocaleString() }}</p>
      <section v-if="selected.value.sourceEvidence" class="source-note" aria-label="来源核验信息">
        <p>招聘类型／资料用途：{{ selected.value.sourceEvidence.employmentType }} · 官网标注日期：{{ selected.value.sourceEvidence.publishedDate || '来源未披露' }}</p>
        <p>最近核验：{{ new Date(selected.value.sourceEvidence.retrievedAt).toLocaleString() }}</p>
        <template v-if="kind === 'recruitments'"><p>招聘截止：{{ selected.value.validUntil ? deadlineDate(selected.value.validUntil) : '来源未披露，以官网投递状态为准' }}</p><p v-if="!selected.value.validUntil">本次资料复核周期至 {{ new Date(selected.value.sourceEvidence.reviewAfter).toLocaleString() }}，这是本站复核时间，不是招聘截止时间。</p></template>
        <p>以下为公开信息整理摘要，能力要点供核对；完整职位描述请查看官方来源。</p>
      </section>
      <a v-if="selected.value.sourceUrl" :href="selected.value.sourceUrl" target="_blank" rel="noopener noreferrer">查看原始来源</a>
      <details v-if="selected.value.rawJd"><summary>{{ selected.value.sourceEvidence ? '查看采集整理摘要' : '查看 JD 原文' }}</summary><p class="text">{{ selected.value.rawJd }}</p></details>
      <div class="actions"><button :disabled="busy || !canMatch" :title="matchingMessage" @click="match">分析匹配</button><button :disabled="busy || !signedIn" @click="latest">最近分析</button><button :disabled="busy || !signedIn" @click="select">保存为岗位目标</button></div>
      <p>保存目标后，可以前往简历工作台，选用已确认经历创建定向简历。</p>
      <TargetSavedNotice :id="snapshotId" :title="selected.value.title" />
      <MatchResultPanel :view="view" @supplement="router.push('/profile')" />
    </section><p v-else>点击左侧岗位名称，查看完整要求和可执行的下一步。</p></div>
  </section>
</template>
<style scoped>
nav, .actions, .pagination { display: flex; gap: 12px; flex-wrap: wrap; margin: 16px 0; align-items: center; }
.filters { display: flex; gap: 12px; flex-wrap: wrap; align-items: end; margin: 24px 0; padding: 0; border: 0; } label { display: grid; gap: 6px; }
.sr-label { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); } .flow { line-height: 1.9; padding-left: 24px; }
input, select, button { font: inherit; padding: 10px; border: 1px solid #acc5ba; border-radius: 6px; background: white; color: #244e3c; }
button { cursor: pointer; } button:disabled { opacity: .5; cursor: default; } .layout { display: grid; grid-template-columns: minmax(220px, 1fr) minmax(0, 2fr); gap: 24px; }
.job-card, .detail { padding: 20px; border: 1px solid #d9e4de; border-radius: 10px; margin-bottom: 12px; background: white; overflow-wrap: anywhere; }
.text { white-space: pre-wrap; line-height: 1.8; } [role="alert"] { color: #a03333; } code { overflow-wrap: anywhere; }
.source-note { color: #536963; font-size: 14px; line-height: 1.7; }
@media (max-width: 800px) { .layout { grid-template-columns: 1fr; } }
</style>
