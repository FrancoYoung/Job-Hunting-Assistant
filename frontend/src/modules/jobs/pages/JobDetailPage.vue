<script setup lang="ts">
import '../jobsWorkspace.css'
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAccountSession } from '@/modules/account'
import * as api from '../api/business'
import CompanyLogo from '../components/CompanyLogo.vue'
import { getCompanyProfile } from '../model/companyCatalog'
import JobsAvailabilityNotice from '../components/JobsAvailabilityNotice.vue'
import TargetSavedNotice from '../components/TargetSavedNotice.vue'
import MatchFeedback from '../components/MatchFeedback.vue'
import MatchResultPanel from '../components/MatchResultPanel.vue'
import { useJobsAvailability } from '../model/useJobsAvailability'
import { deadlineDate, jobsReturnLocation, postingDate, sourceLink } from '../model/recruitmentCatalog'
import type { MatchView } from '../model/matching'
const route = useRoute(), router = useRouter(), account = useAccountSession()
const { capabilities, checking, availabilityError, signedIn, matchingMessage, canMatch, refreshAvailability } = useJobsAvailability()
const item = ref<api.Resource<api.Posting> | null>(null), loading = ref(true), busy = ref(false), error = ref(''), actionError = ref(''), snapshotId = ref('')
const matchView = ref<MatchView>({ state: 'idle' })
const results = ref<InstanceType<typeof MatchResultPanel> | null>(null)
const back = computed(() => jobsReturnLocation(route.query.returnTo))
const active = computed(() => item.value?.value.status === 'ACTIVE')
const sourceLabels: Record<string, string> = { TME_CAMPUS: '腾讯音乐校园招聘官网', NETEASE_INTERNS: '网易校园招聘官网', LENOVO_CAMPUS: '联想校园招聘官网', MANUAL: '平台收录' }
function displaySource(value: string) { return sourceLabels[value] || value || '平台收录' }
const source = computed(() => sourceLink(item.value?.value.sourceUrl ?? ''))
const core = computed(() => item.value?.value.requirements.filter(r => r.group === 'CORE') ?? [])
const bonus = computed(() => item.value?.value.requirements.filter(r => r.group === 'BONUS') ?? [])
const facts = computed(() => {
  if (!item.value) return []
  const { conditions, sourceEvidence } = item.value.value
  return [
    { label: '工作地点', value: conditions.city },
    { label: '学历要求', value: conditions.education },
    { label: '年级要求', value: conditions.grade },
    { label: '招聘类型', value: sourceEvidence?.employmentType },
  ].filter(fact => fact.value)
})
let serial = 0
async function load() {
  const ticket = ++serial; loading.value = true; error.value = ''; actionError.value = ''; busy.value = false; item.value = null; snapshotId.value = ''; matchView.value = { state: 'idle' }
  const id = typeof route.params.id === 'string' ? route.params.id : ''
  try {
    if (!/^[a-zA-Z0-9_-]{1,100}$/.test(id)) throw new Error('职位地址无效，请返回列表重新选择。')
    const result = await api.getPosting('recruitments', id)
    if (ticket === serial) item.value = result
  } catch (e) { if (ticket === serial) error.value = api.messageOf(e) }
  finally { if (ticket === serial) loading.value = false }
}
async function action(kind: 'select' | 'match' | 'latest') {
  if (!item.value || busy.value || !signedIn.value || (kind !== 'latest' && !active.value) || (kind === 'match' && !canMatch.value)) return
  const ticket = serial, selected = item.value
  busy.value = true; actionError.value = ''
  if (kind !== 'select') matchView.value = { state: 'loading', message: kind === 'latest' ? '正在读取最近分析…' : undefined }
  try {
    if (kind === 'select') {
      const result = await api.selectTarget('RECRUITMENT', selected.id, selected.revision)
      if (ticket === serial) snapshotId.value = result.id
    } else if (kind === 'match') {
      const result = await api.analyzeTarget('RECRUITMENT', selected.id, selected.revision)
      if (ticket === serial) { snapshotId.value = result.snapshot.id; matchView.value = { state: 'ready', result: result.assessment.value.result, stale: false } }
    } else {
      const result = await api.latestMatch('RECRUITMENT', selected.id)
      if (ticket === serial) matchView.value = { state: 'ready', result: result.assessment.value.result, stale: result.stale }
    }
  } catch (e) {
    if (ticket !== serial) return
    if (kind === 'select') actionError.value = api.messageOf(e)
    else matchView.value = { state: 'error', message: api.messageOf(e) }
  } finally { if (ticket === serial) busy.value = false }
}
watch(() => route.params.id, () => { void load() }, { immediate: true })
watch(account.epoch, () => { void load() })
onMounted(() => { window.scrollTo({ top: 0, behavior: 'auto' }) })
onBeforeUnmount(() => { serial++ })
</script>
<template>
  <div class="jobs-workspace position-detail">
    <div class="jobs-workspace-frame detail-frame">
      <RouterLink class="back-link" :to="back">
        <span aria-hidden="true">←</span>{{ back.startsWith('/jobs/recruitment') ? '返回公司详情' : '返回职位列表' }}
      </RouterLink>
      <div v-if="loading" class="jobs-glass-card detail-panel state-panel" role="status">正在读取职位详情…</div>
      <section v-else-if="error" class="jobs-glass-card detail-panel state-panel" role="alert">
        <h1>暂时无法查看该职位</h1><p class="detail-error">{{ error }}</p>
        <button type="button" class="action-button" @click="load">重试</button>
      </section>

      <template v-else-if="item">
        <header class="jobs-glass-card detail-panel position-heading">
          <div class="heading-row">
            <CompanyLogo v-if="item.value.company" :name="item.value.company" :brand="getCompanyProfile(item.value.company)?.logo" aria-hidden="true" />
            <div class="position-title">
              <p class="company-name">{{ item.value.company || '公司未说明' }}</p>
              <h1>{{ item.value.title }}</h1>
            </div>
            <div class="posting-status">
              <span class="position-state" :class="{ inactive: !active }">
                {{ active ? '招聘中' : item.value.status === 'RECHECK' ? '待复核' : '已过期' }}
              </span>
              <p class="update-date">更新于 {{ postingDate(item.updatedAt) }}</p>
            </div>
          </div>
          <dl v-if="facts.length" class="position-facts">
            <div v-for="fact in facts" :key="fact.label"><dt>{{ fact.label }}</dt><dd>{{ fact.value }}</dd></div>
          </dl>
        </header>
        <p v-if="!active" class="inactive-notice" role="status">该职位已过期或需要复核，请到来源页面核对当前招聘状态。</p>

        <div class="detail-grid">
          <div class="detail-content">
            <article class="jobs-glass-card detail-panel description-panel">
              <section>
                <h2>岗位职责</h2>
                <p class="preserve-text">{{ item.value.responsibilities || '来源未提供单独的职责说明，请结合岗位描述核对。' }}</p>
              </section>
              <section>
                <h2>任职要求</h2>
                <ul v-if="core.length"><li v-for="r in core" :key="r.id">{{ r.label.replace(/（按原文列举选项核对）|\(按原文列举选项核对\)/g, '') }}</li></ul>
                <p v-else>来源未提供结构化的核心要求。</p>
              </section>
              <section v-if="bonus.length">
                <h2>加分项</h2>
                <ul><li v-for="r in bonus" :key="r.id">{{ r.label.replace(/（按原文列举选项核对）|\(按原文列举选项核对\)/g, '') }}</li></ul>
              </section>
              <section v-if="item.value.rawJd">
                <h2>岗位描述</h2><p class="preserve-text">{{ item.value.rawJd.replace(/（按原文列举选项核对）|\(按原文列举选项核对\)/g, '') }}</p>
              </section>
            </article>
            <section class="jobs-glass-card detail-panel source-panel">
              <div class="section-heading">
                <h2>招聘来源</h2>
                <a v-if="source" :href="source" target="_blank" rel="noopener noreferrer">查看原始招聘信息 <span aria-hidden="true">↗</span></a>
              </div>
              <dl class="source-facts">
                <div><dt>信息来源</dt><dd>{{ displaySource(item.value.source) }}</dd></div>
                <template v-if="item.value.sourceEvidence">
                  <div><dt>最近核验</dt><dd>{{ postingDate(item.value.sourceEvidence.retrievedAt) }}</dd></div>
                  <div v-if="item.value.sourceEvidence.publishedDate"><dt>来源标注日期</dt><dd>{{ item.value.sourceEvidence.publishedDate }}</dd></div>
                </template>
                <div><dt>招聘截止</dt><dd>{{ item.value.validUntil ? deadlineDate(item.value.validUntil) : '来源未披露，请以官方信息为准' }}</dd></div>
              </dl>
              <p class="source-caution">本站内容为整理摘要，完整要求与投递状态请到官方来源核对。</p>
            </section>
            <MatchResultPanel v-if="matchView.state !== 'idle'" ref="results" class="jobs-glass-card detail-panel" :view="matchView" @supplement="router.push({ path: '/profile', query: snapshotId ? { targetId: snapshotId } : {} })" />
          </div>

          <aside class="detail-sidebar" aria-labelledby="detail-service-title">
            <section class="jobs-glass-card detail-panel service-panel">
              <h2 id="detail-service-title"><span class="service-icon" aria-hidden="true">✧</span>岗位 AI 服务</h2>
              <JobsAvailabilityNotice :signed-in="signedIn" :checking="checking" :message="matchingMessage" :error="availabilityError"
                :storage="capabilities?.storage" @refresh="refreshAvailability" />
              <div class="detail-actions">
                <button type="button" class="action-button primary-action" :disabled="busy || !canMatch || !active" :title="matchingMessage" @click="action('match')">分析经历匹配</button>
                <button type="button" class="action-button" :disabled="busy || !signedIn" @click="action('latest')">查看最近分析</button>
                <button type="button" class="action-button save-action" :disabled="busy || !signedIn || !active" @click="action('select')">保存为岗位目标</button>
              </div>
              <MatchFeedback :view="matchView" @reveal="results?.reveal()" />
              <p v-if="busy && matchView.state !== 'loading'" role="status">正在保存岗位目标…</p>
              <p v-if="actionError" class="detail-error" role="alert">{{ actionError }}</p>
              <p class="action-help">保存目标后，可带入简历工作台或 AI 优化工具。</p>
              <TargetSavedNotice :id="snapshotId" :title="item.value.title" />
            </section>
          </aside>
        </div>
      </template>
    </div>
  </div>
</template>

<style scoped>
.detail-frame { padding: 17px 0 48px; }
.back-link { display: inline-flex; align-items: center; gap: 8px; margin-bottom: 14px; padding: 4px 0; font-size: 14px; }
.back-link, .section-heading a { color: var(--detail-accent); text-decoration: none; }
.back-link:hover, .section-heading a:hover { text-decoration: underline; text-underline-offset: 3px; }
.detail-panel { padding: 24px 28px; }
.position-heading { background: linear-gradient(110deg, #ffffffbf, #f0f8ffa8 60%, #e4f0ff80); }
.heading-row { display: flex; align-items: center; gap: 17px; }
.position-title { min-width: 0; flex: 1; }
.company-name, .update-date { margin: 0; color: var(--detail-muted); font-size: 14px; }
.position-title h1 { margin: 2px 0 0; font-size: clamp(27px, 2.25vw, 35px); line-height: 1.28; letter-spacing: -.035em; }
.heading-row :deep(.company-logo) { border-color: #c7d9eb; border-radius: 13px; background: #ffffffb8; }
.heading-row :deep(.brand-mark) { background: #e4effc; color: #325882; }
.heading-row :deep(.brand-mark-tme) { background: #f2f7ff; color: #255dbd; font-style: italic; }
.posting-status { align-self: flex-start; display: grid; justify-items: end; gap: 7px; }
.position-state { display: inline-flex; align-items: center; gap: 7px; border-radius: 14px; padding: 3px 11px; border: 1px solid #c1d6ed; background: #eaf3ffb8; color: #27558b; font-size: 13px; font-weight: 600; }
.position-state::before { content: ''; width: 6px; height: 6px; border-radius: 50%; background: currentColor; }
.position-state.inactive, .inactive-notice { background: #fff3de; color: #775019; border-color: #e8d2ac; }
.update-date { font-size: 12px; font-variant-numeric: tabular-nums; }
.position-facts { display: flex; flex-wrap: wrap; gap: 16px 0; margin: 20px 0 0; padding-top: 15px; border-top: 1px solid var(--detail-line); }
.position-facts > div { max-width: 100%; padding-inline: 26px; border-left: 1px solid var(--detail-line); }
.position-facts > div:first-child { padding-left: 0; border: 0; }
.position-facts dt, .source-facts dt { color: var(--detail-muted); font-size: 12px; }
.position-facts dd { margin: 3px 0 0; font-size: 14px; line-height: 1.6; font-weight: 550; }
.inactive-notice { padding: 12px 18px; border: 1px solid #e8d2ac; border-radius: 10px; font-size: 14px; }

.detail-grid { display: grid; grid-template-columns: minmax(0, 2.15fr) minmax(260px, 1fr); gap: 18px; align-items: start; margin-top: 16px; }
.detail-content { display: grid; min-width: 0; gap: 16px; }
.detail-panel h2 { margin: 0; font-size: 20px; line-height: 1.45; letter-spacing: -.025em; }
.description-panel section + section { margin-top: 19px; padding-top: 19px; border-top: 1px solid var(--detail-line); }
.description-panel p, .description-panel ul { margin: 10px 0 0; font-size: 15px; line-height: 1.85; color: #304861; }
.description-panel ul { padding-left: 1.35em; }
.description-panel li + li { margin-top: 4px; }
.description-panel li::marker { color: #6185b5; }
.preserve-text { white-space: pre-wrap; }
.section-heading { display: flex; justify-content: space-between; align-items: baseline; gap: 10px; flex-wrap: wrap; }
.section-heading a { font-size: 14px; }
.source-facts { display: grid; gap: 8px; margin: 16px 0 0; font-size: 14px; }
.source-facts > div { display: grid; grid-template-columns: 6em 1fr; align-items: baseline; gap: 12px; }
.source-facts dd { margin: 0; }
.source-caution, .action-help { margin: 15px 0 0; color: var(--detail-muted); font-size: 13px; line-height: 1.7; }
.detail-sidebar { min-width: 0; position: sticky; top: 60px; }
@media (max-width: 960px) {
  .detail-grid { grid-template-columns: minmax(0, 1fr); }
  .detail-content { display: contents; }
  .detail-sidebar { position: static; }
  .match-panel { order: 1; }
}
.service-panel { padding: 22px; }
.service-panel h2 { display: flex; align-items: center; gap: 10px; }
.service-icon { display: grid; place-items: center; width: 30px; height: 30px; color: var(--detail-accent); background: #f5faffbe; border: 1px solid #fff; border-radius: 9px; font: 25px/1 Georgia, serif; }
.detail-actions { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 9px; }
.action-button { padding: 8px 10px; border: 1px solid #aec6e2; border-radius: 9px; color: #345473; background: #ffffffa8; font: 550 14px/1.45 var(--jh-sans); }
.primary-action { grid-column: 1 / -1; padding-block: 10px; color: white; border-color: #396bce; background: linear-gradient(#3979ed, #2255be); }
.save-action { color: var(--detail-accent); }
.action-button:hover:not(:disabled) { filter: brightness(.96); }
.action-button:disabled { opacity: 1; border-color: #c9d7e6; background: #e2ebf69c; color: #5d7086; cursor: default; }
.detail-error { color: #963d32; }
.state-panel h1 { margin: 0; font-size: 22px; }
@media (prefers-reduced-transparency: reduce) {
  .position-heading { background: var(--detail-glass); }
}
</style>
