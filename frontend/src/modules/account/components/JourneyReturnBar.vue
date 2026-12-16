<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { useAccountSession } from '../session'
import { journeySteps, useJobJourney, type JourneyStep } from '../journey'
const route = useRoute(), account = useAccountSession(), journey = useJobJourney()
const stage = computed<JourneyStep | null>(() => /^\/profile(?:\/|$)/.test(route.path) ? 1 : /^\/jobs(?:\/|$)/.test(route.path) ? 2 : /^\/resumes(?:\/|$)/.test(route.path) ? journey.state.value.step === 4 ? 4 : 3 : /^\/ai-tools(?:\/|$)/.test(route.path) ? 4 : null)
watch([account.status, () => account.user.value?.userId], () => journey.bindOwner(account.isAuthenticated.value ? account.user.value?.userId ?? null : null), { immediate: true })
watch([stage, () => journey.state.value.active], () => { if (stage.value && journey.state.value.active) journey.step(stage.value) }, { immediate: true })
function storage(event: StorageEvent) { if (event.key?.startsWith('jobassistant.journey.v1.')) journey.reload() }
onMounted(() => window.addEventListener('storage', storage))
onBeforeUnmount(() => window.removeEventListener('storage', storage))
</script>
<template>
  <aside v-if="journey.state.value.active && stage" class="journey-return" aria-label="求职向导接续">
    <div><span class="guide-caption">求职向导</span><strong>第 {{ stage }} 步 · {{ journeySteps[stage - 1]?.title }}</strong><span class="return-help">完成操作后，回到向导检查进度。</span></div>
    <div class="return-actions"><RouterLink to="/journey">返回向导继续</RouterLink><button type="button" @click="journey.stop">退出引导</button></div>
  </aside>
</template>
<style scoped>
.journey-return { display: flex; justify-content: space-between; align-items: center; gap: 16px; padding: 10px max(var(--board-gutter), calc((100% - var(--board-width)) / 2)); background: #f4f8fc; border-bottom: 1px solid #e2eaf1; color: #304d67; font-size: 13px; }
.journey-return > div { display: flex; align-items: center; flex-wrap: wrap; gap: 14px; }
.guide-caption, .return-help { color: var(--jh-muted); font-size: 12px; }
.return-actions { flex-shrink: 0; }
.return-actions a { padding: 6px 11px; border-radius: 6px; border: 1px solid #c5d7e5; color: var(--jh-accent); background: #fff; text-decoration: none; }
.return-actions button { padding: 6px 0; border: 0; background: transparent; font-size: 12px; color: var(--jh-muted); }
@media (max-width: 800px) { .journey-return { flex-wrap: wrap; } .return-help { display: none; } }
</style>
