<script setup lang="ts">
import { RouterLink, useRoute } from 'vue-router'
const route = useRoute()
defineProps<{ admin?: boolean; subnavigation?: boolean }>()
</script>
<template>
  <nav aria-label="岗位模块导航" class="jobs-nav" :class="{
    'jobs-subnavigation': subnavigation,
    'jobs-index-navigation': subnavigation && route.name === 'JobsPage',
  }">
    <div class="jobs-navigation-inner">
    <RouterLink to="/jobs" :class="{ 'is-position-active': route.path.startsWith('/jobs/positions/') }" :aria-current="route.path === '/jobs' || route.path.startsWith('/jobs/positions/') ? 'page' : undefined">职位</RouterLink>
    <RouterLink to="/jobs/jd">粘贴 JD 分析</RouterLink>
    <RouterLink to="/jobs/recruitment">公司</RouterLink>
    <RouterLink v-if="admin" to="/admin/jobs">管理岗位数据</RouterLink>
    </div>
  </nav>
</template>
<style scoped>
.jobs-nav { margin: 18px 0; }
.jobs-navigation-inner { display: flex; flex-wrap: wrap; gap: 12px; }
a { padding: 8px 12px; border: 1px solid #aac4b8; border-radius: 6px; color: #244e3c; background: white; text-decoration: none; }
a.router-link-exact-active { background: #244e3c; color: white; }
.jobs-subnavigation { position: sticky; top: 0; z-index: 20; flex-shrink: 0; width: 100%; margin: 0; background: #fff; border-bottom: 1px solid #dce5de; box-shadow: 0 2px 6px rgb(25 61 44 / 5%); }
.jobs-subnavigation .jobs-navigation-inner { align-items: center; flex-wrap: nowrap; gap: 28px; max-width: 1440px; margin: 0 auto; padding: 0 32px; overflow-x: auto; }
.jobs-subnavigation a { flex-shrink: 0; padding: 16px 2px 13px; border: 0; border-bottom: 3px solid transparent; border-radius: 0; background: transparent; color: #657b6c; font-size: 14px; white-space: nowrap; }
.jobs-subnavigation a:hover { color: #1d6b50; }
.jobs-subnavigation a.router-link-exact-active,.jobs-subnavigation a.is-position-active { border-bottom-color: #1d6b50; color: #1d6b50; font-weight: 600; }
@media(max-width:800px) { .jobs-subnavigation .jobs-navigation-inner { padding: 0 24px; } }
@media(max-width:600px) { .jobs-subnavigation .jobs-navigation-inner { gap: 24px; padding: 0 16px; } .jobs-subnavigation a { padding-top: 14px; padding-bottom: 11px; font-size: 13px; } }
.jobs-index-navigation {
  top: 8px;
  width: fit-content;
  margin: 15px 0 0 calc((100% - min(92vw, 1360px)) / 2);
  border: 1px solid #ffffffdc;
  border-radius: 24px;
  background: linear-gradient(115deg, #f5faffd9, #e0eeffcf);
  box-shadow: inset 0 1px 1px #fff, 0 2px 7px #628ab313;
  -webkit-backdrop-filter: blur(14px);
  backdrop-filter: blur(14px);
}
.jobs-index-navigation .jobs-navigation-inner {
  padding: 3px;
  gap: 2px;
}
.jobs-index-navigation a {
  display: inline-flex;
  align-items: center;
  min-height: 29px;
  padding: 4px 17px;
  border: 0;
  border-radius: 20px;
  color: #415a72;
  font-size: 13px;
}
.jobs-index-navigation a:hover { background: #ffffff85; color: #214ca6; }
.jobs-index-navigation a.router-link-exact-active { background: #fffffff2; color: #1c50bc; box-shadow: 0 1px 5px #577a9b29; }
.jobs-index-navigation a:focus-visible { outline: 2px solid #285fda; outline-offset: -2px; }
</style>
