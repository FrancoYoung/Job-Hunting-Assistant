<script setup lang="ts">
import { RouterLink, useRoute } from 'vue-router'
const route = useRoute()
defineProps<{ admin?: boolean; subnavigation?: boolean }>()
</script>
<template>
  <nav aria-label="岗位模块导航" class="jobs-nav" :class="{ 'jobs-subnavigation': subnavigation }">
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
</style>
