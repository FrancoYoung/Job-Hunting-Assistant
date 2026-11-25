<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAccountSession } from '@/modules/account'
import * as api from '../api/business'
import PositionIndex from '../components/PositionIndex.vue'
import '@/styles/hero-scenery.css'
import { previewCategories, previewPositions } from '../model/positionPreview'
import { recruitmentFilters, recruitmentQuery, useRecruitmentCatalog } from '../model/recruitmentCatalog'
import { useJobsAvailability } from '../model/useJobsAvailability'

const route = useRoute()
const router = useRouter()
const account = useAccountSession()
const { capabilities, checking, availabilityError, signedIn, isAdmin, matchingMessage, canMatch, refreshAvailability } = useJobsAvailability()
const catalog = useRecruitmentCatalog(api)
const preview = computed(() => route.query.preview === '1')
const filters = computed(() => recruitmentFilters(route.query))
const form = reactive(recruitmentFilters(route.query))
const activeFilters = computed(() => Boolean(filters.value.keyword || filters.value.city || filters.value.education || filters.value.categoryId))
const searchInput = ref<HTMLInputElement | null>(null)
const resultsHeading = ref<HTMLElement | null>(null)
const liveCategories = ref<api.Resource<api.Category>[]>([])
const categoryError = ref('')
const categories = computed(() => preview.value ? previewCategories : liveCategories.value)
const categoryNames = computed(() => new Map(categories.value.map(category => [category.id, category.value.name])))
const exampleResults = computed(() => preview.value ? previewPositions(filters.value) : null)
const items = computed(() => exampleResults.value?.items ?? catalog.items.value)
const total = computed(() => exampleResults.value?.total ?? catalog.total.value)
const loading = computed(() => !preview.value && catalog.loading.value)
const error = computed(() => preview.value ? '' : catalog.error.value)
const recommended = computed(() => !preview.value && catalog.mode.value === 'recommended')
const matchStatus = computed(() => {
  if (checking.value) return '正在检查个人经历与匹配服务…'
  if (availabilityError.value) return availabilityError.value
  if (!signedIn.value) return '登录并确认个人经历后，可以查看适合你的职位。'
  return matchingMessage.value || '经历已就绪，可以开始匹配。'
})
let metadataSerial = 0

async function metadata() {
  const ticket = ++metadataSerial
  categoryError.value = ''
  try {
    const result = await api.categories()
    if (ticket === metadataSerial) liveCategories.value = result
  } catch {
    if (ticket === metadataSerial) categoryError.value = '岗位分类暂时无法读取。'
  }
}
function loadPositions(match = false) {
  if (!preview.value) void catalog.load(filters.value, match)
}
function syncRoute() {
  if (route.path !== '/jobs') return
  Object.assign(form, filters.value)
  if (preview.value) catalog.cancel()
  else loadPositions()
}
function syncCategories() {
  if (route.path !== '/jobs') return
  if (!preview.value) void metadata()
  else { metadataSerial++; categoryError.value = '' }
}
async function search(page = 1, criteria = form) {
  const next = recruitmentFilters({ ...criteria, page: String(page) })
  const query = recruitmentQuery(next)
  if (preview.value) query.preview = '1'
  if (router.resolve({ path: '/jobs', query }).fullPath === route.fullPath) loadPositions()
  else await router.push({ path: '/jobs', query })
}
async function changePage(page: number) {
  await search(page, filters.value)
  resultsHeading.value?.focus({ preventScroll: true })
  resultsHeading.value?.scrollIntoView({ block: 'start' })
}
function reset() {
  Object.assign(form, { keyword: '', city: '', education: '', categoryId: '' })
  void search()
}
function refresh() {
  loadPositions(recommended.value)
  if (categoryError.value) void metadata()
}
function recommend() {
  if (canMatch.value && !loading.value) loadPositions(true)
}
function focusSearch(event: KeyboardEvent) {
  const target = event.target
  if (event.key !== '/' || event.isComposing || event.defaultPrevented || event.altKey || event.ctrlKey || event.metaKey ||
      (target instanceof Element && target.closest('input, textarea, select, [contenteditable], [role="dialog"]'))) return
  event.preventDefault()
  searchInput.value?.focus()
}
watch(() => route.fullPath, syncRoute)
watch(preview, syncCategories)
watch(account.epoch, () => { catalog.cancel(); loadPositions() })
onMounted(() => {
  syncRoute()
  syncCategories()
  window.addEventListener('keydown', focusSearch)
})
onBeforeUnmount(() => {
  metadataSerial++
  catalog.cancel()
  window.removeEventListener('keydown', focusSearch)
})
</script>
<template>
  <section class="opportunities" aria-labelledby="positions-title">
    <header class="board-cover">
      <div class="hero-scenery" aria-hidden="true"></div>
      <div class="board-frame cover-grid">
        <div class="cover-search">
          <h1 id="positions-title">找岗位</h1>
          <p class="cover-description">按城市、岗位方向和学历，查找实习与校招职位。</p>
          <form class="board-search" aria-label="搜索和筛选职位" @submit.prevent="search()">
            <div class="search-box">
              <span class="magnifier" aria-hidden="true"></span>
              <label class="sr-label" for="position-search">搜索岗位或公司</label>
              <input id="position-search" ref="searchInput" v-model="form.keyword" type="search" maxlength="100" placeholder="搜索岗位或公司名称" aria-keyshortcuts="/">
              <kbd v-if="!form.keyword" aria-hidden="true">/</kbd>
              <button class="search-action" type="submit" :disabled="loading">搜索</button>
            </div>
            <div class="filter-strip">
              <span class="filter-label"><span class="sliders" aria-hidden="true"></span>筛选</span>
              <label class="filter-select" :class="{ chosen: form.categoryId }">
                <span class="sr-label">岗位分类</span><select v-model="form.categoryId" :disabled="!!categoryError" @change="search()"><option value="">全部方向</option><option v-for="category in categories" :key="category.id" :value="category.id">{{ category.value.name }}</option></select>
              </label>
              <label class="city-field" :class="{ chosen: form.city }"><span class="sr-label">城市</span><input v-model="form.city" maxlength="100" placeholder="输入城市" @change="search()"></label>
              <label class="filter-select" :class="{ chosen: form.education }">
                <span class="sr-label">学历</span><select v-model="form.education" @change="search()"><option value="">全部学历</option><option>大专</option><option>本科</option><option>硕士</option><option>博士</option></select>
              </label>
              <button v-if="activeFilters || form.keyword || form.city" class="text-button reset" type="button" @click="reset">清除筛选</button>
            </div>
            <p v-if="categoryError" class="category-error" role="alert">{{ categoryError }} <button class="text-button" type="button" @click="metadata">重试</button></p>
          </form>
        </div>

        <aside class="match-card" aria-label="岗位 AI 服务">
          <h2><span class="match-icon" aria-hidden="true">✧</span>岗位匹配</h2>
          <template v-if="preview">
            <p class="match-status">当前展示示例职位，匹配时使用招聘库中的职位。</p>
            <RouterLink class="account-link" :to="signedIn ? '/profile' : { path: '/account', query: { redirect: '/jobs' } }">{{ signedIn ? '查看我的经历' : '登录后匹配' }} <span aria-hidden="true">→</span></RouterLink>
          </template>
          <template v-else>
            <p class="match-status" role="status">{{ matchStatus }}</p>
            <p v-if="capabilities?.storage === 'LOCAL_VOLATILE'" class="match-status">当前使用临时存储，重启后数据会清空。</p>
            <div class="match-actions">
              <button class="rail-action" type="button" :disabled="!canMatch || loading" :title="matchingMessage" @click="recommend">根据我的经历推荐</button>
              <RouterLink class="account-link" :to="signedIn ? '/profile' : { path: '/account', query: { redirect: route.fullPath } }">{{ signedIn ? '查看个人经历' : '登录后继续' }} <span aria-hidden="true">→</span></RouterLink>
              <button class="refresh-state" type="button" aria-label="刷新功能状态" title="刷新功能状态" :disabled="checking" @click="refreshAvailability">↻</button>
            </div>
          </template>
          <div class="jd-entry"><span>已有岗位描述？</span><RouterLink to="/jobs/jd">粘贴 JD 分析 <span aria-hidden="true">↗</span></RouterLink></div>
        </aside>
      </div>
    </header>

    <section class="results board-frame" aria-labelledby="index-title">
      <header class="results-top">
        <div class="index-heading">
          <h2 id="index-title" ref="resultsHeading" tabindex="-1">职位列表</h2>
          <span v-if="!loading && !error" class="result-count" role="status">{{ preview ? `${total} 个示例职位` : `${total} 个职位` }}</span>
        </div>
        <div class="results-actions">
          <div v-if="!preview" class="sort-options" role="group" aria-label="职位排序">
            <button type="button" :aria-pressed="!recommended" :disabled="loading" @click="loadPositions()">最近更新</button>
            <button type="button" :aria-pressed="recommended" :disabled="!canMatch || loading" :title="matchingMessage" @click="recommend">为我推荐</button>
          </div>
          <RouterLink v-if="preview" class="source-link" to="/jobs">查看真实职位 <span aria-hidden="true">↗</span></RouterLink>
          <button v-else class="text-button" type="button" :disabled="loading" @click="refresh">刷新列表</button>
          <RouterLink v-if="isAdmin" class="source-link" to="/admin/jobs">管理招聘职位</RouterLink>
        </div>
      </header>
      <p v-if="recommended && !error" class="ranking-note">根据已确认经历排序，最多分析前 100 个候选职位。匹配度不代表录用概率。</p>
      <div v-if="error" class="list-message" role="alert"><h3>职位加载失败</h3><p>{{ error }}</p><button class="quiet-action" type="button" @click="refresh">重新加载</button></div>
      <div v-else-if="loading" class="list-message" role="status"><p>正在查找招聘职位…</p></div>
      <div v-else-if="!items.length" class="list-message" role="status">
        <h3>{{ total ? '本页没有职位' : activeFilters ? '没有符合条件的职位' : '暂时没有可浏览的招聘职位' }}</h3>
        <p>{{ total ? '返回第一页继续浏览。' : activeFilters ? '可以试试只保留城市，或者换一个岗位关键词。' : '你可以先浏览示例岗位，或粘贴已有的招聘描述开始分析。' }}</p>
        <button v-if="total" class="quiet-action" type="button" @click="changePage(1)">返回第一页</button>
        <button v-else-if="activeFilters" class="quiet-action" type="button" @click="reset">清除筛选</button>
        <RouterLink v-else-if="!preview" class="quiet-action" to="/jobs?preview=1">浏览示例岗位 <span aria-hidden="true">→</span></RouterLink>
      </div>
      <PositionIndex v-else :items="items" :categories="categoryNames" :ranked="preview ? null : catalog.ranked.value" :return-to="route.fullPath" :preview="preview" />
      <nav v-if="items.length && !recommended && total > 20" class="board-pagination" aria-label="职位分页">
        <button type="button" class="quiet-action" :disabled="filters.page <= 1" @click="changePage(filters.page - 1)">上一页</button>
        <span>第 {{ filters.page }} / {{ Math.ceil(total / 20) }} 页</span>
        <button type="button" class="quiet-action" :disabled="filters.page * 20 >= total" @click="changePage(filters.page + 1)">下一页</button>
      </nav>
    </section>
  </section>
</template>
<style scoped src="./jobsIndex.css"></style>
