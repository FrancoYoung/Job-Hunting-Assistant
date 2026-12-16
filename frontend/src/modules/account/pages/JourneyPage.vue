<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { RouterLink, useRouter, type RouteLocationRaw } from 'vue-router'
import { usableExperience, type MissingField } from '@/modules/profile'
import { useAccountSession } from '../session'
import { accountProfileEditLink } from '../useAccountProfileOverview'
import { useJourneyResources } from '../useJourneyResources'
import { journeyProgress, journeySteps, matchesJourneyConversation, useJobJourney, type JourneyStep } from '../journey'

const account = useAccountSession()
const journey = useJobJourney()
const state = journey.state
const router = useRouter()
const selectedResume = ref('')
const stepNavigation = ref<HTMLElement | null>(null)
const stepPanel = ref<HTMLElement | null>(null)
watch([account.isAuthenticated, () => account.user.value?.userId], ([authenticated, userId]) => {
  selectedResume.value = ''
  journey.bindOwner(authenticated ? userId ?? null : null)
}, { immediate: true, flush: 'sync' })

const { profile, completeness, resumes, target, resume, availability, conversation, refreshAll } =
  useJourneyResources(account, state)
const factCount = computed(() => profile.data?.experiences.filter(usableExperience).length)
const chosen = computed(() => resumes.data?.find(row => row.id === selectedResume.value))
watch(() => resume.data?.id, id => { selectedResume.value = id ?? '' })
const version = computed(() => resume.data?.versions.find(row => row.id === resume.data?.currentVersionId))
const done = computed(() => journeyProgress({
  completeness: completeness.state === 'ready' ? completeness.data : null,
  targetId: state.value.targetId,
  loadedTargetId: target.data?.target.targetId ?? '',
  resumeId: resume.data?.id ?? '',
  versionId: version.value?.id ?? '',
  resumeRevision: version.value?.snapshot.revision ?? '',
  resumeTargetId: version.value?.snapshot.targetId ?? '',
  sections: version.value?.snapshot.sections.length ?? 0,
  exported: state.value.exported,
}))
const completed = computed(() => done.value.filter(Boolean).length)
const active = computed(() => journeySteps[state.value.step - 1]!)
const mismatched = computed(() => !!version.value && !!target.data && version.value.snapshot.targetId !== target.data.target.targetId)
const conversationMatches = computed(() => conversation.data?.source === 'MODULE_SNAPSHOT' &&
  matchesJourneyConversation(conversation.data.base, version.value?.snapshot, state.value.targetId))
const reviewReady = computed(() => {
  const chat = conversation.data
  return conversationMatches.value && chat?.state === 'ENDED' && chat.result?.status === 'READY' &&
    chat.adoption?.status === 'NOT_ADOPTED' && (!chat.autoAdoption || chat.autoAdoption.state === 'FAILED')
})
const conversationNotice = computed(() => {
  const chat = conversation.data
  if (chat?.adoption?.status === 'ADOPTED' && chat.adoption.currentVersion && chat.adoption.versionId === version.value?.id) {
    return '本轮修改已采纳，可查看并下载新版本。'
  }
  if (!conversationMatches.value) return '当前简历或岗位已更新，请基于最新内容开始优化。'
  if (reviewReady.value) return '修改建议已生成，等待审核。'
  return '已有本轮对话记录。'
})

function fillMissing(field: MissingField['field']) {
  const edit = accountProfileEditLink(field)
  go(1, { path: edit.path, query: { ...edit.query, ...jobQuery() } })
}
function selectStep(step: JourneyStep) {
  journey.step(step)
  void nextTick(() => {
    stepPanel.value?.focus({ preventScroll: true })
    stepNavigation.value?.scrollIntoView({ block: 'nearest', behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth' })
  })
}
function go(step: JourneyStep, to: RouteLocationRaw) {
  journey.start(step)
  void router.push(to)
}
function jobQuery() {
  return state.value.targetId ? { targetId: state.value.targetId } : {}
}
function createResume() {
  go(3, { path: '/resumes', query: { new: '1', ...jobQuery() } })
}
function editResume(review = false) {
  if (!resume.data) return
  const query = { id: resume.data.id, ...jobQuery(), ...(review && reviewReady.value ? { conversationId: state.value.conversationId } : {}) }
  go(state.value.step === 4 ? 4 : 3, { path: '/resumes/editor', query })
}
function optimize() {
  if (!done.value[2] || !availability.data?.configured) return
  go(4, {
    path: '/ai-tools',
    query: {
      resumeId: resume.data?.id,
      versionId: version.value?.id,
      ...jobQuery(),
      ...(conversationMatches.value ? { conversationId: state.value.conversationId } : {}),
    },
  })
}
function chooseResume() {
  if (!chosen.value) return
  journey.start(3)
  journey.resume(chosen.value.id, chosen.value.currentVersionId)
}
function restart() {
  if (!window.confirm('重新开始一轮向导？账号中的经历、岗位和简历都会保留。')) return
  journey.reset()
  selectedResume.value = ''
}
</script>

<template>
  <section class="job-guide" aria-labelledby="guide-title">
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
    <div v-if="journey.storageError.value" class="guide-warning" role="status">{{ journey.storageError.value }}</div>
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
            <div v-if="account.isAuthenticated.value" class="step-tip" aria-live="polite">
              <strong v-if="done[0]">必填资料已核对并保存</strong>
              <template v-else-if="completeness.state === 'ready' && completeness.data?.missing.length">
                <strong>还有 {{ completeness.data.missing.length }} 项资料待补齐</strong>
                <ul class="missing-fields">
                  <li v-for="item in completeness.data.missing" :key="item.field">
                    <button class="inline-action" type="button" @click="fillMissing(item.field)">
                      {{ item.message }} <span aria-hidden="true">→</span>
                    </button>
                  </li>
                </ul>
              </template>
              <p v-else-if="completeness.state === 'loading'">正在核对已保存的必填项…</p>
              <template v-else>
                <p>暂时无法读取自检结果。</p>
                <button class="inline-action" @click="completeness.retry()">重试自检</button>
              </template>
            </div>
            <button v-if="done[0]" class="primary" @click="selectStep(2)">继续选择目标岗位 <span aria-hidden="true">→</span></button>
          </template>
          <template v-else-if="state.step === 2">
            <h2>选择这份简历的投递目标</h2><p class="step-description">浏览招聘职位，或带入你找到的岗位描述。核对要求后，点「保存岗位目标」。</p>
            <div v-if="target.state === 'loading'" class="step-status" role="status">正在读取已选岗位…</div>
            <div v-else-if="target.state === 'error'" class="step-status" role="alert">
              <strong>{{ target.unavailable ? '原岗位已失效或当前账号无法访问，请重新选择。' : '暂时无法读取已选岗位。你的选择已保留。' }}</strong>
              <button class="inline-action" @click="target.retry()">重试岗位</button>
            </div>
            <div v-else-if="target.data && done[1]" class="step-status">
              <strong>{{ target.data.target.title }}</strong>
              <p>{{ target.data.company || '已核对的岗位描述' }} · {{ target.data.target.coreRequirements.length }} 项核心要求</p>
              <RouterLink v-if="account.isAuthenticated.value" class="inline-action" :to="{ name: 'ApplicationsPage', query: { targetId: state.targetId } }">
                加入投递追踪 <span aria-hidden="true">→</span>
              </RouterLink>
            </div>
            <div class="job-entries">
              <button @click="go(2, '/jobs')"><strong>浏览招聘职位</strong><small>按岗位、城市和学历筛选</small><b aria-hidden="true">→</b></button>
              <button @click="go(2, '/jobs/recruitment')"><strong>按公司查职位</strong><small>查看目标企业的招聘信息</small><b aria-hidden="true">→</b></button>
              <button @click="go(2, '/jobs/jd')"><strong>粘贴岗位 JD</strong><small>从招聘描述提取核心要求</small><b aria-hidden="true">→</b></button>
            </div>
            <button class="primary" :disabled="!done[1]" @click="selectStep(3)">继续生成简历 <span aria-hidden="true">→</span></button>
          </template>
          <template v-else-if="state.step === 3">
            <h2>为目标岗位组织一份简历</h2><p class="step-description">从模板开始，挑选相关经历并调整顺序；也可以接着编辑已有版本。</p>
            <div v-if="resume.data" class="step-status">
              <strong>{{ resume.data.name }}</strong>
              <p v-if="done[2]">已保存内容，并已关联本轮岗位目标。</p>
              <p v-else-if="mismatched">当前简历关联了其他岗位，请在工作台确认本轮目标后保存。</p>
              <p v-else-if="target.state !== 'error' && target.state !== 'loading'">请在工作台添加经历、关联岗位并保存。</p>
              <button class="inline-action" @click="editResume()">继续编辑这份简历 →</button>
            </div>
            <div class="job-entries"><button @click="createResume"><strong>选择模板，创建简历</strong><small>第一次添加内容时命名并保存</small><b aria-hidden="true">→</b></button></div>
            <p v-if="resumes.state === 'loading'" class="step-description" role="status">正在读取简历列表…</p>
            <div v-else-if="resumes.state === 'error'" class="step-status" role="alert">
              <p>暂时无法读取简历列表。</p>
              <button class="inline-action" @click="resumes.retry()">重试列表</button>
            </div>
            <div v-else-if="resumes.data?.length" class="existing-option">
              <label for="guide-resume">或使用已有简历</label>
              <div>
                <select id="guide-resume" v-model="selectedResume">
                  <option value="">选择一份已保存的简历</option>
                  <option v-for="item in resumes.data" :key="item.id" :value="item.id">{{ item.name }}</option>
                </select>
                <button class="quiet" :disabled="!chosen" @click="chooseResume">使用</button>
              </div>
            </div>
            <div v-if="!done[0] || !state.targetId" class="step-tip">
              <strong>本轮尚待补齐</strong>
              <button v-if="!done[0]" class="inline-action" @click="selectStep(1)">返回第 1 步查看必填项</button>
              <p v-if="!state.targetId">可以先建简历，再回到第 2 步补选岗位目标。</p>
            </div>
            <button class="primary" :disabled="!done[2]" @click="selectStep(4)">继续优化与导出 <span aria-hidden="true">→</span></button>
          </template>
          <template v-else>
            <h2>{{ done[3] ? '这份简历已导出' : '核对最后一版，再导出 PDF' }}</h2><p class="step-description">你可以手动编辑，或让 AI 对照岗位要求提出修改建议。审核后，在工作台保存并下载。</p>
            <div v-if="done[3]" class="step-status">
              <strong>{{ resume.data?.name }}</strong>
              <p>已发起当前内容的下载。修改简历或更换岗位后需要重新导出。</p>
              <RouterLink class="inline-action" :to="{ name: 'ApplicationsPage', query: { targetId: state.targetId, fromExport: '1' } }">
                记录投递计划 <span aria-hidden="true">→</span>
              </RouterLink>
            </div>
            <div v-else-if="resume.state === 'loading' || target.state === 'loading'" class="step-status" role="status">正在读取简历与岗位…</div>
            <div v-else-if="resume.state === 'error' || target.state === 'error'" class="step-status" role="alert">
              <p>请重新读取本轮资料，再核对下载版本。</p>
              <button v-if="target.state === 'error'" class="inline-action" @click="target.retry()">重试岗位</button>
              <button v-if="resume.state === 'error'" class="inline-action" @click="resume.retry()">重试当前简历</button>
            </div>
            <div v-else-if="!done[2]" class="step-status"><strong>先准备一份与目标关联的简历</strong><p>请在第 3 步添加经历、关联岗位并保存。</p><button class="inline-action" @click="selectStep(3)">返回生成简历 →</button></div>
            <template v-else>
              <p v-if="state.exported" class="step-tip">上次导出后简历有更新，请重新下载当前内容。</p>
              <div class="step-status" aria-live="polite">
                <strong v-if="availability.state === 'loading'">正在读取 AI 服务状态…</strong>
                <template v-else-if="availability.state === 'error'">
                  <strong>暂时无法读取 AI 服务状态。</strong>
                  <button class="inline-action" @click="availability.retry()">重试 AI 状态</button>
                </template>
                <template v-else-if="availability.data?.configured">
                  <strong>AI 定向优化可用</strong>
                  <button class="inline-action" @click="optimize">{{ conversationMatches ? '继续本轮 AI 优化 →' : '开始 AI 定向优化 →' }}</button>
                </template>
                <strong v-else>AI 服务尚未配置</strong>
                <p v-if="!availability.data?.configured">仍可在工作台手动调整、核对并下载 PDF。</p>
              </div>
              <p v-if="conversation.state === 'loading'" role="status">正在读取本轮对话…</p>
              <div v-else-if="conversation.state === 'error'" class="step-tip" role="alert">
                <p>{{ conversation.unavailable ? '原对话已失效或当前账号无法访问。' : '暂时无法读取已有对话。' }}</p>
                <button class="inline-action" @click="conversation.retry()">重试对话</button>
              </div>
              <div v-else-if="conversation.data" class="step-tip">
                <strong>{{ conversationNotice }}</strong>
                <button v-if="reviewReady" class="inline-action" @click="editResume(true)">前往工作台审核建议 →</button>
              </div>
            </template>
            <button class="primary" :disabled="!done[2]" @click="editResume()">{{ done[3] ? '查看已导出的简历 →' : '前往工作台导出 PDF →' }}</button>
          </template>
        </div>
      </article>
      <aside class="guide-summary" aria-label="本轮求职准备摘要">
        <div class="summary-title"><h2>本轮准备</h2><button v-if="account.isAuthenticated.value" class="inline-action" @click="refreshAll">刷新进度</button></div>
        <template v-if="account.isAuthenticated.value">
          <p class="steps-count"><strong>{{ completed }}</strong> / 4 步已完成</p><progress :value="completed" max="4" aria-label="已完成步骤" />
          <dl aria-live="polite">
            <div>
              <dt>可用经历</dt>
              <dd v-if="profile.state === 'error'"><button class="inline-action" @click="profile.retry()">重试经历数量</button></dd>
              <dd v-else>{{ factCount === undefined ? '读取中…' : `${factCount} 条` }}</dd>
            </div>
            <div>
              <dt>目标岗位</dt>
              <dd v-if="target.state === 'error'"><button class="inline-action" @click="target.retry()">重新读取岗位</button></dd>
              <dd v-else>{{ target.data?.target.title || (state.targetId ? '读取中…' : '尚未选择') }}</dd>
            </div>
            <div>
              <dt>当前简历</dt>
              <dd v-if="resume.state === 'error'">
                <span v-if="resume.unavailable">原简历无法访问。</span>
                <button class="inline-action" @click="resume.retry()">重新读取简历</button>
              </dd>
              <dd v-else>{{ resume.data?.name || (state.resumeId ? '读取中…' : '尚未选择') }}</dd>
            </div>
          </dl>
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
