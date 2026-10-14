<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { request } from '@/shared/api/http'
import type { ModuleStatus } from '@/shared/types/module'
const props = defineProps<{ owner: string; title: string; description: string; endpoint: string; links: { to: string; title: string }[] }>()
const loading = ref(false)
const result = ref<ModuleStatus | null>(null)
const error = ref('')
async function check() {
  loading.value = true; error.value = ''; result.value = null
  try { result.value = await request<ModuleStatus>(props.endpoint) }
  catch (e) { error.value = e instanceof Error ? e.message : '连接失败' }
  finally { loading.value = false }
}
onMounted(check)
</script>
<template>
  <section>
    <span class="eyebrow">成员 {{ owner }} 负责</span><h1>{{ title }}</h1><p class="muted">{{ description }}</p>
    <div class="module-card"><h2>模块入口</h2><div class="entry-links"><RouterLink v-for="link in links" :key="link.to" :to="link.to">{{ link.title }} <span aria-hidden="true">↗</span></RouterLink></div></div>
    <div class="module-card"><div class="status-heading"><h2>前后端连接</h2><button class="primary-button" :disabled="loading" @click="check">{{ loading ? '检查中…' : '重新检查' }}</button></div>
      <p role="status" aria-live="polite">{{ loading ? '正在请求模块接口…' : error ? '尚未连接：' + error : result ? '已连接 · 成员 ' + result.owner + ' · 开发骨架' : '等待检查' }}</p>
      <code>{{ endpoint }}</code><p class="muted">此接口只验证模块接入。当前页面为本模块的开发骨架，诊断不会读取或写入个人资料；具体业务需由负责成员接入。</p>
    </div>
    <slot />
  </section>
</template>
<style scoped>
.entry-links { display: flex; gap: 12px; flex-wrap: wrap; } .entry-links a { display: flex; gap: 28px; background: #f2f7f6; padding: 14px 18px; text-decoration: none; border-radius: 8px; } .status-heading { display: flex; align-items: center; justify-content: space-between; gap: 12px; } .status-heading h2 { margin: 0; } code { font-size: 13px; color: #617a81; }
</style>
