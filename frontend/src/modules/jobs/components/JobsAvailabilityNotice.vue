<script setup lang="ts">
import { RouterLink, useRoute } from 'vue-router'
defineProps<{ signedIn: boolean; checking: boolean; message: string; error: string; storage?: string }>()
defineEmits<{ refresh: [] }>()
const route = useRoute()
</script>
<template>
  <aside class="availability" aria-label="当前功能状态" aria-live="polite">
    <p v-if="checking">正在检查匹配所需的服务…</p>
    <p v-else-if="error" role="alert">{{ error }}</p>
    <p v-else>{{ message || '已确认经历与岗位 AI 服务可用，可以进行匹配。' }}</p>
    <p v-if="storage === 'LOCAL_VOLATILE'">当前为临时存储，重启后数据会清空。</p>
    <RouterLink v-if="!signedIn" :to="{ path: '/account', query: { redirect: route.fullPath } }">登录后继续</RouterLink>
    <RouterLink v-else to="/profile">查看个人经历</RouterLink>
    <button type="button" :disabled="checking" @click="$emit('refresh')">刷新功能状态</button>
  </aside>
</template>
<style scoped>
.availability {
  margin: 18px 0; padding: 12px 18px; border: 1px solid var(--detail-line, #d3e1d9); border-radius: 8px;
  background: var(--detail-wash, #edf5f0);
}
p { margin: 6px 0; line-height: 1.7; }
a { margin-right: 18px; color: var(--detail-accent, #245640); }
button {
  padding: 6px 10px; border: 1px solid var(--detail-line, #aac4b8); border-radius: 6px;
  color: var(--detail-accent, #244e3c); background: white; cursor: pointer; font: inherit;
}
.jobs-workspace .availability {
  display: flex; flex-wrap: wrap; align-items: center; gap: 8px 16px;
  margin: 14px 0; padding: 14px 16px; border-radius: 12px; color: var(--detail-muted); font-size: 13px;
}
.jobs-workspace .availability p { flex-basis: 100%; margin: 0; }
.jobs-workspace .availability a { margin: 0; text-underline-offset: 3px; }
.jobs-workspace .availability button { background: #f8fbffbf; border-radius: 8px; }
.jobs-workspace .availability button:hover:not(:disabled) { background: #fff; border-color: var(--detail-accent); }
.jobs-workspace .availability button:disabled { opacity: .65; cursor: wait; }
.jobs-workspace .availability [role="alert"] { color: #923f36; }
</style>
