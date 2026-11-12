<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAccountSession } from '@/modules/account'
import * as api from '../api/business'
import RecruitmentCard from '../components/RecruitmentCard.vue'
import JobsAvailabilityNotice from '../components/JobsAvailabilityNotice.vue'
import { useJobsAvailability } from '../model/useJobsAvailability'
import { recruitmentFilters, recruitmentQuery, useRecruitmentCatalog } from '../model/recruitmentCatalog'
const route = useRoute(), router = useRouter(), account = useAccountSession()
const { capabilities, checking, availabilityError, signedIn, isAdmin, matchingMessage, canMatch, refreshAvailability } = useJobsAvailability()
const catalog = useRecruitmentCatalog(api)
const { items, total, ranked, loading, error, mode } = catalog
const filters = computed(() => recruitmentFilters(route.query))
const form = reactive({ keyword: '', city: '', education: '', categoryId: '' })
const categories = ref<api.Resource<api.Category>[]>([]), categoryError = ref('')
const categoryNames = computed(() => new Map(categories.value.map(c => [c.id, c.value.name])))
const filtered = computed(() => !!(filters.value.keyword || filters.value.city || filters.value.education || filters.value.categoryId))
let metadataSerial = 0
async function metadata() {
  const ticket = ++metadataSerial; categoryError.value = ''
  try { const result = await api.categories(); if (ticket === metadataSerial) categories.value = result }
  catch { if (ticket === metadataSerial) categoryError.value = '岗位分类暂时无法读取，可刷新重试。' }
}
async function search(page = 1) {
  const query = recruitmentQuery(recruitmentFilters({ ...form, page: String(page) }))
  if (JSON.stringify(query) === JSON.stringify(recruitmentQuery(filters.value))) await catalog.load(filters.value)
  else await router.push({ path: '/jobs', query })
}
async function reset() { if (!Object.keys(route.query).length) { Object.assign(form, { keyword: '', city: '', education: '', categoryId: '' }); await catalog.load(filters.value) } else await router.push('/jobs') }
function refresh() { void catalog.load(filters.value, mode.value === 'recommended'); if (categoryError.value) void metadata() }
function recommend() { if (canMatch.value && !loading.value) void catalog.load(filters.value, true) }
watch(() => route.fullPath, () => { Object.assign(form, filters.value); void catalog.load(filters.value) })
watch(account.epoch, () => { catalog.cancel(); void catalog.load(filters.value) })
onMounted(() => { Object.assign(form, filters.value); void metadata(); void catalog.load(filters.value) })
onBeforeUnmount(() => { metadataSerial++; catalog.cancel() })
</script>
<template>
  <section class="job-board" aria-labelledby="positions-title">
    <div class="board-main">
      <header class="board-heading"><p class="board-eyebrow">找岗位</p><h1 id="positions-title">找到适合你的实习和校招机会</h1><p>先浏览职位或粘贴自己的 JD，再决定是否保存为求职目标。</p></header>
      <form class="search-panel" aria-label="搜索和筛选职位" @submit.prevent="search()">
        <div class="search-line"><label class="visually-hidden" for="position-search">公司或职位名称</label><input id="position-search" v-model="form.keyword" maxlength="100" placeholder="输入公司或职位名称搜索"><button class="search-button" type="submit" :disabled="loading">{{ loading ? '搜索中…' : '搜索' }}</button></div>
        <div class="filter-line"><label>岗位分类<select v-model="form.categoryId" :disabled="!!categoryError" @change="search()"><option value="">全部职位</option><option v-for="category in categories" :key="category.id" :value="category.id">{{ category.value.name }}</option></select></label><label>城市<input v-model="form.city" maxlength="100" placeholder="全部城市"></label><label>学历<select v-model="form.education" @change="search()"><option value="">全部学历</option><option>大专</option><option>本科</option><option>硕士</option><option>博士</option></select></label><button class="reset-button" type="button" @click="reset">重置</button></div>
        <p v-if="categoryError" class="board-error" role="alert">{{ categoryError }} <button type="button" @click="metadata">重试</button></p>
      </form>
      <div class="results-toolbar"><nav aria-label="职位排序"><button type="button" :class="{ active: mode === 'recommended' }" :aria-pressed="mode === 'recommended'" :disabled="!canMatch || loading" :title="matchingMessage || '根据已确认经历匹配职位'" @click="recommend">推荐</button><button type="button" :class="{ active: mode === 'latest' }" :aria-pressed="mode === 'latest'" :disabled="loading" @click="catalog.load(filters)">最新</button></nav><div class="result-count"><span v-if="!loading && !error">共 {{ total }} 个职位</span><button type="button" :disabled="loading" @click="refresh">刷新列表</button></div></div>
      <p v-if="mode === 'recommended' && !error" class="ranking-note">根据已确认经历排序，最多分析前 100 个候选职位。匹配度不代表录用概率。</p>
      <div v-if="error" class="list-message" role="alert"><h2>职位加载失败</h2><p>{{ error }}</p><button type="button" @click="refresh">重新加载</button></div>
      <div v-else-if="loading" class="list-message" role="status"><p>正在查找招聘职位…</p></div>
      <div v-else-if="!items.length" class="list-message" role="status"><h2>{{ filtered ? '没有符合条件的职位' : '暂时没有可浏览的招聘职位' }}</h2><p>{{ filtered ? '换个关键词或调整筛选条件，再试一次。' : '招聘职位发布后会显示在这里。你也可以粘贴已有的岗位 JD，核对后设为求职目标。' }}</p><button v-if="filtered" type="button" @click="reset">清除筛选</button><RouterLink v-else to="/jobs/jd">粘贴 JD 分析</RouterLink></div>
      <div v-else class="position-list" aria-label="招聘职位列表"><RecruitmentCard v-for="item in items" :key="item.id" :item="item" :category="categoryNames.get(item.value.categoryId)" :return-to="route.fullPath" :score="ranked?.find(r => r.posting.id === item.id)?.match.score" /></div>
      <nav v-if="!loading && !error && mode === 'latest' && total > 20" class="board-pagination" aria-label="职位分页"><button type="button" :disabled="filters.page <= 1" @click="search(filters.page - 1)">上一页</button><span>第 {{ filters.page }} / {{ Math.ceil(total / 20) }} 页</span><button type="button" :disabled="filters.page * 20 >= total" @click="search(filters.page + 1)">下一页</button></nav>
    </div>
    <aside class="board-sidebar"><section class="ai-service-card"><h2>岗位 AI 服务</h2><p class="sidebar-intro">根据真实经历，了解你与岗位的匹配情况。</p><JobsAvailabilityNotice :signed-in="signedIn" :checking="checking" :message="matchingMessage" :error="availabilityError" :storage="capabilities?.storage" @refresh="refreshAvailability" /><button class="recommend-button" type="button" :disabled="!canMatch || loading" :title="matchingMessage" @click="recommend">根据我的经历推荐</button><p class="sidebar-footnote">选择具体职位后，可查看岗位要求、匹配经历或保存为简历目标。</p></section><section class="board-help"><h2>已有心仪岗位？</h2><p>粘贴招聘描述，核对核心要求与加分项。</p><RouterLink to="/jobs/jd">粘贴 JD 分析</RouterLink><RouterLink v-if="isAdmin" to="/admin/jobs">管理招聘职位</RouterLink></section></aside>
  </section>
</template>
<style scoped src="../recruitment.css"></style>
