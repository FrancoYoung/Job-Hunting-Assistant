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
function changeTab(value: 'intro' | 'jobs', focusTab = false) {
  emit('tab', value)
  content.value?.scrollTo({ top: 0 })
  if (focusTab) dialog.value?.querySelector<HTMLButtonElement>(`#company-tab-${value}`)?.focus()
}
function tabKey(event: KeyboardEvent) {
  if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) return
  event.preventDefault()
  const next = event.key === 'Home' ? 'intro' : event.key === 'End' ? 'jobs' : props.tab === 'intro' ? 'jobs' : 'intro'
  changeTab(next, true)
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
  <dialog ref="dialog" class="company-dialog" aria-labelledby="company-dialog-title" @cancel.prevent="emit('close')"
    @click="backdrop" @keydown.tab="trapFocus">
    <div class="company-dialog-shell">
      <header class="company-dialog-heading">
        <div class="company-identity">
          <CompanyLogo :brand="company.profile?.logo" :name="company.name" />
          <div>
            <h2 id="company-dialog-title">{{ company.name }}</h2>
            <p v-if="company.profile">{{ company.profile.industry }} · {{ company.profile.listing }}</p>
            <p v-else>公司信息以官方资料为准</p>
          </div>
        </div>
        <div class="company-position-count"><strong>{{ company.positions.length }}</strong><span>本站在招职位</span></div>
        <button class="close-dialog" type="button" aria-label="关闭" autofocus @click="emit('close')"><span aria-hidden="true">×</span></button>
      </header>
      <div class="company-tabs" role="tablist" aria-label="公司信息" @keydown="tabKey">
        <button id="company-tab-intro" type="button" role="tab" :aria-selected="tab === 'intro'"
          :tabindex="tab === 'intro' ? 0 : -1" aria-controls="company-panel-intro" @click="changeTab('intro')">公司简介</button>
        <button id="company-tab-jobs" type="button" role="tab" :aria-selected="tab === 'jobs'"
          :tabindex="tab === 'jobs' ? 0 : -1" aria-controls="company-panel-jobs" @click="changeTab('jobs')">招聘职位（{{ company.positions.length }}）</button>
      </div>

      <div ref="content" class="company-dialog-content">
        <section v-if="tab === 'intro'" id="company-panel-intro" role="tabpanel" aria-labelledby="company-tab-intro" tabindex="0">
          <div class="company-overview-layout">
            <section class="company-panel company-overview">
              <h3>公司简介</h3>
              <p>{{ company.profile?.overview || '暂未收录该公司的官方简介。可先查看已发布的招聘职位，并通过职位详情中的来源链接了解更多。' }}</p>
              <div v-if="company.profile" class="company-business"><strong>业务方向</strong><span>{{ company.profile.business }}</span></div>
              <p v-if="company.profile" class="company-source"><a :href="company.profile.source" target="_blank" rel="noopener noreferrer">公司官方介绍 <span aria-hidden="true">↗</span></a><span>核验于 {{ company.profile.verifiedAt }}</span></p>
            </section>
            <aside class="company-panel company-facts">
              <h3>招聘概览</h3>
              <dl>
                <dt>招聘城市</dt><dd>{{ company.cities.join('、') || '来源未说明' }}</dd>
                <template v-if="kinds.length"><dt>招聘类型</dt><dd>{{ kinds.join('、') }}</dd></template>
              </dl>
              <a v-if="company.profile" :href="company.profile.website" target="_blank" rel="noopener noreferrer">访问官方网站 <span aria-hidden="true">↗</span></a>
            </aside>
          </div>
          <section class="company-panel featured-panel">
            <div class="panel-heading">
              <h3>在招职位</h3>
              <button class="text-action" type="button" @click="changeTab('jobs', true)">查看全部 {{ company.positions.length }} 个职位 <span aria-hidden="true">→</span></button>
            </div>
            <div class="featured-positions">
              <RouterLink v-for="position in company.positions.slice(0, 3)" :key="position.id" class="featured-position"
                :to="{ name: 'JobDetailPage', params: { id: position.id }, query: { returnTo } }">
                <h4>{{ position.value.title }}</h4>
                <div><span v-if="position.value.conditions.education">{{ position.value.conditions.education }}</span><span>{{ position.value.conditions.city || '城市未说明' }}</span></div>
              </RouterLink>
            </div>
          </section>
        </section>
        <section v-else id="company-panel-jobs" role="tabpanel" aria-labelledby="company-tab-jobs" tabindex="0">
          <div class="positions-heading"><h3>{{ company.name }}的招聘职位</h3></div>
          <div class="company-position-list">
            <RecruitmentCard v-for="position in company.positions" :key="position.id" :item="position" :return-to="returnTo" />
          </div>
        </section>
      </div>
    </div>
  </dialog>
</template>

<style scoped>
.company-dialog {
  width: min(960px, calc(100vw - 80px)); max-width: none; max-height: calc(100dvh - 64px); padding: 0;
  overflow: hidden; color: var(--detail-ink); border: 1px solid #ffffffeb; border-radius: 20px;
  background: linear-gradient(125deg, #f5faffed, #eef5ffe8 64%, #e2eefbe8);
  box-shadow: inset 0 1px 1px #fff, 0 24px 80px #173c6a42;
  -webkit-backdrop-filter: var(--detail-blur); backdrop-filter: var(--detail-blur);
}
.company-dialog::backdrop { background: rgb(28 49 76 / 33%); -webkit-backdrop-filter: blur(4px); backdrop-filter: blur(4px); }
.company-dialog-shell { display: flex; flex-direction: column; max-height: calc(100dvh - 68px); }
.company-dialog-heading {
  display: flex; align-items: center; gap: 24px; flex-shrink: 0; padding: 26px 28px 21px;
  background: linear-gradient(108deg, #ffffffa8, #e6f1ff80 69%, #c7dff99c);
}
.company-identity { flex: 1; display: flex; align-items: center; gap: 16px; min-width: 0; }
.company-identity h2 { margin: 0 0 3px; font-size: 27px; line-height: 1.4; letter-spacing: -.025em; overflow-wrap: anywhere; }
.company-identity p { margin: 0; color: var(--detail-muted); font-size: 13px; }
.company-identity :deep(.company-logo) { border-color: #c7d9eb; border-radius: 13px; }
.company-identity :deep(.brand-mark) { background: #eaf2ff; color: #315e98; }
.company-identity :deep(.brand-mark-tme) { background: #f1f6ff; color: #285db6; font-style: italic; }
.company-position-count { display: grid; gap: 2px; justify-items: end; color: var(--detail-muted); font-size: 12px; }
.company-position-count strong { color: var(--detail-accent); font: 650 27px/1.15 var(--jh-sans); font-variant-numeric: tabular-nums; }
.close-dialog { align-self: flex-start; display: grid; place-items: center; width: 30px; height: 30px; padding: 0; border-radius: 50%; border: 1px solid #b7cce2; color: #3d5773; background: #ffffffad; }
.close-dialog span { font: 21px/1 var(--jh-sans); }
.close-dialog:hover { background: #fff; }
.company-tabs { display: flex; gap: 28px; padding: 0 28px; background: #f8fbff9c; border-block: 1px solid var(--detail-line); flex-shrink: 0; }
.company-tabs button { padding: 13px 1px 11px; border: 0; border-bottom: 2px solid transparent; background: transparent; color: var(--detail-muted); font-size: 14px; font-weight: 550; }
.company-tabs button[aria-selected=true] { color: var(--detail-accent); border-bottom-color: currentColor; font-weight: 650; }
.company-dialog-content { min-height: 0; overflow: auto; overscroll-behavior: contain; padding: 20px 24px 24px; }
.company-panel { min-width: 0; padding: 20px; border: 1px solid #ffffffd9; border-radius: 14px; background: #ffffff9e; box-shadow: inset 0 1px 1px #fff, 0 2px 10px #426e9c0b; }
.company-panel h3, .positions-heading h3 { margin: 0; font-size: 17px; line-height: 1.5; }
.company-overview-layout { display: grid; grid-template-columns: minmax(0, 1.8fr) minmax(215px, 1fr); gap: 14px; }
.company-overview > p { margin: 10px 0 0; color: #334c65; font-size: 14px; line-height: 1.85; }
.company-business { display: grid; gap: 3px; margin-top: 14px; padding-top: 12px; border-top: 1px solid var(--detail-line); color: #334c65; font-size: 13px; line-height: 1.7; }
.company-business strong { color: var(--detail-ink); }
.company-overview .company-source { display: flex; align-items: center; flex-wrap: wrap; gap: 12px; margin-top: 13px; color: var(--detail-muted); font-size: 12px; }
.company-facts dl { margin: 12px 0 14px; font-size: 13px; line-height: 1.75; }
.company-facts dt { color: var(--detail-muted); font-size: 12px; }
.company-facts dd { margin: 1px 0 10px; overflow-wrap: anywhere; }
.company-facts a, .company-source a, .text-action { color: var(--detail-accent); font-size: 13px; text-decoration: none; }
.company-facts a:hover, .company-source a:hover, .text-action:hover { text-decoration: underline; text-underline-offset: 3px; }
.featured-panel { margin-top: 14px; }
.panel-heading { display: flex; align-items: center; justify-content: space-between; gap: 16px; margin-bottom: 13px; }
.text-action { background: transparent; border: 0; padding: 3px 0; }
.featured-positions { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; }
.featured-position { display: block; min-width: 0; padding: 12px 14px; border: 1px solid #c6d9ee; border-radius: 10px; background: #edf5ff80; color: var(--detail-ink); text-decoration: none; }
.featured-position:hover { background: #fff; border-color: #93b9e7; }
.featured-position h4 { margin: 0 0 7px; color: var(--detail-accent); font-size: 14px; line-height: 1.6; overflow-wrap: anywhere; }
.featured-position div { display: flex; flex-wrap: wrap; gap: 4px 10px; color: var(--detail-muted); font-size: 12px; line-height: 1.6; }
.positions-heading { margin: 0 1px 12px; }
.company-position-list { display: grid; gap: 10px; }
.company-position-list :deep(.recruitment-card) { min-height: 94px; padding: 16px 20px; grid-template-columns: minmax(0, 1fr) minmax(150px, .35fr); gap: 22px; background: #ffffffa8; border: 1px solid #d0e0f0; border-radius: 12px; color: var(--detail-ink); }
.company-position-list :deep(.recruitment-card:hover) { border-color: #9ebfe7; background: #ffffffed; box-shadow: 0 4px 14px #426e9c14; }
.company-position-list :deep(.position-summary h2) { margin-bottom: 8px; }
.company-position-list :deep(.position-tags span) { color: #45627f; background: #e8f2fc; border-radius: 6px; }
.company-position-list :deep(.company-summary) { text-align: right; }
.company-position-list :deep(.company-summary strong) { font-size: 14px; }
.company-position-list :deep(.company-summary small) { color: var(--detail-muted); }
.company-dialog :is(a, button, [tabindex]):focus-visible { outline: 2px solid var(--detail-accent); outline-offset: 2px; }
@media (prefers-reduced-transparency: reduce) {
  .company-dialog, .company-panel { background: #f5f9ff; -webkit-backdrop-filter: none; backdrop-filter: none; }
}
</style>
