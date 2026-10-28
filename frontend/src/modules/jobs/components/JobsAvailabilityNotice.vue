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
.availability { padding: 12px 18px; border: 1px solid #d3e1d9; border-radius: 8px; background: #edf5f0; margin: 18px 0; }
p { margin: 6px 0; line-height: 1.7; } a { color: #245640; margin-right: 18px; }
button { font: inherit; color: #244e3c; padding: 6px 10px; background: white; border: 1px solid #aac4b8; border-radius: 6px; cursor: pointer; }
</style>
