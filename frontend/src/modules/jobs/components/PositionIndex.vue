<script setup lang="ts">
import { computed, ref, useId, watch } from 'vue'
import { RouterLink } from 'vue-router'
import CompanyLogo from './CompanyLogo.vue'
import RecommendationEvidence from './RecommendationEvidence.vue'
import type { Posting, Recommendation, Resource } from '../api/business'
import { getCompanyProfile } from '../model/companyCatalog'
import { deadlineDate, postingDate } from '../model/recruitmentCatalog'

const props = withDefaults(defineProps<{
  items: Resource<Posting>[]
  categories: Map<string, string>
  returnTo: string
  preview?: boolean
  ranked?: Recommendation[] | null
}>(), { preview: false, ranked: null })

const indexId = useId()
const expandedId = ref<string | null>(null)
let initializedMode: boolean | undefined

watch([() => props.preview, () => props.items.map(item => item.id)], ([preview, ids]) => {
  if (!ids.length) return
  if (initializedMode !== preview) {
    expandedId.value = preview ? ids[0] : null
    initializedMode = preview
  } else if (expandedId.value !== null && !ids.includes(expandedId.value)) {
    expandedId.value = null
  }
}, { immediate: true })

const showDeadlines = computed(() => props.items.some(item => item.value.validUntil))
const dateLabel = computed(() => showDeadlines.value ? '截止日期' : '本站更新')
const rows = computed(() => {
  const recommendations = new Map(props.ranked?.map(value => [value.posting.id, value]))
  return props.items.map(item => {
    const job = item.value
    const recommendation = recommendations.get(item.id)
    const score = recommendation?.match?.score
    const date = showDeadlines.value
      ? job.validUntil && deadlineDate(job.validUntil)
      : postingDate(item.updatedAt)
    return {
      item,
      job,
      date,
      brand: getCompanyProfile(job.company)?.logo,
      city: job.sourceEvidence?.cities?.filter(Boolean).join('、') || job.conditions.city,
      kind: job.sourceEvidence?.employmentType || job.conditions.grade,
      score: score === undefined ? '' : score === null ? '暂无可计算的匹配分数' : `能力匹配 ${score.toFixed(1)} 分`,
      recommendation,
      panelId: `${indexId}-posting-${encodeURIComponent(item.id)}`,
      category: props.categories.get(job.categoryId),
      core: job.requirements.filter(requirement => requirement.group === 'CORE'),
      bonus: job.requirements.filter(requirement => requirement.group === 'BONUS'),
      conditions: [job.conditions.education, job.conditions.grade, job.sourceEvidence?.employmentType].filter(Boolean),
    }
  })
})

function toggle(id: string) {
  expandedId.value = expandedId.value === id ? null : id
}
</script>

<template>
  <div class="position-index">
    <div class="index-columns index-head" aria-hidden="true">
      <span>职位与企业</span>
      <span>工作城市<span class="narrow-label"> / {{ dateLabel }}</span></span>
      <span class="kind-column">招聘类型 / 对象</span>
      <span class="date-column">{{ dateLabel }}</span>
      <span></span>
    </div>
    <ul class="index-list" aria-label="招聘职位列表">
      <li v-for="row in rows" :key="row.item.id" class="index-row" :class="{ 'is-open': expandedId === row.item.id }">
        <h3 class="row-title">
          <button
            type="button" class="index-columns row-toggle"
            :aria-expanded="expandedId === row.item.id" :aria-controls="row.panelId"
            @click="toggle(row.item.id)"
          >
            <span class="identity">
              <CompanyLogo v-if="row.job.company" :brand="row.brand" :name="row.job.company" aria-hidden="true" />
              <span class="identity-copy">
                <strong>{{ row.job.title }}</strong>
                <span class="company-line"><span v-if="row.job.company">{{ row.job.company }}</span><span v-if="row.score" class="match-score">{{ row.score }}</span></span>
              </span>
            </span>
            <span class="row-city"><span class="index-sr">工作城市，</span>{{ row.city || '未披露' }}</span>
            <span class="row-kind kind-column">
              <span class="index-sr">{{ row.job.sourceEvidence?.employmentType ? '招聘类型' : '招聘对象' }}，</span>
              <span v-if="row.kind" class="kind-tag">{{ row.kind }}</span><span v-else aria-label="未披露">—</span>
            </span>
            <span class="row-date">
              <span class="index-sr">{{ dateLabel }}，</span>{{ row.date || '未披露' }}
            </span>
            <span class="indicator" aria-hidden="true"></span>
          </button>
        </h3>
        <RecommendationEvidence v-if="row.recommendation" class="row-evidence" :recommendation="row.recommendation" />
        <div :id="row.panelId" class="row-drawer" :inert="expandedId !== row.item.id" :aria-hidden="expandedId !== row.item.id">
          <div class="drawer-clip"><div class="drawer-inner">
            <ul v-if="row.category || row.conditions.length" class="conditions" aria-label="岗位信息">
              <li v-if="row.category">{{ row.category }}</li>
              <li v-for="(condition, i) in row.conditions" :key="i">{{ condition }}</li>
            </ul>
            <div class="drawer-grid">
              <div class="description">
                <h4>{{ row.job.responsibilities || !row.job.rawJd ? '岗位职责' : '岗位描述' }}</h4>
                <p :class="{ excerpt: !preview }">{{ row.job.responsibilities || row.job.rawJd || '招聘来源暂未披露。' }}</p>
              </div>
              <div class="skills">
                <h4>核心要求</h4>
                <ul v-if="row.core.length"><li v-for="requirement in row.core" :key="requirement.id">{{ requirement.label }}</li></ul>
                <p v-else>招聘来源暂未列出核心要求。</p>
                <template v-if="row.bonus.length">
                  <h4 class="bonus-title">加分项</h4>
                  <ul><li v-for="requirement in row.bonus" :key="requirement.id">{{ requirement.label }}</li></ul>
                </template>
              </div>
            </div>
            <div class="drawer-footer">
              <span class="updated">本站更新于 {{ postingDate(row.item.updatedAt) }}</span>
              <span v-if="!row.job.validUntil">截止日期未披露</span>
              <RouterLink
                v-if="!preview" class="detail-link"
                :to="{ name: 'JobDetailPage', params: { id: row.item.id }, query: returnTo ? { returnTo } : {} }"
                :aria-label="`${row.job.title}，${row.job.company || '公司未说明'}，查看详情`"
              >查看职位详情 <span aria-hidden="true">→</span></RouterLink>
            </div>
          </div></div>
        </div>
      </li>
    </ul>
  </div>
</template>

<style scoped>
.position-index {
  --ink: #152f4b;
  --subtle: #4d657e;
  --accent: #1953c4;
  --line: #d7e4f1;
  --side: clamp(14px, 1.7vw, 24px);
  container-type: inline-size;
  overflow: hidden;
  border: 1px solid var(--line);
  border-radius: 16px;
  background: linear-gradient(115deg, #ffffffe8, #f5faffd9);
  color: var(--ink);
  font-family: var(--jh-sans);
}
.index-columns {
  display: grid;
  grid-template-columns: minmax(0, 2.5fr) minmax(105px, 1fr) minmax(100px, .72fr) minmax(100px, .65fr) 28px;
  column-gap: 18px;
  align-items: center;
  padding-inline: var(--side);
}
.index-head {
  min-height: 38px;
  border-bottom: 1px solid var(--line);
  background: #eaf2fcbd;
  color: var(--subtle);
  font-size: 12px;
  font-weight: 550;
}
.index-list,.conditions,.skills ul { list-style: none; margin: 0; padding: 0; }
.index-row {
  position: relative;
  border-bottom: 1px solid var(--line);
  transition: background-color 180ms;
}
.index-row:last-child { border-bottom: none; }
.index-row.is-open { background: #ebf4ffb8; }
.index-row::before {
  position: absolute;
  top: 25px;
  left: 0;
  height: 24px;
  width: 3px;
  border-radius: 0 2px 2px 0;
  background: var(--accent);
  content: "";
  transform: scaleY(0);
  transition: transform 200ms ease;
}
.index-row.is-open::before { transform: scaleY(1); }
.row-title { margin: 0; font: inherit; }
.row-toggle {
  width: 100%;
  min-height: 73px;
  padding-block: 12px;
  background: transparent;
  border: 0;
  border-radius: 0;
  color: var(--ink);
  font: inherit;
  text-align: left;
  cursor: pointer;
  appearance: none;
  transition: background-color 160ms;
}
@media (hover: hover) {
  .index-row:not(.is-open) .row-toggle:hover { background: #edf5ffb0; }
  .row-toggle:hover .indicator { border-color: #9db9d3; color: var(--accent); }
  .detail-link:hover span { transform: translateX(2px); }
}
.row-toggle:focus-visible,.detail-link:focus-visible { outline: 2px solid var(--accent); outline-offset: -2px; }
.identity { display: flex; align-items: center; min-width: 0; gap: 13px; }
.identity-copy { display: grid; min-width: 0; gap: 3px; }
.identity :deep(.company-logo) { width: 44px; height: 42px; border: 1px solid #d7e3ee; border-radius: 10px; background: #ffffffb8; }
.identity :deep(.company-logo img) { width: 38px; }
.identity :deep(.netease-logo) { width: 38px; height: 9px; background-size: 152px 152px; }
.identity :deep(.brand-mark) { color: #335d88; background: #e8f2fb; font-size: 17px; }
.identity :deep(.brand-mark-tme) { color: #255dbd; background: #f2f7ff; font-size: 14px; font-style: italic; font-weight: 750; }
.identity strong { overflow-wrap: anywhere; font-size: 16px; font-weight: 650; line-height: 1.45; }
.company-line,.row-city,.row-date,.row-kind { color: var(--subtle); font-size: 13px; font-weight: 400; line-height: 1.5; overflow-wrap: anywhere; }
.company-line { display: flex; align-items: baseline; flex-wrap: wrap; gap: 2px 12px; font-size: 12px; }
.match-score,.detail-link { color: var(--accent); }
.row-evidence { margin-inline: var(--side); }
.row-date,.updated { font-variant-numeric: tabular-nums; }
.kind-tag { display: inline-block; border: 1px solid #cbdeef; border-radius: 7px; padding: 2px 8px; background: #eff6fe; color: #375e83; font-size: 12px; }
.indicator {
  position: relative;
  width: 27px;
  height: 27px;
  border: 1px solid #c5d8eb;
  border-radius: 50%;
  background: #ffffffb3;
  color: #59738b;
  transition: border-color 180ms, background-color 180ms;
}
.indicator::before {
  position: absolute;
  top: 50%;
  left: 50%;
  width: 7px;
  height: 7px;
  transform: translate(-50%, -70%) rotate(45deg);
  border: solid currentColor;
  border-width: 0 1.5px 1.5px 0;
  transition: transform 180ms;
  content: "";
}
.is-open .indicator { background: white; border-color: #bad0e4; color: var(--accent); }
.is-open .indicator::before { transform: translate(-50%, -25%) rotate(225deg); }
.row-drawer { display: grid; grid-template-rows: 0fr; opacity: 0; transition: grid-template-rows 250ms cubic-bezier(.2,.7,.25,1), opacity 170ms; }
.is-open .row-drawer { grid-template-rows: 1fr; opacity: 1; }
.drawer-clip { min-height: 0; overflow: hidden; }
.drawer-inner {
  margin: 0 var(--side) 16px;
  padding: 16px 18px 12px;
  border: 1px solid #d3e2f2;
  border-radius: 12px;
  background: linear-gradient(130deg, #ffffffda, #f5faffb8);
}
.conditions { display: flex; flex-wrap: wrap; gap: 5px 8px; margin: 0 0 13px; }
.conditions li { padding: 3px 9px; border: 1px solid #cddfed; border-radius: 14px; color: #47637c; font-size: 12px; line-height: 1.4; }
.drawer-grid { display: grid; grid-template-columns: minmax(0, 1.36fr) minmax(0, 1fr); gap: 24px; }
.drawer-grid h4 { margin: 0 0 5px; font-size: 12px; font-weight: 650; color: var(--ink); }
.drawer-grid p,.skills li { margin: 0; color: #415c74; font-size: 13px; line-height: 1.7; overflow-wrap: anywhere; }
.description p { white-space: pre-line; }
.excerpt { display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 4; overflow: hidden; }
.skills ul { display: flex; flex-wrap: wrap; gap: 2px 0; }
.skills li + li::before { margin: 0 6px; color: #7a95aa; content: "·"; }
.drawer-grid .bonus-title { margin-top: 8px; }
.drawer-footer { display: flex; gap: 8px 18px; align-items: baseline; flex-wrap: wrap; margin-top: 14px; padding-top: 10px; border-top: 1px solid var(--line); color: var(--subtle); font-size: 12px; }
.detail-link { display: inline-flex; align-items: center; gap: 5px; margin-left: auto; border-radius: 2px; font-size: 13px; font-weight: 550; text-decoration: none; }
.detail-link span { transition: transform 160ms; }
.narrow-label { display: none; }
.index-sr { position: absolute; width: 1px; height: 1px; padding: 0; overflow: hidden; clip-path: inset(50%); white-space: nowrap; }
@container (max-width: 640px) {
  .index-columns { grid-template-columns: minmax(0, 1fr) minmax(70px, .34fr) 27px; column-gap: 10px; }
  .index-head .date-column,.kind-column { display: none; }
  .narrow-label { display: inline; }
  .row-toggle { grid-template-areas: "identity city control" "identity date control"; row-gap: 3px; }
  .identity { grid-area: identity; }
  .row-city { grid-area: city; align-self: end; }
  .row-date { grid-area: date; align-self: start; font-size: 12px; }
  .indicator { grid-area: control; }
  .drawer-grid { grid-template-columns: 1fr; gap: 12px; }
  .identity strong { font-size: 15px; }
  .drawer-footer { gap: 6px 12px; }
}
@media (prefers-reduced-motion: reduce) {
  .index-row,.index-row::before,.row-toggle,.indicator,.indicator::before,.row-drawer,.detail-link span { transition: none; }
}
</style>
