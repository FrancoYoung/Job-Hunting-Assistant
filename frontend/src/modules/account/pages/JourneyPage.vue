<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { RouterLink, useRouter, type RouteLocationRaw } from 'vue-router'
import { loadProfile, usableExperience } from '@/modules/profile'
import { getTargetDetails, type JobTargetDetails } from '@/modules/jobs'
import { getResume, listResumes, type ResumeSummary, type ResumeView } from '@/modules/resume'
import { loadCopilotAvailability, loadCopilotReview, type CopilotConversation } from '@/modules/ai-tools'
import { useAccountSession } from '../session'
import { journeyProgress, journeySteps, useJobJourney, type JourneyStep } from '../journey'

const account = useAccountSession(), journey = useJobJourney(), router = useRouter(), state = journey.state
const busy = ref(false), factsLoaded = ref(false), facts = ref(0), resumes = ref<ResumeSummary[]>([])
const target = ref<JobTargetDetails | null>(null), resume = ref<ResumeView | null>(null)
const conversation = ref<CopilotConversation | null>(null), aiConfigured = ref<boolean | null>(null)
const errors = ref<string[]>([]), selectedResume = ref('')
const stepNavigation = ref<HTMLElement | null>(null)
const stepPanel = ref<HTMLElement | null>(null)
let generation = 0
const version = computed(() => resume.value?.versions.find(value => value.id === resume.value?.currentVersionId))
const done = computed(() => journeyProgress({ profileLoaded: factsLoaded.value, usableFacts: facts.value,
  targetId: state.value.targetId, loadedTargetId: target.value?.target.targetId ?? '', resumeId: resume.value?.id ?? '',
  versionId: version.value?.id ?? '', resumeTargetId: version.value?.snapshot.targetId ?? '',
  sections: version.value?.snapshot.sections.length ?? 0, exported: state.value.exported }))
const completed = computed(() => done.value.filter(Boolean).length)
const active = computed(() => journeySteps[state.value.step - 1]!)
const mismatched = computed(() => !!resume.value && !!target.value && version.value?.snapshot.targetId !== target.value.target.targetId)
const conversationMatches = computed(() => !!conversation.value && conversation.value.base.resumeId === resume.value?.id &&
  conversation.value.base.versionId === version.value?.id && conversation.value.base.targetId === state.value.targetId)
const reviewReady = computed(() => conversationMatches.value && conversation.value?.state === 'ENDED' && conversation.value.result?.status === 'READY')

async function refresh() {
  const ticket = ++generation, identity = account.epoch.value, refs = { ...state.value }
  errors.value = []; factsLoaded.value = false; facts.value = 0; resumes.value = []; target.value = null; resume.value = null
  conversation.value = null; aiConfigured.value = null
  if (!account.isAuthenticated.value) { busy.value = false; return }
  busy.value = true
  const results = await Promise.allSettled([loadProfile(), listResumes(), loadCopilotAvailability(),
    refs.targetId ? getTargetDetails(refs.targetId) : Promise.resolve(null),
    refs.resumeId ? getResume(refs.resumeId) : Promise.resolve(null),
    refs.conversationId ? loadCopilotReview(refs.conversationId) : Promise.resolve(null)] as const)
  if (ticket !== generation || identity !== account.epoch.value) return
  const [profileResult, listResult, aiResult, targetResult, resumeResult, conversationResult] = results
  if (profileResult.status === 'fulfilled') { facts.value = profileResult.value.experiences.filter(usableExperience).length; factsLoaded.value = true }
  else errors.value.push('账号经历读取失败，请刷新重试。')
  if (listResult.status === 'fulfilled') resumes.value = listResult.value
  else errors.value.push('简历列表读取失败，请刷新重试。')
  if (aiResult.status === 'fulfilled') aiConfigured.value = aiResult.value.configured
  else errors.value.push('AI 服务状态暂时无法读取，仍可手动编辑简历。')
  if (targetResult.status === 'fulfilled') target.value = targetResult.value
  else errors.value.push('上次选择的岗位目标无法读取，请重新选择。')
  if (resumeResult.status === 'fulfilled') resume.value = resumeResult.value
  else errors.value.push('上次选择的简历无法读取，请从已有简历重新选择。')
  if (conversationResult.status === 'fulfilled') conversation.value = conversationResult.value
  else errors.value.push('上次的 AI 对话无法读取，可在 AI 工具中查看历史记录。')
  selectedResume.value = resume.value?.id ?? ''; busy.value = false
}
watch([account.status, () => account.user.value?.userId], () => journey.bindOwner(account.isAuthenticated.value ? account.user.value?.userId ?? null : null), { immediate: true })
watch([account.epoch, account.status, () => state.value.targetId, () => state.value.resumeId, () => state.value.versionId,
  () => state.value.conversationId], refresh, { immediate: true })
onBeforeUnmount(() => { generation += 1 })
function selectStep(step: JourneyStep) {
  journey.step(step)
  void nextTick(() => {
    stepPanel.value?.focus({ preventScroll: true })
    stepNavigation.value?.scrollIntoView({ block: 'nearest', behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth' })
  })
}
function go(step: JourneyStep, to: RouteLocationRaw) { journey.start(step); void router.push(to) }
function jobQuery() { return state.value.targetId ? { targetId: state.value.targetId } : {} }
function editor(review = false): RouteLocationRaw { return { path: '/resumes/editor', query: { id: state.value.resumeId, ...jobQuery(), ...(review && reviewReady.value ? { conversationId: state.value.conversationId } : {}) } } }
function createResume() { go(3, { path: '/resumes', query: { new: '1', ...jobQuery() } }) }
function editResume(review = false) { go(state.value.step === 4 ? 4 : 3, editor(review)) }
function optimize() { go(4, { path: '/ai-tools', query: { resumeId: resume.value?.id, versionId: version.value?.id, ...jobQuery(), ...(conversationMatches.value ? { conversationId: state.value.conversationId } : {}) } }) }
function chooseResume() { const chosen = resumes.value.find(value => value.id === selectedResume.value); if (chosen) { journey.start(3); journey.resume(chosen.id, chosen.currentVersionId) } }
function restart() { if (window.confirm('重新开始一轮向导？账号中的经历、岗位和简历都会保留。')) { journey.reset(); void refresh() } }
</script>

<template>
  <section class="job-guide" aria-labelledby="guide-title" :aria-busy="busy">
    <header class="guide-cover">
      <div><h1 id="guide-title">求职向导<span aria-hidden="true">。</span></h1><p>从一段经历出发，为一个目标岗位准备简历。</p></div>
      <img src="../assets/journey-map.webp" width="1100" height="363" alt="" class="guide-map">
    </header>

    <nav ref="stepNavigation" class="guide-progress" aria-label="求职四步进度">
      <button v-for="step in journeySteps" :key="step.id" type="button" :class="{ current: state.step === step.id, complete: done[step.id - 1] }" :aria-current="state.step === step.id ? 'step' : undefined" aria-controls="guide-step" @click="selectStep(step.id)">
        <span class="step-number" aria-hidden="true">{{ done[step.id - 1] ? '✓' : `0${step.id}` }}</span>
        <span class="step-text"><strong>{{ step.title }}</strong><small>{{ done[step.id - 1] ? '已完成，可返回查看' : step.detail }}</small></span>
      </button>
    </nav>
    <div v-if="errors.length || journey.storageError.value" class="guide-warning" role="status"><p v-for="message in errors" :key="message">{{ message }}</p><p v-if="journey.storageError.value">{{ journey.storageError.value }}</p></div>

    <div class="guide-layout">
      <article id="guide-step" ref="stepPanel" class="step-panel" tabindex="-1" :aria-label="`第 ${state.step} 步，${active.title}`">
        <div :key="state.step" class="step-content">
          <div class="panel-kicker">第 {{ state.step }} 步<span v-if="done[state.step - 1]" class="done-label">已完成</span></div>
          <template v-if="state.step === 1">
            <h2>把经历整理成简历素材</h2><p class="step-description">导入一份已有简历，或记下项目里你负责的工作、用过的方法和取得的结果。</p>
            <div class="entry-options">
              <button class="entry-option" @click="go(1, { path: '/profile/import', query: jobQuery() })"><span class="entry-icon import-icon" aria-hidden="true">↓</span><span><strong>导入已有简历</strong><small>上传 PDF 或粘贴文字，逐条核对经历。</small></span><b aria-hidden="true">↗</b></button>
              <button class="entry-option" @click="go(1, { path: '/profile', query: jobQuery() })"><span class="entry-icon" aria-hidden="true">＋</span><span><strong>从一段经历开始</strong><small>手动整理项目、实习或校园活动。</small></span><b aria-hidden="true">→</b></button>
            </div>
            <div class="step-tip"><strong>完成这一步</strong><p>在经历库核对并保存至少一条经历，之后就能把它选入不同岗位的简历。</p></div>
            <button v-if="done[0]" class="primary" @click="selectStep(2)">继续选择目标岗位 <span aria-hidden="true">→</span></button>
          </template>
          <template v-else-if="state.step === 2">
            <h2>选择这份简历的投递目标</h2><p class="step-description">浏览招聘职位，或带入你找到的岗位描述。核对要求后，点「保存岗位目标」。</p>
            <div v-if="target" class="step-status"><strong>{{ target.target.title }}</strong><p>{{ target.company || '已核对的岗位描述' }} · {{ target.target.coreRequirements.length }} 项核心要求</p></div>
            <div class="job-entries">
              <button @click="go(2, '/jobs')"><strong>浏览招聘职位</strong><small>按岗位、城市和学历筛选</small><b aria-hidden="true">→</b></button>
              <button @click="go(2, '/jobs/recruitment')"><strong>按公司查职位</strong><small>查看目标企业的招聘信息</small><b aria-hidden="true">→</b></button>
              <button @click="go(2, '/jobs/jd')"><strong>粘贴岗位 JD</strong><small>从招聘描述提取核心要求</small><b aria-hidden="true">→</b></button>
            </div>
            <button class="primary" :disabled="!done[1]" @click="selectStep(3)">继续生成简历 <span aria-hidden="true">→</span></button>
          </template>
          <template v-else-if="state.step === 3">
            <h2>为目标岗位组织一份简历</h2><p class="step-description">从模板开始，挑选相关经历并调整顺序；也可以接着编辑已有版本。</p>
            <div v-if="resume" class="step-status"><strong>{{ resume.name }}</strong><p>{{ done[2] ? '已保存内容，并已关联本轮岗位目标。' : mismatched ? '当前简历关联了其他岗位，请在工作台确认本轮目标后保存。' : '请在工作台添加经历、关联岗位目标并保存。' }}</p><button class="inline-action" @click="editResume()">继续编辑这份简历 →</button></div>
            <div class="job-entries"><button @click="createResume"><strong>选择模板，创建简历</strong><small>第一次添加内容时命名并保存</small><b aria-hidden="true">→</b></button></div>
            <div v-if="resumes.length" class="existing-option"><label for="guide-resume">或使用已有简历</label><div><select id="guide-resume" v-model="selectedResume"><option value="">选择一份已保存的简历</option><option v-for="item in resumes" :key="item.id" :value="item.id">{{ item.name }}</option></select><button class="quiet" :disabled="!selectedResume" @click="chooseResume">使用</button></div></div>
            <div v-if="!done[0] || !done[1]" class="step-tip"><strong>本轮尚待补齐</strong><p v-if="!done[0]">在经历库确认素材后，才能选入简历。</p><p v-if="!done[1]">可以先建简历，再回到第 2 步补选岗位目标。</p></div>
            <button class="primary" :disabled="!done[2]" @click="selectStep(4)">继续优化与导出 <span aria-hidden="true">→</span></button>
          </template>
          <template v-else>
            <h2>{{ done[3] ? '这份简历已导出' : '核对最后一版，再导出 PDF' }}</h2><p class="step-description">你可以手动编辑，或让 AI 对照岗位要求提出修改建议。审核后，在工作台保存并下载。</p>
            <div v-if="done[3]" class="step-status"><strong>{{ resume?.name }}</strong><p>已导出当前版本；修改内容或更换岗位后需要重新导出。</p></div>
            <div v-else-if="!done[2]" class="step-status"><strong>先准备一份与目标关联的简历</strong><p>请在第 3 步添加经历、关联岗位并保存。</p><button class="inline-action" @click="selectStep(3)">返回生成简历 →</button></div>
            <template v-else>
              <div class="step-status"><strong>{{ aiConfigured ? 'AI 定向优化可用' : aiConfigured === false ? 'AI 服务尚未配置' : '暂时无法确认 AI 服务状态' }}</strong><p>{{ aiConfigured ? '选择当前简历与目标，确认使用 AI 后即可开始对话。' : '仍可在工作台手动调整、核对并下载 PDF。' }}</p><button v-if="aiConfigured" class="inline-action" @click="optimize">{{ conversationMatches ? '继续本轮 AI 优化 →' : '开始 AI 定向优化 →' }}</button></div>
              <div v-if="conversation" class="step-tip"><strong>{{ !conversationMatches ? '原对话基于旧版本，可基于当前简历重新优化' : conversation.adoption?.status === 'ADOPTED' ? '这轮建议已有采纳记录' : reviewReady ? '修改建议已生成，等待审核' : '已有本轮对话记录' }}</strong><button v-if="reviewReady" class="inline-action" @click="editResume(true)">前往工作台审核建议 →</button></div>
            </template>
            <button class="primary" :disabled="!done[2]" @click="editResume()">{{ done[3] ? '查看已导出的简历 →' : '前往工作台导出 PDF →' }}</button>
          </template>
        </div>
      </article>
      <aside class="guide-summary" aria-label="本轮求职准备摘要">
        <div class="summary-title"><h2>本轮准备</h2><button v-if="account.isAuthenticated.value" class="inline-action" :disabled="busy" @click="refresh">{{ busy ? '检查中…' : '刷新进度' }}</button></div>
        <template v-if="account.isAuthenticated.value">
          <p class="steps-count"><strong>{{ completed }}</strong> / 4 步已完成</p><progress :value="completed" max="4" aria-label="已完成步骤" />
          <dl><div><dt>可用经历</dt><dd>{{ factsLoaded ? `${facts} 条` : busy ? '读取中…' : '读取失败' }}</dd></div><div><dt>目标岗位</dt><dd>{{ target?.target.title || (state.targetId ? '待重新读取' : '尚未选择') }}</dd></div><div><dt>当前简历</dt><dd>{{ resume?.name || (state.resumeId ? '待重新读取' : '尚未选择') }}</dd></div></dl>
          <p class="local-note">当前浏览器会记住这轮准备所用的岗位与简历。</p><button v-if="state.targetId || state.resumeId" class="inline-action" @click="restart">开始另一轮准备</button>
        </template>
        <template v-else>
          <p>登录后可查看已确认的经历、目标岗位和简历版本，下次从当前步骤接着准备。</p>
          <RouterLink class="primary summary-login" :to="{ path: '/account', query: { redirect: '/journey' } }">登录 / 注册 <span aria-hidden="true">→</span></RouterLink>
          <RouterLink class="browse" to="/jobs">先浏览招聘职位 <span aria-hidden="true">↗</span></RouterLink>
        </template>
      </aside>
    </div>
  </section>
</template>
<style scoped src="./home.css"></style>
