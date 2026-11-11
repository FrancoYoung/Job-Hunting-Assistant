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
const usable = computed(() => facts.value?.experiences.filter(f => f.confirmed && f.originalText.trim() && f.originalText.length <= 6000 && !(f.module === 'SKILL' && f.mastery === 'NOT_MASTERED')) ?? [])
let serial = 0
async function load() {
  const ticket = ++serial; loading.value = true; error.value = ''; facts.value = null; selected.value = []; target.value = null; targetError.value = ''
  try {
    const value = await getResumeFacts()
    if (ticket !== serial) return
    facts.value = value; selected.value = usable.value.slice(0, 20).map(f => f.factId)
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
  <p v-if="error" class="error" role="alert">{{ error }} <button v-if="!facts" @click="load">重新读取经历</button></p>
  <p v-if="loading" role="status">正在读取经历库…</p>
  <div class="creation-grid">
    <section class="card materials"><h2>1. 选择这份简历要展示的经历</h2><p class="muted">已选 {{ selected.length }} 条，最多 20 条。正文使用你的已确认原文。</p>
      <fieldset :disabled="loading || creating || !!pending">
        <label>简历名称<input v-model="name" maxlength="100" required placeholder="如：前端开发 · 校招简历"></label>
        <div v-if="usable.length" class="selection-actions"><button @click="selected = usable.slice(0, 20).map(f => f.factId)">选中前 {{ Math.min(usable.length, 20) }} 条</button><button @click="selected = []">清空选择</button></div>
        <label v-for="fact in usable" :key="fact.factId" class="fact-option"><input v-model="selected" type="checkbox" :value="fact.factId" :disabled="selected.length >= 20 && !selected.includes(fact.factId)"><span><strong>{{ fact.title }}</strong><small>{{ fact.organization }}</small><span class="excerpt">{{ fact.originalText }}</span></span></label>
        <div v-if="!loading && !usable.length" class="empty"><h3>先准备一段真实经历</h3><p>经历保存并核对后，就会出现在这里。</p><RouterLink class="primary link-button" :to="{ path:'/profile', query: typeof route.query.targetId === 'string' ? { targetId: route.query.targetId } : {} }">去添加或导入经历 →</RouterLink></div>
        <p v-else><RouterLink to="/profile">更新经历库 →</RouterLink></p>
        <details><summary>目标岗位与语言 · 选填</summary><p v-if="targetError" class="error" role="alert">{{ targetError }}</p><JobsTargetPicker :target-id="target?.target.targetId ?? ''" :disabled="creating || !!pending" @select="target = $event"/><label>简历语言<select v-model="language"><option value="zh-CN">中文</option><option value="en">英文</option></select></label><p class="muted">选择英文保留原始经历；创建后可在 AI 优化中翻译，不会自动虚构英文内容。</p></details>
        <p v-if="target" class="target-summary">目标：{{ target.company }} · {{ target.target.title }}</p>
      </fieldset>
    </section>
    <section class="card template-choice"><h2>2. 选择简历模板</h2><p class="muted">随时可切换，不影响经历内容。</p><TemplateGallery v-model="design.templateId" :disabled="loading || creating || !!pending" catalog /></section>
  </div>
  <div class="creation-submit"><div><strong>3. 创建并开始编辑</strong><p class="muted">{{ pending ? '结果尚未确认。重试会核对同一次创建，不会重复生成。' : `将 ${selected.length} 条经历一次放入简历，并保存到账号。` }}</p></div><button class="primary" :disabled="loading || creating || (!pending && (!selected.length || !name.trim() || !!error && !facts))" @click="create">{{ creating ? '正在创建…' : pending ? '重试并核对创建结果' : `创建简历（${selected.length} 条经历）→` }}</button></div>
</template>
<style scoped src="../workspace.css"></style>
<style scoped>
.creation-grid{display:grid;grid-template-columns:minmax(280px,.7fr) minmax(0,1.3fr);gap:22px;align-items:start}.creation-grid>section{min-width:0;max-width:100%}.materials{position:sticky;top:72px}.materials h2,.template-choice h2{font-size:18px}.selection-actions{display:flex;gap:8px}.fact-option{cursor:pointer}.fact-option:has(input:checked){border-color:#6b9677;background:#f2f8f3}.target-summary{font-size:13px;color:#315e47}.creation-submit{position:sticky;bottom:0;z-index:5;display:flex;align-items:center;justify-content:space-between;gap:20px;margin-top:22px;padding:16px 22px;border:1px solid #cbded1;border-radius:12px;background:#fff;box-shadow:0 -3px 12px #203c2b08}.creation-submit p{margin:5px 0 0}.creation-submit button{flex-shrink:0}.creation-submit strong{font-size:14px}summary{cursor:pointer;padding:12px 0;font-size:14px}input:focus-visible,button:focus-visible,a:focus-visible,summary:focus-visible{outline:3px solid #c68b2e;outline-offset:3px}@media(max-width:900px){.creation-grid{grid-template-columns:minmax(0,1fr)}.materials{position:static;max-height:none}}@media(max-width:600px){.creation-submit{align-items:stretch;flex-direction:column;gap:10px}.creation-submit button{width:100%}}
</style>
