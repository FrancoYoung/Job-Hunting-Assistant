<script setup lang="ts">
import { RouterLink } from 'vue-router'
import type { MarketHome } from '@/modules/jobs'
import { useJobJourney } from '../journey'

defineProps<{ market?: MarketHome }>()
const journey = useJobJourney()
const year = new Date().getFullYear()
</script>

<template>
  <section v-if="market && (market.cities.length || market.categories.length)" class="market-directory" aria-labelledby="market-directory-title">
    <div class="market-frame">
      <header class="directory-heading">
        <h2 id="market-directory-title">招聘索引</h2>
        <p>本站收录 <strong>{{ market.totalJobs }}</strong> 个职位<span aria-hidden="true"> · </span><strong>{{ market.totalCompanies }}</strong> 家企业</p>
      </header>
      <nav v-if="market.cities.length" class="directory-row" aria-labelledby="city-directory-title">
        <h3 id="city-directory-title">工作城市</h3>
        <ul><li v-for="city in market.cities" :key="city"><RouterLink :to="{ name: 'JobsPage', query: { city } }">{{ city }}招聘</RouterLink></li></ul>
      </nav>
      <nav v-if="market.categories.length" class="directory-row" aria-labelledby="category-directory-title">
        <h3 id="category-directory-title">岗位方向</h3>
        <ul><li v-for="category in market.categories" :key="category.id"><RouterLink :to="{ name: 'JobsPage', query: { categoryId: category.id } }">{{ category.name }}<span class="direction-count" :aria-label="category.jobCount + '个职位'">{{ category.jobCount }}</span></RouterLink></li></ul>
      </nav>
    </div>
  </section>

  <footer class="market-footer" aria-label="见机页脚">
    <div class="market-frame">
      <div class="footer-columns">
        <div class="footer-brand"><img src="@/shared/assets/jianji-logo.svg" width="152" height="52" alt="见机 JobHunting"></div>
        <nav aria-labelledby="footer-discover">
          <h2 id="footer-discover">找工作</h2>
          <RouterLink to="/jobs">浏览全部职位</RouterLink>
          <RouterLink to="/jobs/recruitment">按企业找职位</RouterLink>
          <RouterLink to="/jobs/jd">岗位描述分析</RouterLink>
        </nav>
        <nav aria-labelledby="footer-prepare">
          <h2 id="footer-prepare">求职准备</h2>
          <RouterLink to="/journey">{{ journey.state.value.active ? '继续求职准备' : '求职向导' }}</RouterLink>
          <RouterLink to="/profile">个人经历库</RouterLink>
          <RouterLink to="/resumes">我的简历</RouterLink>
        </nav>
        <nav aria-labelledby="footer-tools">
          <h2 id="footer-tools">简历工具</h2>
          <RouterLink to="/ai-tools">AI 简历优化</RouterLink>
          <RouterLink to="/ai-tools/translate">中英互译</RouterLink>
          <RouterLink to="/ai-tools/photo">证件照工具</RouterLink>
        </nav>
      </div>
      <div class="footer-base">
        <small>© {{ year }} 见机 JobHunting</small>
        <RouterLink to="/account">账号中心</RouterLink>
        <a href="#market-title">返回顶部 <span aria-hidden="true">↑</span></a>
      </div>
    </div>
  </footer>
</template>

<style scoped>
.market-directory {
  padding-block: 28px 38px;
  background: linear-gradient(110deg, #f7faffd9, #eef5ffbf);
  border-top: 1px solid #ffffffd9;
}
.directory-heading, .directory-row, .footer-base { display: flex; align-items: baseline; }
.directory-heading { justify-content: space-between; gap: 24px; margin-bottom: 13px; }
.directory-heading h2 { font-size: 24px; letter-spacing: -.04em; }
.directory-heading p { color: #536b83; font-size: 14px; }
.directory-heading strong { color: #243f5b; font-variant-numeric: tabular-nums; }
.directory-heading p span { margin-inline: 5px; }
.directory-row { gap: 28px; padding-block: 13px; }
.directory-row + .directory-row { border-top: 1px solid #dbe6f1; }
.directory-row h3 { flex: 0 0 82px; font-size: 15px; color: #2d4761; }
.directory-row ul { display: flex; flex-wrap: wrap; gap: 6px 32px; margin: 0; padding: 0; list-style: none; }
.directory-row a { display: inline-block; padding-block: 3px; color: #354f69; font-size: 15px; }
.direction-count { margin-left: 6px; font-size: 12px; color: #586e87; font-variant-numeric: tabular-nums; }
.directory-row a:hover { color: #164ed6; text-decoration: underline; text-underline-offset: 4px; }
.market-footer {
  color: #f5f9ff;
  background: radial-gradient(ellipse at 0% 0%, #203e5c, transparent 62%), #112b44;
  border-top: 1px solid #aec3d9;
}
.footer-columns {
  display: grid; grid-template-columns: 1.45fr repeat(3, 1fr);
  gap: 40px; padding-block: 42px 36px;
}
.footer-brand img { display: block; object-fit: contain; filter: brightness(0) invert(1); }
.footer-columns nav { display: flex; flex-direction: column; align-items: flex-start; gap: 8px; }
.footer-columns h2 { margin-bottom: 4px; font-size: 17px; color: #fff; }
.market-footer a { padding-block: 2px; color: #d1dfed; font-size: 14px; line-height: 1.55; }
.market-footer a:hover { color: #fff; text-decoration: underline; text-underline-offset: 4px; }
.market-footer a:focus-visible { outline-color: #a1ceff; }
.footer-base { gap: 28px; padding-block: 18px 22px; border-top: 1px solid #ffffff30; }
.footer-base small { margin-right: auto; font-size: 13px; color: #b8cada; }
.footer-base a { font-size: 13px; }
</style>
