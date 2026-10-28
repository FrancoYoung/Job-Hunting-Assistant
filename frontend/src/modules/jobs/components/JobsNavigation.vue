<script setup lang="ts">
import { RouterLink } from 'vue-router'
defineProps<{ admin?: boolean }>()
</script>
<template>
  <nav aria-label="岗位模块导航" class="jobs-nav">
    <RouterLink to="/jobs">了解岗位方向</RouterLink>
    <RouterLink to="/jobs/jd">粘贴 JD 分析</RouterLink>
    <RouterLink to="/jobs/recruitment">查找公司职位</RouterLink>
    <RouterLink v-if="admin" to="/admin/jobs">管理岗位数据</RouterLink>
  </nav>
</template>
<style scoped>
.jobs-nav { display: flex; flex-wrap: wrap; gap: 12px; margin: 18px 0; }
a { padding: 8px 12px; border: 1px solid #aac4b8; border-radius: 6px; color: #244e3c; background: white; text-decoration: none; }
a.router-link-exact-active { background: #244e3c; color: white; }
</style>
