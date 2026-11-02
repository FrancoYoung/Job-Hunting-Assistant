<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAccountSession } from '@/modules/account'
import { JobsTargetPicker, type JobTargetDetails } from '@/modules/jobs'
import type { ConfirmedProfile } from '@/modules/profile'
import ResumeLayout from '../components/ResumeLayout.vue'
import TemplateGallery from '../components/TemplateGallery.vue'
import { listResumes, getResumeFacts, createResume, copyResume, deleteResume } from '../api/client'
import type { ResumeSummary } from '../api/types'
import { defaultDesign, sectionKinds } from '../model/templates'
const route = useRoute(), router = useRouter(), account = useAccountSession()
const items = ref<ResumeSummary[]>([]), facts = ref<ConfirmedProfile | null>(null)
const busy = ref(false), error = ref(''), creating = ref(false), deleteId = ref('')
const name = ref('我的求职简历'), language = ref<'zh-CN' | 'en'>('zh-CN'), design = ref(defaultDesign()), selected = ref<string[]>([])
const targetId = ref(''), target = ref<JobTargetDetails | null>(null)
const available = computed(() => facts.value?.experiences.filter(f => f.originalText.trim() && f.originalText.length <= 6000 && !(f.module === 'SKILL' && f.mastery === 'NOT_MASTERED')) ?? [])
let pending: { fingerprint: string; requestId: string } | null = null
const copies = new Map<string, string>()
async function run(action: () => Promise<void>) { busy.value = true; error.value = ''; try { await action() } catch (e) { error.value = e instanceof Error ? e.message : '操作失败，请重试。' } finally { busy.value = false } }
async function load() { await run(async () => { items.value = await listResumes() }) }
async function prepare() {
  creating.value = true
  await run(async () => { facts.value = await getResumeFacts(); selected.value = [] })
}
function choose(value: JobTargetDetails | null) {
  target.value = value; targetId.value = value?.target.targetId ?? ''
  if (value) name.value = `${value.company} ${value.target.title}`.trim().slice(0, 100)
}
async function create() {
  await run(async () => {
    if (!selected.value.length || selected.value.length > 20) throw new Error('请选择 1–20 条已确认经历。')
    const body = { name: name.value.trim(), language: language.value, design: design.value, targetId: targetId.value, factIds: selected.value }
    const fingerprint = JSON.stringify(body)
    if (pending?.fingerprint !== fingerprint) pending = { fingerprint, requestId: crypto.randomUUID() }
    const value = await createResume({ ...body, requestId: pending.requestId }); pending = null
    await router.push({ path: '/resumes/editor', query: { id: value.id } })
  })
}
async function copy(item: ResumeSummary) { await run(async () => { if (!copies.has(item.id)) copies.set(item.id, crypto.randomUUID()); const value = await copyResume(item.id, item.revision, copies.get(item.id)!); copies.delete(item.id); await router.push({ path: '/resumes/editor', query: { id: value.id } }) }) }
async function remove(item: ResumeSummary) { if (deleteId.value !== item.id) { deleteId.value = item.id; return } await run(async () => { await deleteResume(item.id, item.revision); items.value = await listResumes(); deleteId.value = '' }) }
watch(() => route.query.new, value => { if (value === '1' && !creating.value) void prepare() })
watch(account.epoch, () => { items.value = []; facts.value = null; selected.value = []; targetId.value = ''; target.value = null; creating.value = false; pending = null; error.value = '' })
onMounted(async () => { await load(); targetId.value = typeof route.query.targetId === 'string' ? route.query.targetId : ''; if (route.query.new === '1') await prepare() })
</script>
<template>
  <ResumeLayout><template #actions><button class="primary" :disabled="busy" @click="prepare">＋ 新建简历</button></template>
    <p v-if="error" role="alert" class="error">{{ error }}</p><p v-if="busy" role="status" class="muted">正在处理…</p>
    <section v-if="creating" class="create-grid">
      <form class="card" @submit.prevent="create"><div class="section-heading"><h2>从真实经历开始</h2><button type="button" class="text-button" @click="creating = false">收起</button></div>
        <p class="muted">勾选这份简历要使用的经历，后续可由 AI 按公司岗位建议补充。</p>
        <fieldset :disabled="busy"><label>简历名称<input v-model="name" required maxlength="100"></label><label>内容语言<select v-model="language"><option value="zh-CN">中文</option><option value="en">英文</option></select></label>
        <p class="muted">初始简历直接使用已确认原文；选择英文不会自动翻译，英文表达可在 AI 优化中生成并核对。</p>
        <JobsTargetPicker :target-id="targetId" :disabled="busy" @select="choose" />
        <h3>选择经历 <small>{{ selected.length }} / 20</small></h3>
        <p class="muted">未确认、明确未掌握、正文为空或超过 6000 字的条目不能直接补入，请先在经历库核对整理。</p>
        <p v-if="facts && !available.length" class="empty">还没有可使用的已确认经历。<RouterLink to="/profile">去经历库补充 →</RouterLink></p>
        <label v-for="fact in available" :key="fact.factId" class="fact-option"><input v-model="selected" type="checkbox" :value="fact.factId" :disabled="selected.length >= 20 && !selected.includes(fact.factId)"><span><strong>{{ fact.title }}</strong><small>{{ sectionKinds[fact.module] }} · {{ fact.organization || '单位未填写' }}</small><span class="excerpt">{{ fact.originalText }}</span></span></label>
        <button class="primary" :disabled="!selected.length || busy">创建并进入工作台 →</button></fieldset>
      </form>
      <section class="card"><h2>选择你的简历样式</h2><p class="muted space-bottom">六种模板共享同一份内容，之后可随时切换。</p><TemplateGallery v-model="design.templateId" :disabled="busy" /><p class="muted">默认保留清晰文本结构。双栏模板请在导出后检查阅读顺序。</p></section>
    </section>
    <section v-else-if="!items.length && !busy && !error" class="card empty-state"><span class="large-symbol">▤</span><h2>把你的经历，整理成下一份机会</h2><p class="muted">选择已确认经历，搭配模板，为不同公司分别保存简历。</p><button class="primary" @click="prepare">创建第一份简历</button><RouterLink to="/profile">先完善经历库 →</RouterLink></section>
    <section v-if="items.length" class="resume-cards"><article v-for="item in items" :key="item.id" class="card resume-card"><span class="tag">{{ item.storageMode === 'MYSQL' ? '已保存到账号' : '内存联调 · 重启失效' }}</span><h2>{{ item.name }}</h2><p class="muted">更新于 {{ new Date(item.updatedAt).toLocaleString('zh-CN') }}</p><div class="actions"><RouterLink class="primary link-button" :to="{ path: '/resumes/editor', query: { id: item.id } }">编辑简历</RouterLink><RouterLink :to="{ path: '/resumes/versions', query: { id: item.id } }">历史版本</RouterLink><button :disabled="busy" @click="copy(item)">复制</button><button class="danger" :disabled="busy" @click="remove(item)">{{ deleteId === item.id ? '确认删除此简历及版本' : '删除' }}</button><button v-if="deleteId === item.id" @click="deleteId = ''">取消</button></div></article></section>
  </ResumeLayout>
</template>
<style scoped src="../workspace.css"></style>
