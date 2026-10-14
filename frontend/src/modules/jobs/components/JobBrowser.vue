<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import * as api from '../api/business'
import type { MatchView } from '../model/matching'
import MatchResultPanel from './MatchResultPanel.vue'
const props = defineProps<{ kind: api.Kind }>()
const router = useRouter()
const items = ref<api.Resource<api.Posting>[]>([]), categories = ref<api.Resource<api.Category>[]>([]), directions = ref<api.Resource<api.Posting>[]>([])
const selected = ref<api.Resource<api.Posting> | null>(null)
const query = ref(''), city = ref(''), categoryId = ref(''), directionId = ref(''), page = ref(1), total = ref(0)
const loading = ref(false), busy = ref(false), error = ref(''), snapshotId = ref(''), storage = ref('')
const view = ref<MatchView>({ state: 'idle' }), ranked = ref<api.Recommendation[] | null>(null)
let sequence = 0
async function load() {
  const current = ++sequence; loading.value = true; error.value = ''; selected.value = null; ranked.value = null; snapshotId.value = ''; view.value = { state: 'idle' }
  try { const data = await api.listPostings(props.kind, { keyword: query.value, city: city.value, categoryId: categoryId.value, directionId: directionId.value, page: String(page.value), size: '20' }); if (current === sequence) { items.value = data.items; total.value = data.total } }
  catch (e) { if (current === sequence) { error.value = api.messageOf(e); items.value = []; total.value = 0 } }
  finally { if (current === sequence) loading.value = false }
}
function choose(item: api.Resource<api.Posting>) { selected.value = item; snapshotId.value = ''; view.value = { state: 'idle' } }
async function select() {
  if (!selected.value) return
  busy.value = true; error.value = ''
  try { snapshotId.value = (await api.selectTarget(props.kind === 'profiles' ? 'CATALOG' : 'RECRUITMENT', selected.value.id, selected.value.revision)).id }
  catch (e) { error.value = api.messageOf(e) } finally { busy.value = false }
}
async function match() {
  if (!selected.value) return
  busy.value = true; view.value = { state: 'loading' }; error.value = ''
  try {
    const snapshot = await api.selectTarget(props.kind === 'profiles' ? 'CATALOG' : 'RECRUITMENT', selected.value.id, selected.value.revision)
    snapshotId.value = snapshot.id
    const revision = await api.profileRevision(), result = await api.matchTarget(snapshot.id, revision.revision)
    view.value = { state: 'ready', result: result.value.result, stale: false }
  } catch (e) { view.value = { state: 'error', message: api.messageOf(e) } } finally { busy.value = false }
}
async function latest() {
  if (!selected.value) return
  busy.value = true; view.value = { state: 'loading' }
  try { const data = await api.latestMatch(props.kind === 'profiles' ? 'CATALOG' : 'RECRUITMENT', selected.value.id); view.value = { state: 'ready', result: data.assessment.value.result, stale: data.stale } }
  catch (e) { view.value = { state: 'error', message: api.messageOf(e) } } finally { busy.value = false }
}
async function recommend() {
  busy.value = true; error.value = ''; selected.value = null; snapshotId.value = ''; view.value = { state: 'idle' }
  try { const revision = await api.profileRevision(); ranked.value = await api.recommend(props.kind, revision.revision, city.value, directionId.value) }
  catch (e) { error.value = api.messageOf(e) } finally { busy.value = false }
}
onMounted(async () => {
  void load()
  const results = await Promise.allSettled([api.categories(), api.capabilities(), api.listPostings('profiles', { size: '100' })])
  if (results[0].status === 'fulfilled') categories.value = results[0].value
  if (results[1].status === 'fulfilled') storage.value = results[1].value.storage
  if (results[2].status === 'fulfilled') directions.value = results[2].value.items
})
watch(() => props.kind, () => { page.value = 1; void load() })
</script>
<template>
  <section><nav><RouterLink to="/jobs">岗位方向</RouterLink><RouterLink to="/jobs/jd">分析 JD</RouterLink><RouterLink to="/jobs/recruitment">真实职位</RouterLink></nav>
    <p v-if="storage === 'LOCAL_VOLATILE'" role="status">当前为本地临时存储，后端重启后数据会清空。长期保存请使用 MySQL 模式。</p>
    <form class="filters" @submit.prevent="page = 1; load()"><label>关键词<input v-model="query" maxlength="100" placeholder="岗位或公司"></label>
      <label v-if="kind === 'profiles'">分类<select v-model="categoryId"><option value="">全部分类</option><option v-for="c in categories" :key="c.id" :value="c.id">{{ c.value.name }}</option></select></label>
      <template v-else><label>岗位方向<select v-model="directionId"><option value="">全部方向</option><option v-for="d in directions" :key="d.id" :value="d.id">{{ d.value.title }}</option></select></label><label>城市<input v-model="city" placeholder="留空为不限"></label></template>
      <button :disabled="busy || loading" type="submit">筛选</button><button :disabled="busy || loading" type="button" @click="recommend">根据我的经历推荐</button>
    </form>
    <p v-if="error" role="alert">{{ error }}</p><p v-if="loading" role="status">正在加载岗位…</p>
    <div v-else class="layout"><section aria-label="岗位列表">
      <template v-if="ranked !== null"><p>依据已确认经历排序；学历、年级未知时保持待核对。当前最多分析前100个候选职位。</p>
        <article v-for="r in ranked" :key="r.posting.id" class="job-card"><button :disabled="busy" @click="choose(r.posting)">{{ r.posting.value.title }}</button><p>能力匹配：{{ r.match.score ?? '不可计算' }}</p><p v-for="c in r.conditions" :key="c.field">{{ c.field }}：{{ c.expected || '未说明' }} · {{ c.status === 'UNKNOWN' ? '待核对' : c.status === 'UNRESTRICTED' ? '不限' : c.status === 'MATCHED' ? '符合所选偏好' : '不符合' }}</p></article>
        <p v-if="!ranked.length">没有符合当前筛选条件的岗位。</p>
      </template>
      <template v-else><article v-for="item in items" :key="item.id" class="job-card"><button :disabled="busy" @click="choose(item)">{{ item.value.title }}</button><p>{{ item.value.company }}</p><p>{{ item.value.conditions?.city || '城市未说明' }}</p></article><p v-if="!items.length && !error">暂无岗位，请调整筛选条件或等待管理员发布。</p>
        <div class="pagination"><button :disabled="page <= 1 || busy" @click="page--; load()">上一页</button><span>第 {{ page }} 页 · 共 {{ total }} 条</span><button :disabled="page * 20 >= total || busy" @click="page++; load()">下一页</button></div>
      </template>
    </section>
    <section v-if="selected" class="detail"><h2>{{ selected.value.title }}</h2><p>{{ selected.value.company }}</p><p class="text">{{ selected.value.responsibilities }}</p>
      <ul><li v-for="r in selected.value.requirements" :key="r.id">{{ r.group === 'CORE' ? '核心' : '加分' }}：{{ r.label }}</li></ul>
      <p>学历：{{ selected.value.conditions?.education || '未说明' }} · 年级：{{ selected.value.conditions?.grade || '未说明' }}</p>
      <p>来源：{{ selected.value.source || '管理员维护' }} · 更新：{{ new Date(selected.updatedAt).toLocaleString() }}</p>
      <a v-if="selected.value.sourceUrl" :href="selected.value.sourceUrl" target="_blank" rel="noopener noreferrer">查看原始来源</a>
      <details v-if="selected.value.rawJd"><summary>查看 JD 原文</summary><p class="text">{{ selected.value.rawJd }}</p></details>
      <div class="actions"><button :disabled="busy" @click="match">分析匹配</button><button :disabled="busy" @click="latest">最近分析</button><button :disabled="busy" @click="select">选为简历目标</button></div>
      <p v-if="snapshotId" role="status">目标快照已保存：<code>{{ snapshotId }}</code>。简历生成由简历模块接入。</p>
      <MatchResultPanel :view="view" @supplement="router.push('/profile')" />
    </section><p v-else>选择一个岗位查看要求和匹配依据。</p></div>
  </section>
</template>
<style scoped>
nav, .actions, .pagination { display: flex; gap: 12px; flex-wrap: wrap; margin: 16px 0; align-items: center; }
.filters { display: flex; gap: 12px; flex-wrap: wrap; align-items: end; margin: 24px 0; } label { display: grid; gap: 6px; }
input, select, button { font: inherit; padding: 10px; border: 1px solid #acc5ba; border-radius: 6px; background: white; color: #244e3c; }
button { cursor: pointer; } button:disabled { opacity: .5; cursor: default; } .layout { display: grid; grid-template-columns: minmax(220px, 1fr) minmax(0, 2fr); gap: 24px; }
.job-card, .detail { padding: 20px; border: 1px solid #d9e4de; border-radius: 10px; margin-bottom: 12px; background: white; overflow-wrap: anywhere; }
.text { white-space: pre-wrap; line-height: 1.8; } [role="alert"] { color: #a03333; } code { overflow-wrap: anywhere; }
@media (max-width: 800px) { .layout { grid-template-columns: 1fr; } }
</style>
