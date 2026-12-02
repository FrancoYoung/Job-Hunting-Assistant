<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { RouterLink, useRouter, type RouteLocationRaw } from 'vue-router'
import { usableExperience } from '@/modules/profile'
import { useJourneyResources } from '../useJourneyResources'
import { journeyProfileEditLink } from '../journeyProfileLink'
import { useAccountSession } from '../session'
import { journeyProgress, journeySteps, useJobJourney, type JourneyStep } from '../journey'

const account = useAccountSession(), journey = useJobJourney(), router = useRouter(), state = journey.state
watch([account.status, () => account.user.value?.userId], () => {
  journey.bindOwner(account.isAuthenticated.value ? account.user.value?.userId ?? null : null)
}, { immediate: true, flush: 'sync' })
const resources = useJourneyResources(account, state)
const { profile, completeness, target: targetRead, resume: resumeRead, conversation: chatRead, resumes: listRead, availability } = resources
const target = computed(() => targetRead.data)
const resume = computed(() => resumeRead.data)
const conversation = computed(() => chatRead.data)
const resumes = computed(() => listRead.data ?? [])
const aiConfigured = computed(() => availability.data?.configured)
const factsSummary = computed(() => {
  if (!account.isAuthenticated.value) return '登录后读取'
  if (profile.state === 'ready' && profile.data) return `${profile.data.experiences.filter(usableExperience).length} 条可用经历`
  return profile.state === 'error' ? '暂时无法读取' : '正在读取…'
})
const selectedResume = ref('')
watch(() => resume.value?.id, id => { selectedResume.value = id ?? '' })
const stepNavigation = ref<HTMLElement | null>(null)
const stepPanel = ref<HTMLElement | null>(null)
const version = computed(() => resume.value?.versions.find(value => value.id === resume.value?.currentVersionId))
const done = computed(() => journeyProgress({ completeness: completeness.state === 'ready' ? completeness.data : null,
  targetId: state.value.targetId, loadedTargetId: target.value?.target.targetId ?? '', resumeId: resume.value?.id ?? '',
  versionId: version.value?.id ?? '', resumeTargetId: version.value?.snapshot.targetId ?? '',
  sections: version.value?.snapshot.sections.length ?? 0, exported: state.value.exported }))
const completed = computed(() => done.value.filter(Boolean).length)
const active = computed(() => journeySteps[state.value.step - 1]!)
const mismatched = computed(() => !!resume.value && !!target.value && version.value?.snapshot.targetId !== target.value.target.targetId)
const conversationMatches = computed(() => !!conversation.value && conversation.value.base.resumeId === resume.value?.id &&
  conversation.value.base.versionId === version.value?.id && conversation.value.base.targetId === state.value.targetId)
const reviewReady = computed(() => conversationMatches.value && conversation.value?.state === 'ENDED' && conversation.value.result?.status === 'READY')

function selectStep(step: JourneyStep) {
  journey.step(step)
  void nextTick(() => { stepPanel.value?.focus({ preventScroll: true }); stepNavigation.value?.scrollIntoView({ block: 'start', behavior: 'smooth' }) })
}
function go(step: JourneyStep, to: RouteLocationRaw) { journey.start(step); void router.push(to) }
function jobQuery() { return state.value.targetId ? { targetId: state.value.targetId } : {} }
function editor(review = false): RouteLocationRaw { return { path: '/resumes/editor', query: { id: state.value.resumeId, ...jobQuery(), ...(review && reviewReady.value ? { conversationId: state.value.conversationId } : {}) } } }
function createResume() { go(3, { path: '/resumes', query: { new: '1', ...jobQuery() } }) }
function editResume(review = false) { go(state.value.step === 4 ? 4 : 3, editor(review)) }
function optimize() { go(4, { path: '/ai-tools', query: { resumeId: resume.value?.id, versionId: version.value?.id, ...jobQuery(), ...(conversationMatches.value ? { conversationId: state.value.conversationId } : {}) } }) }
function chooseResume() { const chosen = resumes.value.find(value => value.id === selectedResume.value); if (chosen) { journey.start(3); journey.resume(chosen.id, chosen.currentVersionId) } }
function restart() { if (window.confirm('重新开始一轮向导？账号中的经历、岗位和简历都会保留。')) { journey.reset(); selectedResume.value = '' } }
</script>

<template>
  <section class="job-guide" aria-labelledby="guide-title">
    <header class="guide-heading"><div><p class="eyebrow">求职向导</p><h1 id="guide-title">从经历到简历，四步完成</h1><p class="lead">先整理真实经历，再为目标岗位准备一份能直接投递的简历。</p></div><button v-if="account.isAuthenticated.value" class="quiet" @click="resources.refreshAll">刷新全部进度</button></header>
    <nav ref="stepNavigation" class="guide-progress" aria-label="求职四步进度">
      <button v-for="step in journeySteps" :key="step.id" :class="{ current: state.step === step.id, complete: done[step.id - 1] }" :aria-current="state.step === step.id ? 'step' : undefined" @click="selectStep(step.id)"><span class="step-number">{{ step.id }}</span><span class="step-text"><strong>{{ step.title }}</strong><small>{{ done[step.id - 1] ? '已完成 · 可返回查看' : step.detail }}</small></span></button>
    </nav>
    <div v-if="!account.isAuthenticated.value" class="guide-notice"><div><strong>先看看岗位，再决定是否登录</strong><span>岗位可以直接浏览；登录后才能保存经历、简历和求职进度。</span></div><div class="guide-notice-actions"><RouterLink class="secondary-link" to="/jobs">浏览岗位</RouterLink><RouterLink class="primary-link" :to="{ path: '/account', query: { redirect: '/' } }">登录 / 注册</RouterLink></div></div>
    <p v-if="journey.storageError.value" class="guide-warning" role="status">{{ journey.storageError.value }}</p>
    <div class="guide-layout">
      <article ref="stepPanel" class="step-panel" tabindex="-1" :aria-label="`第 ${state.step} 步：${active.title}`">
        <div class="panel-kicker"><span>第 {{ state.step }} 步 / 共 4 步</span><span v-if="done[state.step - 1]" class="done-label">本步已完成</span><span v-else>按自己的节奏，随时回来继续</span></div>
        <template v-if="state.step === 1">
          <h2>先把做过的事，变成简历素材</h2><p class="step-description">不必一开始就写得漂亮。先记录项目、实习或校园经历，再核对事实，后面可以反复用于不同简历。</p>
          <div v-if="account.isAuthenticated.value" class="step-status" aria-live="polite">
            <strong v-if="done[0]">已完成必填项自检</strong>
            <template v-else-if="completeness.state === 'ready' && completeness.data?.missing.length">
              <strong>还有 {{ completeness.data.missing.length }} 项资料待补齐</strong>
              <ul class="missing-fields">
                <li v-for="item in completeness.data.missing" :key="item.field">
                  <RouterLink :to="journeyProfileEditLink(item.field, state.targetId)" @click="journey.start(1)">{{ item.message }} →</RouterLink>
                </li>
              </ul>
              <p>求职偏好可直接填写，其他资料在经历库的“资料准备度”中逐项核对。</p>
            </template>
            <p v-else-if="completeness.state === 'error'" role="alert">必填项自检暂时无法读取。<button class="inline-action" @click="completeness.retry()">重试自检</button></p>
            <p v-else>{{ completeness.state === 'loading' ? '正在核对已保存的必填项…' : '尚未确认资料完整度。' }}</p>
          </div>
          <div class="entry-options"><button class="entry-option" @click="go(1, { path: '/profile/import', query: jobQuery() })"><span>已经有简历</span><strong>导入已有简历 <b>↗</b></strong><small>上传或粘贴内容，提取后逐项核对。</small></button><button class="entry-option" @click="go(1, { path: '/profile', query: jobQuery() })"><span>还没有简历</span><strong>从一段经历开始 <b>→</b></strong><small>课程项目、社团活动也值得记录。</small></button></div>
          <div class="step-tip"><strong>下一步会用到什么？</strong><p>已确认的原始经历将作为简历和 AI 优化的事实依据，避免生成没有做过的内容。</p></div>
          <footer><span>核对并保存必填资料后，可继续选岗。</span><button class="primary" @click="done[0] ? selectStep(2) : go(1, '/profile')">{{ done[0] ? '继续选择目标岗位 →' : '前往整理经历 →' }}</button></footer>
        </template>
        <template v-else-if="state.step === 2">
          <h2>这份简历，准备投向哪里？</h2><p class="step-description">选择一个具体机会，把岗位要求保存为目标。之后写简历和使用 AI 时，都围绕同一份要求展开。</p>
          <div v-if="targetRead.state === 'loading'" class="step-status" role="status">正在读取已选岗位…</div>
          <div v-else-if="targetRead.state === 'error'" class="step-status" role="alert">
            <strong>{{ targetRead.unavailable ? '原岗位已失效或当前账号无法访问，请重新选择。' : '暂时无法读取已选岗位。你的选择已保留。' }}</strong>
            <button class="inline-action" @click="targetRead.retry()">重试岗位</button>
          </div>
          <div v-else-if="target" class="step-status"><span class="done-label">已保存岗位目标</span><h3>{{ target.target.title }}</h3><p>{{ target.company || '由已核对的岗位描述建立' }} · {{ target.target.coreRequirements.length }} 项核心要求</p></div><div v-else class="step-status"><strong>还没有选择本轮目标</strong><p>进入下面任一入口，核对要求后点击“保存岗位目标”，再返回向导。</p></div>
          <div class="job-entries"><button @click="go(2, '/jobs')"><strong>浏览招聘职位 →</strong><small>从现有招聘信息中挑选机会</small></button><button @click="go(2, '/jobs/recruitment')"><strong>先看看公司 →</strong><small>按公司查看其招聘信息</small></button><button @click="go(2, '/jobs/jd')"><strong>粘贴岗位 JD →</strong><small>已有招聘描述，核对后保存目标</small></button></div>
          <div class="step-tip"><strong>一个目标，对应一份有重点的简历</strong><p>之后更换目标也没关系。向导会提示你重新检查简历，原有简历版本仍会保留。</p></div>
          <footer><span>保存目标后，再核对简历是否面向本次申请。</span><button class="primary" :disabled="!done[1]" @click="selectStep(3)">继续生成简历 →</button></footer>
        </template>
        <template v-else-if="state.step === 3">
          <h2>为这个目标，组织一份简历</h2><p class="step-description">先挑选喜欢的模板，进入工作台后添加真实经历、调整顺序和排版，再填写名称保存。</p>
          <div v-if="resume" class="step-status"><strong>{{ resume.name }}</strong><p>{{ done[2] ? '已保存内容，且已关联本轮岗位目标。' : mismatched ? '这份简历尚未保存本轮目标。进入工作台确认目标并保存后，本步才会完成。' : '进入工作台添加经历、关联岗位目标并保存。' }}</p><button class="inline-action" @click="editResume()">继续编辑这份简历 →</button></div>
          <div class="resume-options"><button class="create-option" @click="createResume"><strong>选择模板，创建简历 →</strong><span>空白草稿在首次添加内容并确认名称后才保存。</span></button><div class="existing-option"><label for="guide-resume">或接着使用已有简历</label>
            <p v-if="listRead.state === 'error'" role="alert">暂时无法读取简历列表。<button class="inline-action" @click="listRead.retry()">重试列表</button></p><div><select id="guide-resume" v-model="selectedResume" :disabled="!resumes.length"><option value="">{{ listRead.state === 'loading' ? '正在读取简历…' : listRead.state === 'error' ? '列表暂不可用' : resumes.length ? '选择一份已保存的简历' : '暂无已保存的简历' }}</option><option v-for="item in resumes" :key="item.id" :value="item.id">{{ item.name }}</option></select><button class="quiet" :disabled="!selectedResume" @click="chooseResume">使用</button></div></div></div>
          <div v-if="!done[0] || !done[1]" class="step-tip"><strong>还差一点准备</strong><p v-if="!done[0]">回到第一步查看必填项的自检结果。</p><p v-if="!done[1]">本轮还没有可读取的岗位目标。可以先做简历，之后返回第 2 步补选。</p></div>
          <footer><span>以已保存、包含经历且关联本轮目标的简历为准。</span><button class="primary" :disabled="!done[2]" @click="selectStep(4)">继续优化与导出 →</button></footer>
        </template>
        <template v-else>
          <h2>{{ done[3] ? '这份简历，已经准备好带走了' : '让重点更清楚，再由你确认' }}</h2><p class="step-description">AI 可以结合岗位要求与你对话，整理修改建议。每一项都由你核对事实、决定是否采纳，最后回到工作台导出。</p>
          <div v-if="done[3]" class="step-status"><span class="done-label">本轮已完成 PDF 导出</span><h3>{{ resume?.name }}</h3><p>记录对应当前保存版本。以后修改内容或更换目标，需要重新检查并导出。</p></div>
          <div v-else-if="!done[2]" class="step-status"><strong>先准备一份面向本轮目标的简历</strong><p>请在第 3 步添加经历、关联目标并保存，再继续优化与导出。</p><button class="inline-action" @click="selectStep(3)">返回生成简历 →</button></div>
          <template v-else><div class="step-status">
            <p v-if="availability.state === 'error'" role="alert">AI 服务状态读取失败。<button class="inline-action" @click="availability.retry()">重试 AI 状态</button></p>
            <p v-else-if="availability.state === 'loading'" role="status">正在查询 AI 服务状态…</p>
            <strong v-else>{{ aiConfigured ? 'AI 定向优化可用' : aiConfigured === false ? 'AI 服务尚未配置' : '暂时无法确认 AI 服务状态' }}</strong><p>{{ aiConfigured ? '进入后选择当前简历与目标，确认使用 AI，再开始对话。结束后审核修改候选。' : '你仍可在工作台手动调整、检查 PDF 并下载，完成这一轮准备。' }}</p><button v-if="aiConfigured" class="primary" @click="optimize">{{ conversationMatches ? '继续本轮 AI 优化 →' : '开始 AI 定向优化 →' }}</button></div><p v-if="chatRead.state === 'loading'" role="status">正在读取已有对话…</p>
            <p v-if="chatRead.state === 'error'" role="alert">{{ chatRead.unavailable ? '原对话已失效或当前账号无法访问。' : '暂时无法读取已有对话。' }} <button class="inline-action" @click="chatRead.retry()">重试对话</button></p>
            <div v-if="conversation" class="conversation-note"><strong>{{ !conversationMatches ? '原对话基于旧版本，请基于当前简历重新优化' : conversation.adoption?.status === 'ADOPTED' ? '这轮建议已有采纳记录' : reviewReady ? '修改候选已生成，等待你审核' : '已有本轮对话记录' }}</strong><p>对话和建议不会自动覆盖简历。结束对话后，可回到工作台逐项审核。</p><button v-if="reviewReady" class="inline-action" @click="editResume(true)">前往工作台审核候选 →</button></div></template>
          <div class="step-tip"><strong>完成标准：检查并下载 PDF</strong><p>只开启对话、生成建议或采纳修改都不会直接完成本步。在工作台确认保存，再点击“下载 PDF”。</p></div>
          <footer><span>是否使用 AI，由你决定。</span><button class="primary" :disabled="!done[2]" @click="editResume()">{{ done[3] ? '查看已完成的简历 →' : '前往工作台导出 PDF →' }}</button></footer>
        </template>
      </article>
      <aside class="guide-summary" aria-label="本轮求职准备摘要"><div class="summary-heading"><span>本轮准备</span><strong>{{ completed }}<small> / 4 步</small></strong><progress :value="completed" max="4" aria-label="已完成步骤" /><p>{{ completed === 4 ? '四步已完成，可以开始准备下一次申请。' : `当前：${active.title}` }}</p></div><dl><div><dt>真实经历</dt><dd>{{ factsSummary }}</dd><button v-if="profile.state === 'error'" class="inline-action" @click="profile.retry()">重试经历数量</button></div><div><dt>目标岗位</dt><dd>{{ target?.target.title || (state.targetId ? '目标待重新读取' : '尚未选择') }}</dd><small v-if="target?.company">{{ target.company }}</small></div><div><dt>当前简历</dt><dd>{{ resume?.name || (resumeRead.unavailable ? '原简历已失效或当前账号无法访问' : state.resumeId ? '简历待重新读取' : '尚未选择') }}</dd><button v-if="resumeRead.state === 'error'" class="inline-action" @click="resumeRead.retry()">重试当前简历</button><small v-if="resume">{{ mismatched ? '待关联本轮目标' : done[2] ? '已保存，可继续优化' : '待补充内容或目标' }}</small></div></dl><p class="local-note">向导在当前浏览器按账号记住步骤和引用；经历、岗位与简历以账号保存的内容为准。</p><button v-if="state.targetId || state.resumeId" class="inline-action restart" @click="restart">开始另一轮准备</button></aside>
    </div><p class="guide-bottom">四个步骤都可以返回调整。熟悉流程后，也可以直接使用顶部的业务入口。</p>
  </section>
</template>

<style scoped>
.job-guide{max-width:1216px;margin:12px auto 24px;color:#294436}.guide-heading{display:flex;align-items:center;justify-content:space-between;gap:24px;margin-bottom:30px}.eyebrow{font-size:13px;font-weight:600;color:#1d6b50;letter-spacing:2px;margin:0 0 12px}h1{font-size:30px;line-height:1.4;margin:0 0 12px;letter-spacing:-.5px}.lead{font-size:14px;color:#6a7f73;margin:0;line-height:1.8}.quiet{background:#fff;border:1px solid #d7e2db;border-radius:7px;padding:10px 14px;color:#496757;font-size:13px;white-space:nowrap}.guide-progress{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));background:#fff;border:1px solid #dce5de;border-radius:12px;padding:22px 12px;margin-bottom:26px}.guide-progress button{position:relative;display:flex;align-items:center;gap:12px;text-align:left;background:none;border:0;padding:4px 16px;color:#6b7d72;min-width:0}.guide-progress button:not(:last-child):after{content:'→';position:absolute;right:-4px;color:#b4c7ba}.step-number{display:grid;place-items:center;width:34px;height:34px;flex-shrink:0;border:1px solid #d6e1da;border-radius:50%;font-size:15px}.step-text{display:flex;flex-direction:column;gap:6px;min-width:0}.step-text strong{font-size:14px}.step-text small{font-size:11px;line-height:1.5}.guide-progress .current{color:#1d6b50}.current .step-number{background:#1d6b50;border-color:#1d6b50;color:#fff}.complete:not(.current) .step-number{background:#e6f1e9;color:#246344;border-color:#cce0d2}.guide-notice,.guide-warning{padding:15px 20px;margin-bottom:22px;border:1px solid #d4e5d9;border-radius:9px;font-size:13px;line-height:1.8;background:#ecf5ef}.guide-notice{display:flex;justify-content:space-between;gap:16px}.guide-notice a{color:#1d6b50;white-space:nowrap}.guide-warning{background:#fff9ec;border-color:#ede1bb;color:#795e24}.guide-warning p{margin:3px 0}.guide-layout{display:grid;grid-template-columns:minmax(0,1fr) 280px;align-items:start;gap:24px}.step-panel,.guide-summary{background:#fff;border:1px solid #dce5de;border-radius:12px;min-width:0}.step-panel{padding:28px}.panel-kicker{display:flex;justify-content:space-between;gap:12px;font-size:11px;color:#7a8d80;margin-bottom:24px}.panel-kicker>span:first-child{color:#577962;letter-spacing:1px}h2{font-size:23px;line-height:1.5;margin:0 0 14px}.step-description{font-size:14px;line-height:1.9;color:#6c8073;margin:0 0 24px}.step-status{padding:20px 22px;background:#f0f6f1;border:1px solid #dceade;border-radius:9px;margin:22px 0}.step-status p,.step-tip p,.conversation-note p{font-size:13px;line-height:1.9;color:#6b7e71;margin:8px 0 0}.step-status h3{font-size:18px;margin:10px 0}.done-label{color:#267044;font-size:12px;font-weight:600}.entry-options{display:grid;grid-template-columns:1fr 1fr;gap:14px}.entry-option{display:flex;flex-direction:column;gap:10px;min-width:0;padding:20px;text-align:left;background:#fff;border:1px solid #dce5de;border-radius:9px;color:#294436}.entry-option>span{font-size:11px;color:#7b8b80}.entry-option strong{font-size:16px;display:flex;justify-content:space-between;gap:12px}.entry-option b{font-weight:400;color:#3c7656}.entry-option small{font-size:12px;line-height:1.8;color:#718477}.entry-option:hover,.job-entries button:hover{border-color:#87af94;background:#fafcf9}.step-tip{border-top:1px solid #e8eee9;padding-top:22px;margin-top:26px}.step-tip>strong{font-size:13px}.step-panel footer{border-top:1px solid #e8eee9;display:flex;justify-content:space-between;align-items:center;gap:20px;padding-top:22px;margin-top:26px}.step-panel footer>span{font-size:11px;color:#7f8f83;line-height:1.7;max-width:280px}.primary{background:#1d6b50;border:1px solid #1d6b50;border-radius:7px;color:#fff;padding:12px 16px;font-size:13px;line-height:1.6}.step-status>.primary{margin-top:16px}.primary:disabled,.quiet:disabled{opacity:.5;cursor:default}.inline-action{border:0;background:none;color:#1d6b50;padding:10px 0 0;text-align:left;font-size:13px}.job-entries{display:grid;gap:10px}.job-entries button{display:flex;justify-content:space-between;align-items:center;gap:12px;background:#fff;border:1px solid #dce5de;border-radius:8px;padding:17px 18px;color:#365e45;text-align:left}.job-entries strong{font-size:14px}.job-entries small{font-size:12px;color:#7a8b7f}.resume-options{display:grid;gap:20px}.create-option{background:#fff;border:1px solid #96b59f;border-radius:9px;display:flex;flex-direction:column;align-items:start;gap:12px;text-align:left;padding:22px;color:#1d6b50}.create-option strong{font-size:16px}.create-option span{font-size:12px;line-height:1.7;color:#748779}.existing-option label{display:block;font-size:13px;color:#66806d;margin-bottom:10px}.existing-option>div{display:flex;gap:10px}.existing-option select{min-width:0;flex:1;border:1px solid #d5e0d8;border-radius:7px;padding:11px;background:#fff;color:#3d5e49;font-size:13px}.conversation-note{padding:18px 0}.conversation-note>strong{font-size:14px}.guide-summary{overflow:hidden}.summary-heading{padding:24px;background:#f0f6f1;border-bottom:1px solid #dce5de}.summary-heading>span{display:block;font-size:12px;color:#64816c}.summary-heading>strong{display:block;font-size:34px;line-height:1.4;font-weight:600;color:#356744;margin:10px 0}.summary-heading strong small{font-size:14px;font-weight:400;color:#779180}.summary-heading progress{display:block;width:100%;height:6px;appearance:none;border:0;border-radius:10px;background:#dce9df;overflow:hidden}.summary-heading progress::-webkit-progress-bar{background:#dce9df}.summary-heading progress::-webkit-progress-value{background:#76a483}.summary-heading progress::-moz-progress-bar{background:#76a483}.summary-heading p{font-size:12px;line-height:1.8;color:#698271;margin:13px 0 0}.guide-summary dl{margin:0;padding:0 24px}.guide-summary dl>div{padding:20px 0;border-bottom:1px solid #e8eee9}.guide-summary dt{font-size:11px;color:#829386;margin-bottom:8px}.guide-summary dd{margin:0;font-size:14px;line-height:1.6;font-weight:600;overflow-wrap:anywhere}.guide-summary dl small{display:block;font-size:11px;color:#789080;line-height:1.6;margin-top:5px}.local-note{font-size:11px;line-height:1.9;color:#88978c;margin:20px 24px}.restart{margin:0 24px 24px;padding:0}.guide-bottom{font-size:12px;color:#819386;text-align:center;line-height:1.8;margin:24px 0 0}button{cursor:pointer;font-family:inherit}button:focus-visible,a:focus-visible,select:focus-visible{outline:2px solid #2b7c55;outline-offset:4px}button:hover:not(:disabled).primary{background:#195e45}@media(min-width:1250px){.guide-summary{position:sticky;top:24px}}@media(max-width:950px){.guide-layout{grid-template-columns:minmax(0,1fr) 235px;gap:18px}.step-panel{padding:22px}.guide-progress button{padding:4px 10px;gap:8px}.step-text small{font-size:10px}.entry-options{grid-template-columns:1fr}.job-entries button{align-items:start;flex-direction:column}.step-panel footer{align-items:start;flex-direction:column;gap:12px}}@media(max-width:700px){.job-guide{margin:0 auto 16px}.guide-heading{align-items:start;margin-bottom:22px;gap:12px}.guide-heading>.quiet{font-size:11px;padding:8px;flex-shrink:0}h1{font-size:23px}.eyebrow{font-size:12px}.lead{font-size:12px}.guide-progress{grid-template-columns:repeat(2,minmax(0,1fr));padding:12px 8px;gap:18px 6px;margin-bottom:18px}.guide-progress button{gap:10px;padding:3px 8px}.guide-progress button:after{display:none}.step-text strong{font-size:12px}.step-text small{font-size:10px}.step-number{width:28px;height:28px;font-size:13px}.guide-layout{grid-template-columns:1fr}.step-panel{padding:20px}.panel-kicker{gap:10px;font-size:10px;margin-bottom:20px}.panel-kicker>span:last-child:not(.done-label){max-width:130px;text-align:right}h2{font-size:20px}.step-description{font-size:13px}.step-status{padding:17px}.guide-notice{flex-direction:column;gap:6px;padding:14px}.summary-heading>strong{font-size:28px}.guide-bottom{text-align:left}.entry-option{padding:18px}.step-panel footer>.primary{width:100%}}
</style>

<style scoped>
.missing-fields { display: grid; gap: 8px; padding-left: 20px; }
.missing-fields a { color: #246543; }
.guide-notice { align-items: center; }
.guide-notice > div:first-child { display: grid; gap: 3px; }
.guide-notice strong { color: #2b5f43; font-size: 14px; }
.guide-notice span { color: #5f7667; }
.guide-notice-actions { display: flex; align-items: center; gap: 10px; flex-shrink: 0; }
.guide-notice-actions a { display: inline-flex; align-items: center; padding: 9px 13px; border-radius: 7px; text-decoration: none; }
.guide-notice-actions .secondary-link { border: 1px solid #bfd5c7; color: #246543; background: #fff; }
.guide-notice-actions .primary-link { border: 1px solid #1d6b50; color: #fff; background: #1d6b50; }
@media (max-width: 700px) {
  .guide-notice { align-items: stretch; }
  .guide-notice-actions { flex-wrap: wrap; }
}
</style>
