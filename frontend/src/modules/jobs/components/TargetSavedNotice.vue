<script setup lang="ts">
import { watch } from 'vue'
import { useJobJourney } from '@/modules/account'
const props = defineProps<{ id: string; title: string }>()
const journey = useJobJourney()
watch(() => props.id, id => { if (id) journey.target(id) }, { immediate: true })
</script>
<template>
  <section v-if="id" role="status" class="saved-target">
    <strong>已保存岗位目标：{{ title }}</strong>
    <p>目标已保存为快照，可以用它创建定向简历，或优化已有简历。</p>
    <div class="links"><RouterLink :to="{ path: '/resumes', query: { new: '1', targetId: id } }">创建定向简历 →</RouterLink><RouterLink :to="{ path: '/ai-tools', query: { targetId: id } }">带入 AI 优化 →</RouterLink></div>
    <details><summary>查看目标引用</summary><code>{{ id }}</code></details>
  </section>
</template>
<style scoped>
.saved-target {
  padding: 16px; margin: 18px 0; border: 1px solid var(--detail-line, #aac4b8);
  border-radius: 8px; background: var(--detail-wash, #edf5f0);
}
p { line-height: 1.7; }
code { overflow-wrap: anywhere; }
summary { cursor: pointer; }
.links { display: flex; gap: 20px; flex-wrap: wrap; margin: 12px 0; }
.links a { color: var(--detail-accent, #285c40); }
.jobs-workspace .saved-target { margin: 16px 0 0; border-radius: 12px; font-size: 13px; }
.jobs-workspace .saved-target strong { color: var(--detail-ink); font-size: 14px; }
.jobs-workspace .saved-target p { margin: 7px 0; color: var(--detail-muted); }
.jobs-workspace .links { gap: 8px 16px; }
.jobs-workspace .links a { text-underline-offset: 3px; }
.jobs-workspace summary { color: var(--detail-muted); }
</style>
