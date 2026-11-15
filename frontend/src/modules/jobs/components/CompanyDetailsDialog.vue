<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import type { Company } from '../model/companyCatalog'
import CompanyLogo from './CompanyLogo.vue'
import RecruitmentCard from './RecruitmentCard.vue'
const props = defineProps<{ company: Company; tab: 'intro' | 'jobs'; returnTo: string }>()
const emit = defineEmits<{ close: []; tab: [value: 'intro' | 'jobs'] }>()
const dialog = ref<HTMLDialogElement | null>(null), content = ref<HTMLElement | null>(null)
let previousOverflow = ''
const kinds = computed(() => [...new Set(props.company.positions.map(p => p.value.sourceEvidence?.employmentType).filter(Boolean))])
function changeTab(value: 'intro' | 'jobs') { emit('tab', value); content.value?.scrollTo({ top: 0 }) }
function tabKey(event: KeyboardEvent) {
  if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) return
  event.preventDefault()
  const next = event.key === 'Home' ? 'intro' : event.key === 'End' ? 'jobs' : props.tab === 'intro' ? 'jobs' : 'intro'
  changeTab(next)
  dialog.value?.querySelector<HTMLButtonElement>(`#company-tab-${next}`)?.focus()
}
function trapFocus(event: KeyboardEvent) {
  const controls = [...(dialog.value?.querySelectorAll<HTMLElement>('a[href],button:not([disabled]),[tabindex]') ?? [])]
    .filter(element => element.tabIndex >= 0 && element.getClientRects().length > 0)
  const first = controls[0], last = controls.at(-1)
  if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last?.focus() }
  else if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first?.focus() }
}
function backdrop(event: MouseEvent) {
  const element = dialog.value
  if (!element || event.target !== element) return
  const bounds = element.getBoundingClientRect()
  if (event.clientX < bounds.left || event.clientX > bounds.right || event.clientY < bounds.top || event.clientY > bounds.bottom) emit('close')
}
onMounted(() => { previousOverflow = document.body.style.overflow; document.body.style.overflow = 'hidden'; dialog.value?.showModal() })
onBeforeUnmount(() => { dialog.value?.close(); document.body.style.overflow = previousOverflow })
</script>
<template>
  <dialog ref="dialog" class="company-dialog" aria-labelledby="company-dialog-title" @cancel.prevent="emit('close')" @click="backdrop" @keydown.tab="trapFocus">
    <div class="company-dialog-shell">
      <header class="company-dialog-heading">
        <div class="company-identity"><CompanyLogo :brand="company.profile?.logo" :name="company.name" /><div><h2 id="company-dialog-title">{{ company.name }}</h2><p><span v-if="company.profile">{{ company.profile.listing }} · {{ company.profile.industry }}</span><span v-else>公司信息以官方资料为准</span></p></div></div>
        <div class="company-position-count"><strong>{{ company.positions.length }}</strong><span>本站在招职位</span></div>
        <button class="close-dialog" type="button" autofocus @click="emit('close')">关闭</button>
      </header>
      <div class="company-tabs" role="tablist" aria-label="公司信息" @keydown="tabKey">
        <button id="company-tab-intro" type="button" role="tab" :aria-selected="tab === 'intro'" :tabindex="tab === 'intro' ? 0 : -1" aria-controls="company-panel-intro" @click="changeTab('intro')">公司简介</button>
        <button id="company-tab-jobs" type="button" role="tab" :aria-selected="tab === 'jobs'" :tabindex="tab === 'jobs' ? 0 : -1" aria-controls="company-panel-jobs" @click="changeTab('jobs')">招聘职位（{{ company.positions.length }}）</button>
      </div>
      <div ref="content" class="company-dialog-content">
        <section v-if="tab === 'intro'" id="company-panel-intro" role="tabpanel" aria-labelledby="company-tab-intro" tabindex="0">
          <section class="company-panel"><div class="panel-heading"><h3>在招职位</h3><button class="text-action" type="button" @click="changeTab('jobs')">查看全部 {{ company.positions.length }} 个职位</button></div>
            <div class="featured-positions"><RouterLink v-for="position in company.positions.slice(0, 3)" :key="position.id" class="featured-position" :to="{ name: 'JobDetailPage', params: { id: position.id }, query: { returnTo } }"><h4>{{ position.value.title }}</h4><div><span v-if="position.value.conditions.education">{{ position.value.conditions.education }}</span><span>{{ position.value.conditions.city || '城市未说明' }}</span></div></RouterLink></div>
          </section>
          <div class="company-overview-layout"><section class="company-panel company-overview"><h3>公司简介</h3><p>{{ company.profile?.overview || '暂未收录该公司的官方简介。可先查看已发布的招聘职位，并通过职位详情中的来源链接了解更多。' }}</p><div v-if="company.profile" class="company-business"><strong>业务方向</strong><span>{{ company.profile.business }}</span></div><p v-if="company.profile" class="company-source">资料来源：<a :href="company.profile.source" target="_blank" rel="noopener noreferrer">公司官方介绍</a><span> · 核验于 {{ company.profile.verifiedAt }}</span></p></section>
          <aside class="company-panel company-facts"><h3>招聘概览</h3><dl><dt>招聘城市</dt><dd>{{ company.cities.join('、') || '来源未说明' }}</dd><dt v-if="kinds.length">招聘类型</dt><dd v-if="kinds.length">{{ kinds.join('、') }}</dd><dt>职位统计</dt><dd>本站当前收录 {{ company.positions.length }} 个在招职位</dd></dl><a v-if="company.profile" :href="company.profile.website" target="_blank" rel="noopener noreferrer">访问官方资料</a></aside></div>
        </section>
        <section v-else id="company-panel-jobs" role="tabpanel" aria-labelledby="company-tab-jobs" tabindex="0"><div class="positions-heading"><h3>{{ company.name }}的招聘职位</h3><p>共 {{ company.positions.length }} 个在招职位，点击查看岗位要求与招聘来源。</p></div><div class="company-position-list"><RecruitmentCard v-for="position in company.positions" :key="position.id" :item="position" :return-to="returnTo" /></div></section>
      </div>
    </div>
  </dialog>
</template>
<style scoped>
.company-dialog{width:min(1180px,calc(100vw - 48px));max-width:none;max-height:calc(100dvh - 48px);padding:0;border:0;border-radius:16px;color:#263e33;background:#f2f7f5;box-shadow:0 24px 90px #123c3430;overflow:hidden}.company-dialog::backdrop{background:rgb(16 40 32 / 42%)}.company-dialog-shell{display:flex;flex-direction:column;max-height:calc(100dvh - 48px)}.company-dialog-heading{position:relative;display:flex;align-items:center;justify-content:space-between;gap:24px;flex-shrink:0;padding:32px 100px 30px 30px;background:#235b49;color:#fff}.company-identity{display:flex;align-items:center;gap:20px;min-width:0}.company-identity h2{font-size:28px;line-height:1.4;overflow-wrap:anywhere;margin:0 0 7px}.company-identity p{font-size:13px;line-height:1.7;margin:0;color:#e0eee6}.company-position-count{display:flex;align-items:baseline;gap:8px;white-space:nowrap}.company-position-count strong{font-size:38px;font-weight:650}.company-position-count span{font-size:13px;color:#e0eee6}.close-dialog{position:absolute;right:20px;top:18px;padding:7px 12px;color:#fff;background:#ffffff16;border:1px solid #ffffff55;border-radius:6px;font-size:13px}.company-tabs{display:flex;gap:28px;padding:0 30px;background:#fff;flex-shrink:0}.company-tabs button{padding:18px 0 15px;border:0;border-bottom:3px solid transparent;background:transparent;color:#61766a;font-size:15px}.company-tabs button[aria-selected=true]{color:#176b4a;border-bottom-color:#278862;font-weight:600}.company-dialog-content{min-height:0;overflow:auto;overscroll-behavior:contain;padding:22px;scrollbar-gutter:stable}.company-panel{background:#fff;border-radius:12px;padding:24px;margin-bottom:18px;min-width:0}.company-panel h3,.positions-heading h3{margin:0;font-size:18px}.panel-heading{display:flex;align-items:center;justify-content:space-between;gap:16px;margin-bottom:20px}.text-action{font-size:13px;background:transparent;border:0;color:#227453;padding:5px 0}.featured-positions{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:14px}.featured-position{display:block;min-width:0;border:1px solid #e5ece7;border-radius:10px;padding:18px;text-decoration:none;color:inherit}.featured-position:hover{border-color:#98bda8;background:#fafcfb}.featured-position h4{margin:0 0 16px;font-size:14px;font-weight:500;line-height:1.6;overflow-wrap:anywhere}.featured-position div{display:flex;flex-wrap:wrap;gap:8px;font-size:12px;color:#627368}.featured-position span{padding:3px 6px;border-radius:4px;background:#f4f7f5;line-height:1.6;overflow-wrap:anywhere}.company-overview-layout{display:grid;grid-template-columns:minmax(0,1.7fr) minmax(220px,1fr);gap:18px}.company-overview p{font-size:14px;line-height:2.1;margin:18px 0 0}.company-business{display:grid;gap:6px;margin-top:22px;padding:14px 16px;border-radius:8px;background:#f2f8f4;font-size:13px;line-height:1.8}.company-business strong{color:#236c50}.company-business span{color:#526a5d}.company-overview .company-source{font-size:12px;color:#627368;margin-top:26px}.company-source a,.company-facts a{color:#227453}.company-facts dl{font-size:13px;line-height:1.8;margin:18px 0}.company-facts dt{color:#627368;margin-top:14px}.company-facts dd{margin:4px 0 0;overflow-wrap:anywhere}.company-facts a{font-size:13px}.positions-heading{margin:2px 2px 18px}.positions-heading p{font-size:13px;line-height:1.8;color:#627368;margin:8px 0 0}.company-position-list{display:grid;gap:12px}button{cursor:pointer}
@media(max-width:800px){.company-dialog{width:calc(100vw - 24px);max-height:calc(100dvh - 24px)}.company-dialog-shell{max-height:calc(100dvh - 24px)}.company-dialog-heading{padding:28px 24px}.company-position-count{margin:34px 0 0;align-self:flex-start;flex-direction:column;gap:0}.company-position-count strong{font-size:30px}.company-identity{gap:14px}.company-identity h2{font-size:24px}.company-overview-layout{grid-template-columns:1fr}.featured-positions{grid-template-columns:1fr}.company-dialog-content{padding:16px}.company-panel{padding:20px}.company-tabs{padding:0 24px}.panel-heading{align-items:flex-start}}
@media(max-width:480px){.company-dialog-heading{padding:40px 18px 22px;flex-wrap:wrap;gap:16px}.company-position-count{margin:0;flex-direction:row;align-items:baseline;gap:8px}.company-position-count strong{font-size:26px}.company-identity{width:100%}.company-tabs{padding:0 18px;gap:24px}.company-tabs button{font-size:14px}.company-dialog-content{padding:12px}.company-panel{padding:18px}.panel-heading{flex-wrap:wrap;gap:6px}.company-identity h2{font-size:23px}}
</style>
