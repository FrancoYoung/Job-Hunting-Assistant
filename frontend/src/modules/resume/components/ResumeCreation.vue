<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { useAccountSession } from '@/modules/account'
import { JobsTargetPicker, getTargetDetails, type JobTargetDetails } from '@/modules/jobs'
import type { ConfirmedProfile } from '@/modules/profile'
import { createResume, getResumeFacts } from '../api/client'
import TemplateGallery from './TemplateGallery.vue'
import { defaultDesign } from '../model/templates'
import { deferredResumeCreation } from '../model/blankDraft'

const route = useRoute(), router = useRouter(), account = useAccountSession()
const facts = ref<ConfirmedProfile | null>(null), selected = ref<string[]>([]), design = ref(defaultDesign())
const name = ref('我的求职简历'), language = ref<'zh-CN' | 'en'>('zh-CN'), target = ref<JobTargetDetails | null>(null)
const loading = ref(false), error = ref(''), creating = ref(false), targetError = ref('')
const creation = deferredResumeCreation(createResume), pending = creation.pending
const isQaSupplement = (f: { module: string; customModule?: string; title: string }) =>
  (f.module === 'CUSTOM' && f.customModule === '对话补充') || f.title.startsWith('问答补充：')
const usable = computed(() => facts.value?.experiences.filter(f => f.confirmed && f.originalText.trim() && f.originalText.length <= 6000 && !(f.module === 'SKILL' && f.mastery === 'NOT_MASTERED')) ?? [])
const primaryUsable = computed(() => usable.value.filter(f => !isQaSupplement(f)))
let serial = 0
async function load() {
  const ticket = ++serial; loading.value = true; error.value = ''; facts.value = null; selected.value = []; target.value = null; targetError.value = ''
  try {
    const value = await getResumeFacts()
    if (ticket !== serial) return
    facts.value = value
    const defaults = primaryUsable.value.length ? primaryUsable.value : usable.value
    selected.value = defaults.slice(0, 20).map(f => f.factId)
    if (value.basics.confirmed && value.basics.name) name.value = `${value.basics.name}的简历`.slice(0, 100)
    if (typeof route.query.targetId === 'string') {
      try { const job = await getTargetDetails(route.query.targetId); if (ticket === serial) target.value = job }
      catch { if (ticket === serial) targetError.value = '此前选择的岗位暂不可用，请重新选择，或先创建通用简历。' }
    }
  } catch (e) { if (ticket === serial) error.value = e instanceof Error ? e.message : '经历读取失败，请重试。' }
  finally { if (ticket === serial) loading.value = false }
}
async function create() {
  if (creating.value || loading.value) return
  const ticket = serial; creating.value = true; error.value = ''
  try {
    const result = await creation.submit(pending.value ? undefined : {
      name: name.value, language: language.value, targetId: target.value?.target.targetId ?? '',
      factIds: selected.value, design: design.value,
      contact: facts.value?.basics.confirmed ? { name: facts.value.basics.name, phone: facts.value.basics.phone, email: facts.value.basics.email, city: facts.value.basics.city } : undefined,
    })
    if (ticket !== serial || !result) return
    await router.replace({ path: '/resumes/editor', query: { id: result.id } })
  } catch (e) { if (ticket === serial) error.value = e instanceof Error ? e.message : '创建失败，请重试。' }
  finally { if (ticket === serial) creating.value = false }
}
function beforeUnload(event: BeforeUnloadEvent) { if (pending.value) { event.preventDefault(); event.returnValue = '' } }
window.addEventListener('beforeunload', beforeUnload)
onBeforeRouteLeave(() => !pending.value || (!creating.value && window.confirm('这次创建结果尚未确认，建议留在此页重试，避免重复创建。确定离开？')))
watch(account.epoch, () => { creation.reset(); name.value = '我的求职简历'; void load() }, { immediate: true })
onBeforeUnmount(() => { serial++; creation.reset(); window.removeEventListener('beforeunload', beforeUnload) })
</script>
<template>
  <p v-if="error" class="error" role="alert">
    {{ error }}
    <button v-if="!facts" type="button" @click="load">重新读取经历</button>
  </p>
  <p v-if="loading" class="load-status" role="status">正在读取经历库…</p>
  <div class="creation-grid">
    <section class="creation-panel materials" aria-labelledby="materials-title">
      <header class="panel-heading">
        <h2 id="materials-title">选择经历</h2>
        <span role="status">已选 {{ selected.length }} / 20 条</span>
      </header>
      <fieldset :disabled="loading || creating || !!pending">
        <label class="field">简历名称
          <input v-model="name" maxlength="100" required placeholder="如：前端开发 · 校招简历">
        </label>
        <div v-if="usable.length" class="selection-actions">
          <button type="button" @click="selected = (primaryUsable.length ? primaryUsable : usable).slice(0, 20).map(f => f.factId)">选中主要经历（{{ Math.min((primaryUsable.length ? primaryUsable : usable).length, 20) }} 条）</button>
          <button type="button" @click="selected = []">清空选择</button>
        </div>
        <label v-for="fact in usable" :key="fact.factId" class="fact-option">
          <input v-model="selected" type="checkbox" :value="fact.factId" :disabled="selected.length >= 20 && !selected.includes(fact.factId)">
          <span>
            <strong>{{ fact.title }} <em v-if="isQaSupplement(fact)" class="qa-pill">AI 对话补充</em></strong>
            <small v-if="fact.organization">{{ fact.organization }}</small>
            <span class="excerpt">{{ fact.originalText }}</span>
          </span>
        </label>
        <div v-if="facts && !usable.length" class="empty">
          <h3>还没有可用经历</h3>
          <p>添加或导入经历并确认正文后，就能在这里选择。</p>
          <RouterLink class="link-button" :to="{ path: '/profile', query: typeof route.query.targetId === 'string' ? { targetId: route.query.targetId } : {} }">去添加或导入经历 →</RouterLink>
        </div>
        <RouterLink v-else-if="usable.length" class="profile-link" to="/profile">更新经历库 →</RouterLink>
        <details :open="!!target || !!route.query.targetId || !!targetError">
          <summary>目标岗位与语言 · 选填</summary>
          <p v-if="targetError" class="error" role="alert">{{ targetError }}</p>
          <JobsTargetPicker :target-id="target?.target.targetId ?? ''" :disabled="creating || !!pending" @select="target = $event"/>
          <label class="field">简历语言
            <select v-model="language"><option value="zh-CN">中文</option><option value="en">英文</option></select>
          </label>
          <p class="hint">选择英文后，经历正文保留原文，可在 AI 优化中翻译。</p>
        </details>
        <p v-if="target" class="target-summary">目标岗位 · {{ target.company }} · {{ target.target.title }}</p>
      </fieldset>
    </section>
    <section class="creation-panel template-choice" aria-labelledby="template-title">
      <header class="panel-heading"><h2 id="template-title">选择模板</h2></header>
      <TemplateGallery v-model="design.templateId" :disabled="loading || creating || !!pending" catalog />
    </section>
  </div>
  <div class="creation-submit">
    <p v-if="pending">上次创建结果尚未确认，可重试核对。</p>
    <p v-else>已选 <strong>{{ selected.length }}</strong> 条经历，创建后可继续编辑。</p>
    <button class="primary" type="button" :disabled="loading || creating || (!pending && (!selected.length || !name.trim() || !!error && !facts))" @click="create">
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
.selection-actions { gap: 15px; margin: 12px 0 8px; }
.selection-actions button { padding: 4px 0; border: 0; background: transparent; }
.fact-option { display: flex; align-items: flex-start; gap: 10px; margin-top: 8px; padding: 12px; border: 1px solid #d6e3f0; border-radius: 11px; background: #fafcff; cursor: pointer; }
.fact-option:has(input:checked) { border-color: #a9c7ed; background: #eaf3ff; }
.fact-option input { margin: 3px 0; accent-color: #2a64d5; }
.fact-option > span { min-width: 0; overflow-wrap: anywhere; }
.fact-option strong, .fact-option small { display: block; }
.fact-option strong { font-size: 14px; }
.qa-pill { display: inline-block; margin-left: 6px; padding: 1px 6px; border-radius: 8px; background: #e8f1fb; color: #3d6290; font-style: normal; font-size: 11px; font-weight: 500; }
.excerpt { display: -webkit-box; margin-top: 4px; overflow: hidden; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
.profile-link { display: inline-block; padding: 12px 0 0; }
.empty { margin-top: 15px; padding: 22px 14px; border: 1px solid #d3e2f1; border-radius: 13px; background: #eff6ffbd; text-align: center; }
.empty p, .load-status, .target-summary { font-size: 13px; line-height: 1.7; color: #4b6580; }
.empty p { margin: 7px 0 13px; }
.link-button { display: inline-block; background: #ffffffd9; }
details { margin-top: 17px; border-top: 1px solid #d2e1ee; }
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
</style>
