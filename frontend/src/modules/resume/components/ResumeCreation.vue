<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute, useRouter } from 'vue-router'
import { useAccountSession, useJobJourney } from '@/modules/account'
import { JobsTargetPicker, type JobTargetDetails } from '@/modules/jobs'
import { createResume } from '../api/client'
import TemplateGallery from './TemplateGallery.vue'
import { defaultDesign } from '../model/templates'
import { deferredResumeCreation } from '../model/blankDraft'
import { isQaSupplement, maxContentLength, maxFacts } from '../model/materials'
import { useResumeMaterials } from '../model/useResumeMaterials'

const route = useRoute(), router = useRouter(), account = useAccountSession(), journey = useJobJourney()
const { facts, target, requestedTarget, loading, loadingFacts, loadingTarget, matching, factsError, targetError,
  matchError, stale, selected, manual, usable, ordered, selection, length, valid, plan, coverage, evidence,
  choose, move, reset, readFacts, readTarget, refresh, pick, suggest } = useResumeMaterials()
const design = ref(defaultDesign()), language = ref<'zh-CN' | 'en'>('zh-CN')
const customName = ref<string | null>(null), error = ref(''), creating = ref(false), selectingJob = ref(false)
const creation = deferredResumeCreation(createResume), pending = creation.pending
const targetFromRoute = computed(() => typeof route.query.targetId === 'string' ? route.query.targetId : '')
const profileLink = computed(() => ({ path: '/profile', query: requestedTarget.value ? { targetId: requestedTarget.value } : {} }))
const name = computed({
  get() {
    if (customName.value !== null) return customName.value
    const owner = facts.value?.basics.confirmed ? facts.value.basics.name.trim() : ''
    const job = target.value?.target.title
    return (job ? [owner, target.value?.company, job].filter(Boolean).join(' · ') : (owner || '我') + '的简历').slice(0, 100)
  },
  set(value: string) { customName.value = value },
})
const locked = computed(() => loading.value || creating.value || !!pending.value)
const blocked = computed(() => loading.value || selectingJob.value || creating.value ||
  (!pending.value && (!facts.value || !!factsError.value || !!targetError.value || stale.value || !valid.value || !name.value.trim())))
let serial = 0
function selectJob(value: JobTargetDetails | null) {
  if (creating.value || pending.value) return
  pick(value)
  const targetId = value?.target.targetId
  if ((targetId ?? '') !== targetFromRoute.value) void router.replace({ query: { ...route.query, targetId } })
}
function retrySources() { error.value = ''; refresh() }
async function create() {
  if (blocked.value) return
  const ticket = serial; creating.value = true; error.value = ''
  try {
    const result = await creation.submit(pending.value ? undefined : {
      name: name.value, language: language.value, targetId: target.value?.target.targetId ?? '',
      expectedProfileRevision: facts.value?.revision, expectedTargetRevision: target.value?.target.revision ?? '',
      factIds: selected.value, design: design.value,
      contact: facts.value?.basics.confirmed ? { name: facts.value.basics.name, phone: facts.value.basics.phone, email: facts.value.basics.email, city: facts.value.basics.city } : undefined,
    })
    if (ticket !== serial || !result) return
    const snapshot = result.versions.find(v => v.id === result.currentVersionId)?.snapshot
    if (snapshot?.targetId) journey.target(snapshot.targetId)
    await router.replace({ path: '/resumes/editor', query: { id: result.id } })
  } catch (e) {
    if (ticket !== serial) return
    if ((e as { code?: string })?.code === 'RESUME_SOURCE_CHANGED') stale.value = true
    else error.value = e instanceof Error ? e.message : '创建失败，请重试。'
  } finally { if (ticket === serial) creating.value = false }
}
function beforeUnload(event: BeforeUnloadEvent) { if (pending.value) { event.preventDefault(); event.returnValue = '' } }
function mayLeave() {
  return !pending.value || (!creating.value && window.confirm('这次创建结果尚未确认，建议留在此页重试，避免重复创建。确定离开？'))
}
window.addEventListener('beforeunload', beforeUnload)
onBeforeRouteLeave(mayLeave)
onBeforeRouteUpdate((to, from) => {
  if (to.query.new === from.query.new && to.query.targetId === from.query.targetId) return
  if (!mayLeave()) return false
  creation.reset()
})
watch(targetFromRoute, id => { if (requestedTarget.value !== id) void readTarget(id) })
watch(account.epoch, () => {
  serial++; creation.reset(); reset(); customName.value = null; creating.value = false; error.value = ''
  language.value = 'zh-CN'; design.value = defaultDesign()
  refresh(targetFromRoute.value)
}, { immediate: true })
onBeforeUnmount(() => { serial++; creation.reset(); reset(); window.removeEventListener('beforeunload', beforeUnload) })
</script>
<template>
  <p v-if="factsError" class="error" role="alert">
    {{ factsError }} <button type="button" @click="readFacts">重新读取经历</button>
  </p>
  <p v-if="loadingFacts" class="load-status" role="status">正在读取经历库…</p>
  <div class="creation-grid">
    <section class="creation-panel materials" aria-labelledby="materials-title">
      <header class="panel-heading">
        <h2 id="materials-title">选择经历</h2>
        <span role="status">已选 {{ selected.length }} / {{ maxFacts }} 条</span>
      </header>
      <fieldset :disabled="creating || !!pending">
        <label class="field">简历名称
          <input v-model="name" maxlength="100" required placeholder="如：前端开发 · 校招简历">
        </label>
        <p v-if="loadingTarget" class="hint" role="status">正在读取目标岗位…</p>
        <div v-if="targetError" class="error" role="alert">
          {{ targetError }}
          <div class="actions">
            <button type="button" @click="readTarget(requestedTarget)">重试岗位</button>
            <button type="button" @click="selectJob(null)">改做通用简历</button>
          </div>
        </div>
        <details :open="!!targetError" class="options">
          <summary>{{ target ? '更换目标岗位' : '选择目标岗位' }} · {{ language === 'en' ? '英文' : '中文' }}简历</summary>
          <JobsTargetPicker :target-id="target?.target.targetId ?? ''" :details="target" :disabled="creating || !!pending || loadingTarget"
            @select="selectJob" @selecting="selectingJob = $event"/>
          <label class="field">简历语言
            <select v-model="language"><option value="zh-CN">中文</option><option value="en">英文</option></select>
          </label>
          <p class="hint">选择英文后，经历正文保留原文，可在 AI 优化中翻译。</p>
        </details>
        <section v-if="target" class="evidence" aria-label="岗位选材建议">
          <div class="evidence-heading"><strong>{{ [target.company, target.target.title].filter(Boolean).join(' · ') }}</strong></div>
          <p v-if="matching" role="status">正在核对已确认的经历…</p>
          <p v-else-if="matchError" role="alert">{{ matchError }} <button type="button" @click="suggest">重试选材</button></p>
          <template v-else-if="evidence">
            <p v-if="coverage.total" role="status">所选经历关联 <strong>{{ coverage.referenced }} / {{ coverage.total }}</strong> 项核心要求</p>
            <div v-if="coverage.total" class="meter" aria-hidden="true"><span :style="{ width: coverage.referenced * 100 / coverage.total + '%' }"></span></div>
            <p v-if="coverage.missing.length">暂缺依据 · {{ coverage.missing.map(req => req.label).join('、') }}</p>
            <p v-if="manual">已保留手选内容，可重新应用岗位建议。</p>
            <p v-else-if="plan.suggested.length">已按岗位要求选取原文，可调整顺序和内容。</p>
            <p v-else-if="usable.length">暂无可直接推荐的经历，请手动勾选或补充真实经历。</p>
          </template>
        </section>
        <fieldset :disabled="locked">
          <div v-if="usable.length" class="selection-actions">
            <button v-if="plan.suggested.length" type="button" @click="choose(plan.suggested, false)">按岗位推荐（{{ plan.suggested.length }}）</button>
            <button type="button" @click="choose(plan.general)">选主要经历（{{ plan.general.length }}）</button>
            <button type="button" @click="choose([])">清空</button>
          </div>
          <div v-for="fact in ordered" :key="fact.factId" class="fact-row">
            <label class="fact-option">
              <input v-model="selected" type="checkbox" :value="fact.factId" :disabled="selected.length >= maxFacts && !selection.has(fact.factId)" @change="manual = true">
              <span>
                <strong>{{ fact.title }} <em v-if="isQaSupplement(fact)" class="qa-pill">AI 对话补充</em></strong>
                <small v-if="fact.organization">{{ fact.organization }}</small>
                <span class="excerpt">{{ fact.sectionContent }}</span>
                <span v-if="plan.links.has(fact.factId)" class="links">
                  <span v-for="(item, i) in plan.links.get(fact.factId)" :key="i">{{ item.group === 'CORE' ? '核心' : '加分' }} · {{ item.label }}</span>
                </span>
              </span>
            </label>
            <div v-if="selection.has(fact.factId) && selected.length > 1" class="reorder">
              <button type="button" :aria-label="'上移' + fact.title" :disabled="selection.get(fact.factId) === 0" @click="move(selected.indexOf(fact.factId), -1)">↑</button>
              <button type="button" :aria-label="'下移' + fact.title" :disabled="selection.get(fact.factId) === selected.length - 1" @click="move(selected.indexOf(fact.factId), 1)">↓</button>
            </div>
          </div>
        </fieldset>
        <div v-if="facts && !usable.length" class="empty">
          <h3>还没有可用经历</h3>
          <p>添加或导入经历并确认正文后，就能在这里选择。</p>
          <RouterLink class="link-button" :to="profileLink">去添加或导入经历 →</RouterLink>
        </div>
        <RouterLink v-else-if="usable.length" class="profile-link" :to="profileLink">补充或修改经历 →</RouterLink>
      </fieldset>
    </section>
    <section class="creation-panel template-choice" aria-labelledby="template-title">
      <header class="panel-heading"><h2 id="template-title">选择模板</h2></header>
      <TemplateGallery v-model="design.templateId" :disabled="creating || !!pending" catalog />
    </section>
  </div>
  <div class="creation-submit">
    <p v-if="stale" role="alert">经历或岗位已更新，请重新核对。
      <button type="button" @click="retrySources">重新读取</button>
    </p>
    <p v-else-if="error" role="alert">{{ error }}</p>
    <p v-else-if="pending">上次创建结果尚未确认，可重试核对。</p>
    <p v-else-if="length > maxContentLength" role="alert">已超出 {{ length - maxContentLength }} 字，请减少经历。</p>
    <p v-else-if="targetError">请先确认目标岗位，或明确选择通用简历。</p>
    <p v-else>已选 <strong>{{ selected.length }}</strong> 条经历，创建后可继续编辑。</p>
    <button class="primary" type="button" :disabled="blocked" @click="create">
      {{ creating ? '正在创建…' : pending ? '重试并核对创建结果' : '创建并开始编辑' }}
    </button>
  </div>
</template>
<style scoped>
.creation-grid {
  display: grid;
  grid-template-columns: minmax(300px, .7fr) minmax(0, 1.3fr);
  align-items: start;
  gap: 20px;
}
.creation-panel, .creation-submit {
  min-width: 0;
  border: 1px solid #fffffff0;
  border-radius: 21px;
  background: linear-gradient(120deg, #ffffffe0, #f3f8ffdb);
  box-shadow: inset 0 1px 1px white, 0 6px 22px #5279a318;
}
.creation-panel { padding: clamp(18px, 1.65vw, 25px); }
.panel-heading, .creation-submit, .selection-actions { display: flex; align-items: center; gap: 12px; }
.panel-heading, .creation-submit { justify-content: space-between; }
.panel-heading { margin-bottom: 18px; }
h2 { margin: 0; color: #19334f; font-size: 22px; letter-spacing: -.04em; line-height: 1.3; }
h3 { margin: 0; color: #19334f; font-size: 16px; }
.panel-heading > span, .hint, .excerpt, small { color: #526b83; font-size: 12px; line-height: 1.65; }
fieldset { margin: 0; padding: 0; min-width: 0; border: 0; }
.field { display: grid; gap: 7px; color: #334d67; font-size: 14px; font-weight: 550; }
.field :is(input, select) { width: 100%; padding: 10px 13px; border: 1px solid #bed1e4; border-radius: 9px; background: #ffffffc9; font: inherit; color: #173551; }
button, .link-button { padding: 8px 13px; border: 1px solid #b9cfe8; border-radius: 9px; color: #204e9b; background: #f4f9ff; font: inherit; font-size: 13px; cursor: pointer; }
button:hover:not(:disabled), .link-button:hover { background: #e6f2ff; }
a { color: #1d52bd; font-size: 13px; text-underline-offset: 3px; }
a:not(:hover) { text-decoration: none; }
:is(input, select, summary, a, button):focus-visible { outline: 3px solid #3975d9; outline-offset: 2px; }
.selection-actions { flex-wrap: wrap; gap: 5px 12px; margin: 12px 0 8px; }
.selection-actions button { padding: 4px 0; border: 0; background: transparent; }
.fact-option { display: flex; flex: 1; min-width: 0; align-items: flex-start; gap: 10px; padding: 12px; cursor: pointer; }
.fact-row { display: flex; align-items: stretch; margin-top: 8px; border: 1px solid #d6e3f0; border-radius: 11px; background: #fafcff; cursor: pointer; }
.fact-row:has(input:checked) { border-color: #a9c7ed; background: #eaf3ff; }
.fact-option input { margin: 3px 0; accent-color: #2a64d5; }
.fact-option > span { min-width: 0; overflow-wrap: anywhere; }
.fact-option strong, .fact-option small { display: block; }
.fact-option strong { font-size: 14px; }
.qa-pill { display: inline-block; margin-left: 6px; padding: 1px 6px; border-radius: 8px; background: #e8f1fb; color: #3d6290; font-style: normal; font-size: 11px; font-weight: 500; }
.excerpt { display: -webkit-box; margin-top: 4px; overflow: hidden; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
.profile-link { display: inline-block; padding: 12px 0 0; }
.empty { margin-top: 15px; padding: 22px 14px; border: 1px solid #d3e2f1; border-radius: 13px; background: #eff6ffbd; text-align: center; }
.empty p, .load-status { font-size: 13px; line-height: 1.7; color: #4b6580; }
.empty p { margin: 7px 0 13px; }
.link-button { display: inline-block; background: #ffffffd9; }
.options { margin: 0 0 12px; }
details .field { margin-top: 12px; }
summary { width: fit-content; padding: 14px 0 2px; font-size: 13px; color: #345977; cursor: pointer; }
.hint { margin-bottom: 0; }
.error { margin: 0 0 15px; border: 1px solid #e5c9c6; border-radius: 10px; padding: 12px 15px; color: #873e36; background: #fff6f4; font-size: 13px; }
.creation-submit {
  position: sticky;
  bottom: 10px;
  z-index: 4;
  margin-top: 18px;
  padding: 12px 18px;
  border-radius: 16px;
  background: linear-gradient(120deg, #fafdfff2, #e8f2ffdf);
  -webkit-backdrop-filter: blur(15px);
  backdrop-filter: blur(15px);
}
.creation-submit p { margin: 0; color: #435e7a; font-size: 14px; }
.creation-submit strong { color: #193d75; font-variant-numeric: tabular-nums; }
.creation-submit .primary { padding: 11px 22px; border-color: #386beb; color: white; background: linear-gradient(#3175fa, #1e53d6); font-weight: 650; }
.creation-submit .primary:hover:not(:disabled) { background: #1c50d0; }
button:disabled, .creation-submit .primary:disabled { color: #5c7189; border-color: #c4d5e6; background: #e7eff9; cursor: default; }
.evidence { padding: 14px; background: #eef5ff; border: 1px solid #c7dcf8; border-radius: 12px; color: #254d80; overflow-wrap: anywhere; }
.evidence-heading { font-size: 15px; }
.evidence p { font-size: 13px; line-height: 1.6; margin: 6px 0 0; }
.evidence p:last-child { color: #415d7b; }
.meter { height: 5px; background: #d6e4f7; border-radius: 4px; margin: 8px 0; overflow: hidden; }
.meter span { display: block; height: 100%; background: #326fde; border-radius: inherit; }
.links, .actions { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 8px; }
.links span { font-size: 12px; color: #195992; background: #fff; border: 1px solid #c5daf4; padding: 2px 7px; border-radius: 6px; }
.reorder { display: grid; align-content: center; gap: 4px; padding-right: 8px; }
.reorder button { width: 30px; min-height: 30px; padding: 2px; font-size: 16px; }
.reorder button:disabled { border-color: transparent; background: transparent; opacity: .45; }
.creation-submit [role=alert] { color: #8e362b; }
@media (max-width: 850px) {
  .creation-grid { grid-template-columns: minmax(0, 1fr); }
  .creation-submit { padding: 10px; flex-wrap: wrap; gap: 8px; }
}
@media (max-width: 540px) {
  .creation-submit .primary { width: 100%; }
  .creation-panel { padding: 14px; }
}
</style>
