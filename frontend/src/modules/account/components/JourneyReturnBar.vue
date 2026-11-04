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
    <div class="return-actions"><RouterLink to="/">返回向导继续</RouterLink><button type="button" @click="journey.stop">退出引导</button></div>
  </aside>
</template>
<style scoped>
.journey-return{display:flex;align-items:center;justify-content:space-between;gap:16px;padding:14px max(32px,calc((100vw - 1376px)/2));background:#eaf4ed;border-bottom:1px solid #d4e5da;color:#295b40;font-size:13px}.journey-return>div{display:flex;align-items:center;gap:16px;flex-wrap:wrap}.guide-caption{font-size:12px;color:#516f5c}.return-help{color:#5c7464;font-size:12px}.return-actions{flex-shrink:0}.return-actions a{padding:8px 13px;background:#fff;border:1px solid #bfd5c7;border-radius:7px;color:#246543;text-decoration:none}.return-actions button{padding:6px 0;background:transparent;border:0;color:#62786a;font-size:12px}@media(max-width:800px){.journey-return{padding:12px 24px;flex-wrap:wrap}.return-help{display:none}}@media(max-width:600px){.journey-return{padding:12px 16px}.journey-return>div{gap:12px}}
</style>
