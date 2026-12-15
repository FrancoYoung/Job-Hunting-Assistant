<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { CompanyLogo, getCompanyProfile, getMarketHome, type MarketHome } from '@/modules/jobs'
import { CommunityHighlights } from '@/modules/profile'
import MarketCompanyCarousel from '../components/MarketCompanyCarousel.vue'
import MarketFooter from '../components/MarketFooter.vue'
import './market-home.css'
import '@/styles/hero-scenery.css'

const router = useRouter()
const market = ref<MarketHome>()
const loading = ref(true)
const error = ref(false)
const keyword = ref('')
const city = ref('')

async function load() {
  loading.value = true
  error.value = false
  try {
    market.value = await getMarketHome()
  } catch {
    error.value = true
  } finally {
    loading.value = false
  }
}
function search() {
  void router.push({ path: '/jobs', query: { keyword: keyword.value.trim() || undefined, city: city.value || undefined } })
}
onMounted(load)
</script>
<template>
  <div class="market-home">
    <section class="market-hero" aria-labelledby="market-title">
      <div class="hero-scenery" aria-hidden="true"></div>
      <div class="market-frame hero-grid">
        <div class="market-discover">
          <h1 id="market-title" tabindex="-1">看看哪些企业<br>正在招人</h1>
          <p class="market-subtitle">整理真实经历、匹配目标岗位，并用 AI 定向优化和导出专业校招简历。</p>
          <form class="market-search glass-surface" role="search" aria-label="招聘职位" @submit.prevent="search">
            <label class="market-city">
              <i class="pin-icon" aria-hidden="true"></i>
              <select v-model="city" aria-label="工作城市"><option value="">全国</option><option v-for="name in market?.cities" :key="name" :value="name">{{ name }}</option></select>
            </label>
            <label class="market-keyword"><i class="search-icon" aria-hidden="true"></i><input v-model="keyword" type="search" maxlength="100" placeholder="搜索职位或企业" aria-label="搜索职位或企业"></label>
            <button type="submit">搜索</button>
          </form>
          <div class="market-quick-actions">
            <RouterLink class="journey-cta" to="/journey">开启四步求职向导 <span aria-hidden="true">→</span></RouterLink>
            <RouterLink class="secondary-cta" to="/profile/import">导入现有简历</RouterLink>
            <RouterLink class="secondary-cta" to="/jobs/jd">粘贴 JD 匹配</RouterLink>
          </div>
          <nav v-if="market?.categories.length" class="market-categories" aria-label="按职业方向浏览">
            <RouterLink v-for="category in market.categories.slice(0, 3)" :key="category.id" :to="{ path: '/jobs', query: { categoryId: category.id, city: city || undefined } }">{{ category.name }}</RouterLink>
          </nav>
        </div>
        <MarketCompanyCarousel :companies="market?.companies ?? []">
          <p class="market-status" role="status">{{ loading ? '正在读取企业…' : error ? '企业信息暂时无法读取' : '暂无在招企业' }}</p>
        </MarketCompanyCarousel>
      </div>
    </section>
    <section class="market-list market-frame" aria-labelledby="market-jobs-title">
      <header class="market-list-head"><h2 id="market-jobs-title">浏览职位</h2><RouterLink to="/jobs">全部职位 <span aria-hidden="true">→</span></RouterLink></header>
      <div v-if="market?.jobs.length" class="market-jobs">
        <RouterLink v-for="job in market.jobs" :key="job.id" class="market-job glass-surface" :to="{ name: 'JobDetailPage', params: { id: job.id } }">
          <div class="job-employer"><CompanyLogo v-if="job.company" :name="job.company" :brand="getCompanyProfile(job.company)?.logo" /><span>{{ job.company || '企业未注明' }}</span></div>
          <h3 :title="job.title">{{ job.title }}</h3>
          <div class="job-tags"><span v-if="job.cities.length" :title="job.cities.join('、')"><i class="pin-icon" aria-hidden="true"></i>{{ job.cities.length > 2 ? job.cities.slice(0, 2).join('、') + '等' : job.cities.join('、') }}</span><span v-if="job.employmentType"><i class="case-icon" aria-hidden="true"></i>{{ job.employmentType }}</span></div>
        </RouterLink>
      </div>
      <div v-else class="market-status jobs-status" role="status"><span>{{ loading ? '正在读取职位…' : error ? '招聘信息暂时无法读取。' : '当前暂无可浏览的职位。' }}</span><button v-if="error" type="button" @click="load">重新加载</button></div>
    </section>
    <CommunityHighlights />
    <MarketFooter :market="market" />
  </div>
</template>
