<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { useAccountSession } from '@/modules/account'
import { getTargetDetails, type JobTargetDetails } from '@/modules/jobs'
import ProfileLayout from '../components/ProfileLayout.vue'
import DraftActions from '../components/DraftActions.vue'
import ServerGuestDraft from '../components/ServerGuestDraft.vue'
import ExperienceEditor from '../components/ExperienceEditor.vue'
import { useProfileDraft } from '../composables/useProfileDraft'
import { useProfileSync } from '../composables/useProfileSync'
import { moduleLabels, newExperience } from '../domain/profile'
import { filterExperiences, usableExperience, type LibraryFilter, type ReviewFilter } from '../domain/library'
import type { Experience, ExperienceModule } from '../api/types'
const { state, completeness, touch } = useProfileDraft(), account = useAccountSession()
const sync = useProfileSync()
const route = useRoute(), target = ref<JobTargetDetails | null>(null), targetError = ref('')
let targetRequest = 0
const resumeLocation = computed(() => ({ path: '/resumes', query: { new: '1', ...(target.value ? { targetId: target.value.target.targetId } : {}) } }))
const importLocation = computed(() => ({ path: '/profile/import', query: typeof route.query.targetId === 'string' ? { targetId: route.query.targetId } : {} }))
watch(() => [route.query.targetId, account.epoch.value], async () => {
  const run = ++targetRequest; target.value = null; targetError.value = ''
  if (typeof route.query.targetId !== 'string') return
  try { const value = await getTargetDetails(route.query.targetId); if (run === targetRequest) target.value = value }
  catch { if (run === targetRequest) targetError.value = '此前选择的目标暂不可用，请重新选择岗位。' }
}, { immediate: true })
onBeforeUnmount(() => { targetRequest++ })
const category = ref<LibraryFilter>('ALL'), review = ref<ReviewFilter>('ALL'), query = ref('')
const editing = ref<Experience | null>(null), isNew = ref(false), removing = ref<Experience | null>(null)
const editorTrigger = ref<HTMLElement | null>(null), serverDraftBusy = ref(false), expanded = ref<string[]>([])
const basicOpen = ref(false), removed = ref<Experience | null>(null)
const draftActions = ref<InstanceType<typeof DraftActions> | null>(null)
function readAccount() { saveLocation(); void draftActions.value?.readAccount() }
const ready = computed(() => state.document.experiences.filter(usableExperience).length)
const pending = computed(() => state.document.experiences.filter(e => !e.confirmed).length)
const visible = computed(() => filterExperiences(state.document.experiences, query.value, category.value, review.value))
const categories = computed(() => Object.entries(moduleLabels).map(([key, label]) => ({ key: key as ExperienceModule, label, count: state.document.experiences.filter(e => e.module === key).length })))
const progress = computed(() => Math.round((5 - completeness.value.missing.length) / 5 * 100))
const preferred = ['EDUCATION', 'PROJECT', 'INTERNSHIP', 'SKILL', 'CAMPUS', 'COMPETITION'] as ExperienceModule[]
function editBasic() { state.document.basics.confirmed = false; touch() }
function open(entry: Experience, creating = false) { editorTrigger.value = document.activeElement as HTMLElement; isNew.value = creating; editing.value = JSON.parse(JSON.stringify(entry)) }
function add(module: ExperienceModule = 'PROJECT') {
  if (state.document.experiences.length >= 200) { state.error = '最多保存 200 条经历。'; return }
  open(newExperience(module), true)
}
function closeEditor() { editing.value = null; void nextTick(() => editorTrigger.value?.focus()) }
function complete(entry: Experience) {
  const index = state.document.experiences.findIndex(e => e.factId === entry.factId)
  if (index < 0) state.document.experiences.push(entry); else state.document.experiences[index] = entry
  touch(); category.value = 'ALL'; review.value = 'ALL'; query.value = ''; closeEditor(); void sync.save()
}
function restoreRemoved() { if (!removed.value || state.busy || state.document.experiences.length >= 200) return; if (!state.document.experiences.some(e => e.factId === removed.value!.factId)) state.document.experiences.push(removed.value); removed.value = null; touch(); void sync.save() }
watch(account.epoch, () => { removed.value = null; editing.value = null; removing.value = null })
function remove() { if (!removing.value) return; removed.value = JSON.parse(JSON.stringify(removing.value)); state.document.experiences = state.document.experiences.filter(e => e.factId !== removing.value!.factId); removing.value = null; touch(); void sync.save() }
function toggle(id: string) { expanded.value = expanded.value.includes(id) ? expanded.value.filter(v => v !== id) : [...expanded.value, id] }
function locate(field: string) {
  if (field === 'basics' || field === 'contact') { basicOpen.value = true; void nextTick(() => document.getElementById('basics')?.querySelector('input')?.focus()) }
  else add(field === 'education' ? 'EDUCATION' : 'PROJECT')
}
function saveLocation() { document.getElementById('profile-sync')?.scrollIntoView({ behavior: 'smooth', block: 'center' }); document.getElementById('profile-sync')?.querySelector('button')?.focus({ preventScroll: true }) }
</script>
<template>
  <ProfileLayout title="个人经历库" description="把做过的事存下来，申请不同岗位时，随时挑选、组合成简历。" :pending-content="serverDraftBusy || !!editing">
    <template #actions><RouterLink v-if="state.document.experiences.length" class="text-button" :to="importLocation">导入简历</RouterLink><RouterLink class="secondary-button" :to="resumeLocation">创建简历 →</RouterLink><button type="button" class="primary-button" :disabled="state.busy" @click="add()">＋ 添加经历</button></template>
    <section v-if="!state.document.experiences.length" class="start-options" aria-label="选择开始方式">
      <RouterLink :to="importLocation" class="start-card import-start"><span class="start-icon" aria-hidden="true">↥</span><div><small>已经有简历</small><h2>导入简历，快速建立经历库</h2><p>上传 PDF 或粘贴文字，提取后由你核对。</p></div><span aria-hidden="true">↗</span></RouterLink>
      <div class="start-card"><span class="start-icon pale" aria-hidden="true">＋</span><div><small>还没有简历</small><h2>从一段经历开始记录</h2><p>课程项目、社团活动也值得写进简历。</p></div><button type="button" class="text-button" @click="add('EDUCATION')">开始填写 →</button></div>
    </section>
    <p v-if="removed" class="undo-notice" role="status">已删除“{{ removed.title }}” <button type="button" class="text-button" :disabled="state.busy" @click="restoreRemoved">撤销删除</button></p>
    <div class="library-layout">
      <div class="library-main">
        <section class="library-panel" aria-labelledby="library-title">
          <div class="panel-heading"><div><h2 id="library-title">我的经历 <span>{{ state.document.experiences.length }}</span></h2><p>一段经历记录一次，可用于多份简历。</p></div><span class="draft-status">{{ sync.busy.value ? '正在保存…' : sync.synced.value ? '已保存到账号' : sync.needsReview.value ? '待核对账号资料' : '修改将自动保存' }}</span></div>
          <div class="filter-row"><label class="search"><span class="sr-only">搜索经历</span><input v-model="query" type="search" placeholder="搜索经历、学校或公司"></label><label><span class="sr-only">按核对状态筛选</span><select v-model="review"><option value="ALL">全部状态</option><option value="PENDING">待核对</option><option value="READY">可用于简历</option></select></label></div>
          <div class="category-tabs" aria-label="按经历类别筛选"><button type="button" :aria-pressed="category === 'ALL'" @click="category = 'ALL'">全部 {{ state.document.experiences.length }}</button><button v-for="item in categories.filter(c => c.count || preferred.includes(c.key))" :key="item.key" type="button" :aria-pressed="category === item.key" @click="category = item.key">{{ item.label }} <span v-if="item.count">{{ item.count }}</span></button></div>
          <div v-if="!state.document.experiences.length" class="library-empty"><div class="empty-pages" aria-hidden="true"><span></span><span><b></b><i></i><i></i><i></i></span></div><h3>你的下一份简历，从这里开始</h3><p>先记录一段教育经历，再添加一个你做过的项目。<br>不需要一次写完，随时回来补充。</p><button type="button" class="primary-button" @click="add('EDUCATION')">＋ 添加第一段经历</button><RouterLink :to="importLocation">或导入已有简历</RouterLink><button v-if="account.isAuthenticated.value" type="button" class="text-button empty-account-read" @click="readAccount">以前保存过？读取账号中的经历 →</button></div>
          <div v-else-if="!visible.length" class="no-results"><h3>没有找到对应经历</h3><p>试试其他关键词，或查看全部经历。</p><button class="secondary-button" @click="query = ''; category = 'ALL'; review = 'ALL'">清除筛选</button></div>
          <div v-else class="experience-list">
            <article v-for="entry in visible" :key="entry.factId" class="experience-card">
              <div class="entry-top"><span class="category-label">{{ entry.module === 'CUSTOM' ? entry.customModule : moduleLabels[entry.module] }}</span><span class="review-label" :class="{ ready: usableExperience(entry) }">{{ usableExperience(entry) ? '✓ 可用于简历' : entry.confirmed ? entry.originalText.length > 6000 ? '已确认 · 描述需精简' : entry.module === 'SKILL' && entry.mastery === 'NOT_MASTERED' ? '明确不会 · 不用于简历' : '已确认 · 待补描述' : '待核对' }}</span></div>
              <h3>{{ entry.title }}</h3><p class="entry-meta">{{ entry.organization || '未填写学校或组织' }}<span v-if="entry.startDate || entry.endDate"> · {{ entry.startDate || '未填起始时间' }} — {{ entry.endDate || '至今' }}</span></p>
              <p class="entry-description" :class="{ expanded: expanded.includes(entry.factId) }">{{ entry.originalText || '还没有描述，点击编辑补充你做过的事。' }}</p>
              <div class="entry-bottom"><span>{{ entry.source.origin === 'MANUAL' ? '手动记录' : entry.source.origin === 'PDF_IMPORT' ? '从 PDF 导入' : '从文字导入' }}</span><div><button v-if="entry.originalText.length > 120" class="text-button" @click="toggle(entry.factId)">{{ expanded.includes(entry.factId) ? '收起' : '展开全文' }}</button><button class="text-button" :aria-label="`编辑${entry.title}`" :disabled="state.busy" @click="open(entry)">{{ entry.confirmed ? '编辑' : '核对与编辑' }}</button><button class="delete-button" :aria-label="`删除${entry.title}`" :disabled="state.busy" @click="removing = entry">删除</button></div></div>
              <div v-if="removing?.factId === entry.factId" class="delete-confirm" role="alert"><p>确认删除“{{ entry.title }}”？确认后自动保存到经历库。</p><button class="secondary-button" @click="removing = null">取消</button> <button class="danger-button" @click="remove">确认删除</button></div>
            </article>
          </div>
          <div v-if="state.document.experiences.length" class="add-types"><span>继续积累</span><button v-for="key in preferred" :key="key" class="text-button" :disabled="state.busy" @click="add(key)">＋ {{ moduleLabels[key] }}</button><button class="text-button" :disabled="state.busy" @click="add('CUSTOM')">其他经历</button></div>
        </section>
        <details id="basics" class="library-panel basics-panel" :open="basicOpen" @toggle="basicOpen = ($event.target as HTMLDetailsElement).open"><summary><span>基本信息与联系方式<small>{{ state.document.basics.name || '用于简历页眉' }}</small></span><span class="summary-status">{{ state.document.basics.confirmed ? '已核对' : '去完善' }}</span></summary><form @submit.prevent><p class="small">至少填写姓名和一种联系方式，核对后可用于生成简历。</p><div class="grid"><label>姓名<input v-model="state.document.basics.name" autocomplete="name" maxlength="100" @input="editBasic"></label><label>所在城市 · 选填<input v-model="state.document.basics.city" maxlength="100" @input="editBasic"></label><label>联系电话<input v-model="state.document.basics.phone" type="tel" autocomplete="tel" maxlength="100" @input="editBasic"></label><label>邮箱<input v-model="state.document.basics.email" type="email" autocomplete="email" maxlength="200" @input="editBasic"></label></div><label class="check"><input v-model="state.document.basics.confirmed" type="checkbox" @change="touch">我已核对基本信息与联系方式</label></form></details>
        <div id="profile-save"><DraftActions ref="draftActions" /></div>
        <details class="advanced"><summary>登录前的资料接续</summary><ServerGuestDraft @busy="serverDraftBusy = $event" /></details>
      </div>
      <aside class="library-aside">
        <section class="progress-panel"><span class="aside-kicker">经历库概览</span><div class="ready-count"><strong>{{ ready }}</strong><span>条经历可用于简历</span></div><div class="mini-counts"><span><b>{{ pending }}</b> 待核对</span><span><b>{{ categories.filter(c => c.count).length }}</b> 类经历</span></div><div class="completion-heading"><strong>资料准备度</strong><span>{{ progress }}%</span></div><progress :value="progress" max="100" aria-label="资料准备度"></progress><p class="small">按 5 项基础资料统计，不代表简历质量评分。</p><ul class="checklist"><li v-for="item in completeness.missing" :key="item.field"><RouterLink v-if="item.field === 'preferences'" to="/profile/preferences">○ {{ item.message }} <span>→</span></RouterLink><button v-else type="button" @click="locate(item.field)">○ {{ item.message }} <span>→</span></button></li><li v-if="completeness.complete" class="complete">✓ 基础资料已准备好</li></ul></section>
        <section class="next-panel"><span class="aside-kicker">接下来</span><h2>让经历用起来</h2><p v-if="target" class="target-context"><small>已选择目标岗位</small><strong>{{ target.company }} · {{ target.target.title }}</strong><span>补齐经历后，可带着这个目标生成简历。</span></p><p v-if="targetError" class="small" role="alert">{{ targetError }}</p><RouterLink to="/jobs" class="next-link"><span><strong>还没确定方向？</strong><small>按经历与偏好寻找岗位</small></span><b aria-hidden="true">→</b></RouterLink><RouterLink to="/jobs/jd" class="next-link"><span><strong>已有心仪岗位？</strong><small>粘贴 JD，明确目标要求</small></span><b aria-hidden="true">→</b></RouterLink><RouterLink :to="resumeLocation" class="create-resume">选择模板，生成简历 →</RouterLink><p class="small">{{ account.isAuthenticated.value ? '经历会自动保存；创建简历时可直接勾选已确认经历。' : '可先整理经历；生成简历和 AI 优化需要登录。' }}</p></section>
        <div class="tip-panel"><strong>经历越完整，表达越有底气</strong><p>记录“背景 → 我的行动 → 实际结果”。没有实习？课程设计、竞赛、社团经历都可以成为亮点。</p><RouterLink to="/ai-tools/photo">制作证件照 · 可选 →</RouterLink><small>照片在独立工具中管理。</small></div>
      </aside>
    </div>
    <ExperienceEditor v-if="editing" :key="editing.factId" :entry="editing" :is-new="isNew" @complete="complete" @close="closeEditor" />
  </ProfileLayout>
</template>
<style scoped src="../library.css"></style>

<style scoped>.undo-notice{display:flex;gap:12px;align-items:center;padding:12px 16px;background:#edf5ef;border:1px solid #cadbd0;border-radius:8px;font-size:14px}.undo-notice button{min-height:40px}</style>
