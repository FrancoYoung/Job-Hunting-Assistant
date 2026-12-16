<script setup lang="ts">
import { computed, ref } from 'vue'
import { RouterLink } from 'vue-router'
import type { Experience, ExperienceModule, ProfileDocument } from '@/modules/profile'

const props = defineProps<{ profile: ProfileDocument }>()
const sections: { key: ExperienceModule | 'preferences'; title: string; optional?: boolean }[] = [
  { key: 'SELF_EVALUATION', title: '个人优势' },
  { key: 'preferences', title: '求职期望' },
  { key: 'EDUCATION', title: '教育经历' },
  { key: 'INTERNSHIP', title: '实习经历' },
  { key: 'PROJECT', title: '项目经历' },
  { key: 'SKILL', title: '专业技能' },
  { key: 'RESEARCH', title: '科研经历', optional: true },
  { key: 'COMPETITION', title: '竞赛经历', optional: true },
  { key: 'CAMPUS', title: '校园经历', optional: true },
  { key: 'HONOR', title: '荣誉奖项', optional: true },
  { key: 'CERTIFICATE', title: '资格证书', optional: true },
  { key: 'LANGUAGE', title: '语言能力', optional: true },
  { key: 'CUSTOM', title: '其他经历', optional: true },
]
const preference = computed(() => props.profile.preferences)
const preferenceDetails = computed(() => {
  const { cities, internshipMonths, availableFrom } = preference.value
  const details = cities.length ? [cities.join('、')] : []
  if (availableFrom) details.push(`${availableFrom} 起可到岗`)
  if (internshipMonths) details.push(`实习 ${internshipMonths} 个月`)
  return details
})
const isQaSupplement = (entry: Experience) =>
  (entry.module === 'CUSTOM' && entry.customModule === '对话补充') || entry.title.startsWith('问答补充：')
const visibleSections = computed(() => sections.map(section => {
  const entries = props.profile.experiences.filter(entry => entry.module === section.key && !isQaSupplement(entry))
  const hasContent = section.key === 'preferences'
    ? Boolean(preference.value.directions.length || preference.value.jobType || preferenceDetails.value.length)
    : entries.length > 0
  return { ...section, entries, hasContent }
}).filter(section => !section.optional || section.hasContent))

function heading(entry: Experience) {
  return entry.module === 'EDUCATION' && entry.organization ? entry.organization : entry.title
}
function secondary(entry: Experience) {
  if (entry.module === 'EDUCATION') return entry.organization ? entry.title : ''
  return [entry.customModule, entry.organization].filter(Boolean).join(' · ')
}
function dates(entry: Experience) {
  if (entry.startDate && entry.endDate) return `${entry.startDate} 至 ${entry.endDate}`
  if (entry.startDate) return `${entry.startDate} 开始`
  return entry.endDate ? `${entry.endDate} 结束` : ''
}
const excerptLength = 170
const expanded = ref(new Set<string>())
function toggle(id: string) {
  if (expanded.value.has(id)) expanded.value.delete(id)
  else expanded.value.add(id)
}
</script>

<template>
  <div class="profile-sections">
    <section v-for="section in visibleSections" :key="section.key" class="account-glass-panel dossier-card" :aria-labelledby="`dossier-${section.key}`">
      <header class="dossier-card-heading">
        <h2 :id="`dossier-${section.key}`">{{ section.title }}</h2>
        <RouterLink class="edit-section" :to="section.key === 'preferences' ? '/profile/preferences' : { path: '/profile', query: { section: section.key } }"
          :aria-label="`${section.hasContent ? '编辑' : '添加'}${section.title}`">
          <span v-if="!section.hasContent" class="plus" aria-hidden="true">+</span>{{ section.hasContent ? '编辑' : '添加' }}
        </RouterLink>
      </header>

      <div v-if="section.key === 'preferences' && section.hasContent" class="preference-body">
        <div class="preference-line">
          <h3 v-if="preference.directions.length">{{ preference.directions.join('、') }}</h3>
          <span v-if="preference.jobType" class="job-type">{{ preference.jobType === 'INTERNSHIP' ? '实习' : '校招' }}</span>
          <small v-if="!preference.confirmed" class="pending">待核对</small>
        </div>
        <ul v-if="preferenceDetails.length" class="preference-details"><li v-for="value in preferenceDetails" :key="value">{{ value }}</li></ul>
      </div>

      <article v-for="entry in section.entries" :key="entry.factId" class="experience-entry">
        <div class="entry-heading">
          <h3>{{ heading(entry) }}</h3>
          <span v-if="entry.module === 'SKILL' && entry.mastery === 'NOT_MASTERED'" class="pending">尚未掌握</span>
          <small v-if="!entry.confirmed" class="pending">待核对</small>
          <span v-if="entry.startDate || entry.endDate" class="entry-dates">{{ dates(entry) }}</span>
        </div>
        <p v-if="secondary(entry)" class="entry-meta">{{ secondary(entry) }}</p>
        <template v-if="entry.originalText && entry.originalText !== entry.title">
          <p :id="`account-detail-${entry.factId}`" class="entry-text">{{ entry.originalText.length > excerptLength && !expanded.has(entry.factId) ? entry.originalText.slice(0, excerptLength) + '…' : entry.originalText }}</p>
          <button v-if="entry.originalText.length > excerptLength" class="text-toggle" type="button"
            :aria-controls="`account-detail-${entry.factId}`" :aria-expanded="expanded.has(entry.factId)" @click="toggle(entry.factId)">{{ expanded.has(entry.factId) ? '收起全文' : '展开全文' }}</button>
        </template>
      </article>
    </section>
  </div>
</template>

<style scoped>
.profile-sections { display: grid; min-width: 0; gap: 12px; }
.dossier-card {
  padding: 20px var(--account-card-padding, 26px);
  overflow-wrap: anywhere;
}
.dossier-card-heading, .entry-heading, .preference-line { display: flex; align-items: baseline; gap: 10px; }
.dossier-card-heading { align-items: center; justify-content: space-between; }
.dossier-card-heading h2 { margin: 0; font: 650 18px/1.5 var(--jh-sans); }
.edit-section, .text-toggle {
  color: var(--account-accent, #2755b2); font: 550 13px/1.6 var(--jh-sans);
  text-decoration: none; cursor: pointer;
}
.edit-section {
  display: inline-flex; align-items: center; min-height: 28px; gap: 3px; flex-shrink: 0; padding: 2px 9px;
  border-radius: 16px; background: #dceafa80;
}
.edit-section:hover { background: #cddff6; }
.text-toggle:hover { text-decoration: underline; text-underline-offset: 3px; }
.edit-section:focus-visible, .text-toggle:focus-visible { outline: 2px solid currentColor; outline-offset: 3px; border-radius: 2px; }
.plus { font: 500 18px/1 var(--jh-sans); }
.experience-entry, .preference-body { margin-top: 15px; }
.experience-entry + .experience-entry { padding-top: 16px; border-top: 1px solid var(--account-line, #cedfec); }
.entry-heading, .preference-line { flex-wrap: wrap; column-gap: 12px; row-gap: 5px; }
h3 { margin: 0; color: #233d58; font: 600 15px/1.6 var(--jh-sans); }
.entry-dates, .entry-meta, .preference-details { color: var(--account-muted, #506579); font-size: 13px; line-height: 1.65; }
.entry-dates { margin-left: auto; font-variant-numeric: tabular-nums; }
.entry-meta { margin: 2px 0 0; }
.entry-text { margin: 7px 0 0; color: #344b61; font-size: 14px; line-height: 1.8; white-space: pre-line; }
.text-toggle { margin-top: 5px; padding: 0; border: 0; background: transparent; }
.pending, .job-type { display: inline-block; border-radius: 12px; padding: 1px 8px; font: 500 12px/1.65 var(--jh-sans); }
.pending { color: #774b17; background: #fff2d9d9; border: 1px solid #b5812c30; }
.job-type { color: #245b98; background: #deedffe6; border: 1px solid #739ed24d; }
.preference-details { display: flex; flex-wrap: wrap; gap: 4px 0; list-style: none; padding: 0; margin: 6px 0 0; }
.preference-details li + li::before { content: '·'; color: #63829b; padding: 0 8px; }
</style>
