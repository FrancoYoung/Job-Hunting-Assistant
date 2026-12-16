<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAccountSession } from '@/modules/account'
import * as api from '../api/business'
import PositionIndex from '../components/PositionIndex.vue'
import '@/styles/hero-scenery.css'
import { previewCategories, previewPositions } from '../model/positionPreview'
import { recruitmentFilters, recruitmentQuery, useRecruitmentCatalog, type RecruitmentFilters } from '../model/recruitmentCatalog'
import { useJobsAvailability } from '../model/useJobsAvailability'

const route = useRoute()
const router = useRouter()
const account = useAccountSession()
const { capabilities, profileStatus, checking, signedIn, isAdmin, recommendationMessage, canRecommend, refreshAvailability } = useJobsAvailability()
const catalog = useRecruitmentCatalog(api)
const preview = computed(() => route.query.preview === '1')
const filters = computed(() => recruitmentFilters(route.query))
const form = reactive({ ...recruitmentFilters(route.query), employmentType: recruitmentFilters(route.query).employmentType ?? '' })
const activeFilters = computed(() => Boolean(filters.value.keyword || filters.value.city || filters.value.education || filters.value.categoryId || filters.value.employmentType))
const hotCities = ['北京', '上海', '深圳', '杭州', '广州', '成都', '南京', '武汉', '苏州', '西安', '天津', '重庆', '厦门', '合肥', '长沙']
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
const recommended = computed(() => !preview.value && route.query.sort === 'recommended')
const matchStatus = computed(() => {
  if (checking.value) return '正在检查个人经历…'
  if (recommendationMessage.value) return recommendationMessage.value
  if (profileStatus.value === 'EMPTY') return '你可以先看符合求职偏好或值得探索的职位，确认经历后会优先展示有依据的推荐。'
  return '优先推荐与你的已确认经历匹配的职位，也可以看看其他机会。'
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
function loadPositions() {
  if (route.path !== '/jobs' || preview.value || (recommended.value && !canRecommend.value)) {
    catalog.cancel()
    return
  }
  void catalog.load(filters.value, recommended.value)
}
function syncRoute() {
  if (route.path !== '/jobs') return
  Object.assign(form, { employmentType: '', ...filters.value })
  loadPositions()
}
function syncCategories() {
  if (route.path !== '/jobs') return
  if (!preview.value) void metadata()
  else { metadataSerial++; categoryError.value = '' }
}
async function search(page = 1, criteria: RecruitmentFilters = form, wantsRecommendations = recommended.value) {
  const next = recruitmentFilters({ ...criteria, page: String(page) })
  const query = recruitmentQuery(next)
  if (preview.value) query.preview = '1'
  else if (wantsRecommendations) query.sort = 'recommended'
  if (router.resolve({ path: '/jobs', query }).fullPath === route.fullPath) loadPositions()
  else await router.push({ path: '/jobs', query })
}
async function changePage(page: number) {
  await search(page, filters.value)
  resultsHeading.value?.focus({ preventScroll: true })
  resultsHeading.value?.scrollIntoView({ block: 'start' })
}
function reset() {
  Object.assign(form, { keyword: '', city: '', education: '', categoryId: '', employmentType: '' })
  void search()
}
function refresh() {
  loadPositions()
  if (categoryError.value) void metadata()
}
async function recommend() {
  if (!canRecommend.value || loading.value) return
  await search(1, filters.value, true)
  resultsHeading.value?.focus({ preventScroll: true })
  resultsHeading.value?.scrollIntoView({ block: 'start' })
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
watch(canRecommend, () => { if (recommended.value) loadPositions() })
watch(account.epoch, () => {
  catalog.cancel()
  if (!recommended.value) loadPositions()
})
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
              <label class="filter-select" :class="{ chosen: form.employmentType }">
                <span class="sr-label">招聘类型</span><select v-model="form.employmentType" @change="search()"><option value="">全部类型</option><option value="实习">实习生</option><option value="校招">应届校招</option></select>
              </label>
              <label class="city-field" :class="{ chosen: form.city }"><span class="sr-label">城市</span><input v-model="form.city" list="jobs-city-suggestions" maxlength="100" placeholder="选择或输入城市" @change="search()"><datalist id="jobs-city-suggestions"><option v-for="c in hotCities" :key="c" :value="c" /></datalist></label>
              <label class="filter-select" :class="{ chosen: form.education }">
                <span class="sr-label">学历</span><select v-model="form.education" @change="search()"><option value="">全部学历</option><option>大专</option><option>本科</option><option>硕士</option><option>博士</option></select>
              </label>
              <button v-if="activeFilters || form.keyword || form.city" class="text-button reset" type="button" @click="reset">清除筛选</button>
            </div>
            <p v-if="categoryError" class="category-error" role="alert">{{ categoryError }} <button class="text-button" type="button" @click="metadata">重试</button></p>
          </form>
        </div>

        <aside class="match-card" aria-label="岗位推荐">
          <h2><span class="match-icon" aria-hidden="true">✧</span>岗位推荐</h2>
          <template v-if="preview">
            <p class="match-status">当前展示示例职位，匹配时使用招聘库中的职位。</p>
            <RouterLink class="account-link" :to="signedIn ? '/profile' : { path: '/account', query: { redirect: '/jobs' } }">{{ signedIn ? '查看我的经历' : '登录后匹配' }} <span aria-hidden="true">→</span></RouterLink>
          </template>
          <template v-else>
            <p class="match-status" role="status">{{ matchStatus }}</p>
            <p v-if="capabilities?.storage === 'LOCAL_VOLATILE'" class="match-status">当前为临时演示环境。</p>
            <div class="match-actions">
              <button class="rail-action" type="button" :disabled="!canRecommend || loading" @click="recommend">根据我的经历推荐</button>
              <RouterLink class="account-link" :to="signedIn ? '/profile' : { path: '/account', query: { redirect: route.fullPath } }">{{ signedIn ? profileStatus === 'EMPTY' ? '补充并确认经历' : '查看个人经历' : '登录后继续' }} <span aria-hidden="true">→</span></RouterLink>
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
          <h2 id="index-title" ref="resultsHeading" tabindex="-1">{{ recommended ? '为你推荐的职位' : '职位列表' }}</h2>
          <span v-if="!loading && !error && (!recommended || canRecommend)" class="result-count" role="status">{{ preview ? `${total} 个示例职位` : `${total} 个职位` }}</span>
        </div>
        <div class="results-actions">
          <div v-if="!preview" class="sort-options" role="group" aria-label="职位排序">
            <button type="button" :aria-pressed="!recommended" :disabled="loading" @click="search(1, filters, false)">最近更新</button>
            <button type="button" :aria-pressed="recommended" :disabled="!canRecommend || loading" @click="recommend">为我推荐</button>
          </div>
          <RouterLink v-if="preview" class="source-link" to="/jobs">查看真实职位 <span aria-hidden="true">↗</span></RouterLink>
          <button v-else-if="!recommended || canRecommend" class="text-button" type="button" :disabled="loading" @click="refresh">刷新列表</button>
          <RouterLink v-if="isAdmin" class="source-link" to="/admin/jobs">管理招聘职位</RouterLink>
        </div>
      </header>
      <p v-if="recommended && items.length" class="ranking-note">优先展示有经历依据的职位，其次展示符合求职偏好的职位和可探索的岗位。</p>
      <div v-if="recommended && !canRecommend" class="list-message" role="status">
        <p>{{ matchStatus }}</p>
        <RouterLink v-if="!checking && !signedIn" class="quiet-action" :to="{ path: '/account', query: { redirect: route.fullPath } }">登录后继续</RouterLink>
        <button v-else-if="!checking" class="quiet-action" type="button" @click="refreshAvailability">刷新功能状态</button>
      </div>
      <div v-else-if="error" class="list-message" role="alert"><h3>{{ recommended ? '暂时无法推荐职位' : '职位加载失败' }}</h3><p>{{ error }}</p><button class="quiet-action" type="button" @click="refresh">重新加载</button></div>
      <div v-else-if="loading" class="list-message" role="status"><p>{{ recommended ? '正在查找适合你的职位…' : '正在查找招聘职位…' }}</p></div>
      <div v-else-if="recommended && !items.length" class="list-message" role="status">
        <h3>{{ activeFilters ? '当前筛选下没有可推荐的职位' : '暂时没有可推荐的职位' }}</h3>
        <p>{{ activeFilters ? '可以放宽城市、学历或岗位方向等筛选条件。' : '你可以先浏览示例岗位，或分析已有的招聘描述。' }}</p>
        <button v-if="activeFilters" class="quiet-action" type="button" @click="reset">清除筛选</button>
        <RouterLink v-else class="quiet-action" to="/jobs?preview=1">浏览示例岗位 <span aria-hidden="true">↗</span></RouterLink>
      </div>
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
