<script setup lang="ts">
import { RouterLink, useRoute } from 'vue-router'
const route = useRoute()
defineProps<{ admin?: boolean; subnavigation?: boolean }>()
</script>
<template>
  <nav aria-label="岗位模块导航" class="jobs-nav" :class="{
    'jobs-subnavigation': subnavigation,
    'jobs-index-navigation': subnavigation && route.name === 'JobsPage',
    'with-management': admin,
  }">
    <div class="jobs-navigation-inner">
      <RouterLink to="/jobs" :aria-current="route.path === '/jobs' || route.path.startsWith('/jobs/positions/') ? 'page' : undefined">职位</RouterLink>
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
.jobs-subnavigation {
  position: sticky; top: 0; z-index: 20; flex-shrink: 0; width: 100%; margin: 0;
  border-bottom: 1px solid var(--glass-rim);
  background: linear-gradient(110deg, #f6fbffdb, #edf5ffbd);
  box-shadow: 0 2px 10px #526f990c;
  -webkit-backdrop-filter: var(--glass-blur); backdrop-filter: var(--glass-blur);
}
.jobs-subnavigation .jobs-navigation-inner {
  width: var(--header-frame); margin-inline: auto; align-items: center; flex-wrap: nowrap; gap: 28px;
}
.jobs-subnavigation a {
  flex-shrink: 0; padding: 12px 0 10px; border: 0; border-bottom: 2px solid transparent; border-radius: 0;
  color: #47617b; background: transparent; font-size: 14px; white-space: nowrap;
}
.jobs-subnavigation a:hover { color: var(--header-accent); }
.jobs-subnavigation a[aria-current="page"] { border-color: var(--header-accent); color: var(--header-accent); font-weight: 600; }
.jobs-subnavigation a:focus-visible { outline: 2px solid var(--header-accent); outline-offset: -2px; }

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
  width: auto;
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
@media (max-width: 440px) {
  .jobs-subnavigation.with-management .jobs-navigation-inner {
    width: 92vw; justify-content: space-between; gap: 1px;
  }
  .jobs-subnavigation.with-management a { font-size: clamp(12px, 3.4vw, 13px); }
  .jobs-index-navigation.with-management a { padding-inline: clamp(5px, 2vw, 10px); }
}
@media (prefers-reduced-transparency: reduce) {
  .jobs-subnavigation { background: #f1f7ff; }
}
</style>
