<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { useResumeChat } from '../composables/useResumeChat'
import { conversationStateLabel } from '../model/workspace'
import { renderSafeMarkdown } from '../model/markdown'
import ConversationReview from '../components/ConversationReview.vue'
import ResumeScorePanel from '../components/ResumeScorePanel.vue'
const chat = useResumeChat()
const route = useRoute()
const { workspace, current, version, resumeId, targetId, selected, resumeName, message, consent, autoSave, shareContact, loading, busy, locked, canSend, error, details, extraBusy, transcript, deleteConfirm, send, act, supplement, acceptSuggestion, streamingText, streamActive, agentSteps, questionAnswers, questionSelections, canSyncFacts, factSyncConsent, pendingAnswers, cardAnswer, toggleQuestionOption, chooseQuestionUncertain, clearQuestionUncertain, submitAnswers, stop } = chat
const sendHint = computed(() => {
  if (workspace.info.value?.configured === false) return 'AI 服务暂不可用，已有简历和会话仍可查看。'
  if (!version.value && !current.value) return '先选择或创建一份简历，再开始优化。'
  if (version.value && !current.value && !consent.value) return '首次发送前，请勾选下方的本轮处理授权。'
  return message.value.trim() ? 'Ctrl / ⌘ + Enter 发送' : '输入修改需求，Ctrl / ⌘ + Enter 发送。'
})
const isHome = computed(() => !resumeId.value && !route.query.conversationId && !current.value && !version.value)
const heading = computed(() => selected.value?.name || resumeName.value || (current.value ? '历史简历会话' : '简历对话'))
const nextRoundResume = computed(() => current.value?.source === 'MODULE_SNAPSHOT' &&
  workspace.resumes.value.find(item => item.id === current.value?.base.resumeId))
const latestConversation = computed(() => workspace.conversations.value[0] ?? null)
const composer = ref<HTMLTextAreaElement>()
const scoreDetails = ref<HTMLDetailsElement>()
const copiedIndex = ref<number | null>(null)
function usePrompt(prompt: string) {
  message.value = prompt
  composer.value?.focus()
}
async function openScoreDrawer() {
  details.value = true
  await nextTick()
  if (scoreDetails.value) {
    scoreDetails.value.open = true
    scoreDetails.value.scrollIntoView({ behavior: 'smooth', block: 'start' })
  }
}
async function copyReply(index: number, text: string) {
  try {
    await navigator.clipboard.writeText(text)
    copiedIndex.value = index
    window.setTimeout(() => { if (copiedIndex.value === index) copiedIndex.value = null }, 1800)
  } catch { /* Clipboard permission denied */ }
}
const suggestions = [
  { icon: '↗', title: '突出项目亮点', prompt: '请帮我梳理项目经历的重点，让职责和成果更清晰，保留真实事实。' },
  { icon: '◎', title: '贴合目标岗位', prompt: '请对照当前目标岗位，找出简历还可以补充哪些已确认经历。' },
  { icon: '≋', title: '精简简历表达', prompt: '请检查冗长和重复的表达，在不改变事实的前提下精简内容。' },
]
function hotkey(event: KeyboardEvent) { if ((event.ctrlKey || event.metaKey) && event.key === 'Enter' && !event.isComposing) { event.preventDefault(); void send() } }
</script>
<template>
  <div class="chat-workbench" :class="{ 'with-context': details && (current || version), 'tool-home': isHome }">
    <div class="chat-main">
      <header class="chat-heading" :class="{ 'welcome-heading': isHome }">
        <div class="heading-copy">
          <h1 :title="isHome ? undefined : heading">{{ isHome ? 'AI 工具' : heading }}</h1>
          <p v-if="current">{{ conversationStateLabel(current.state) }} · {{ current.source === 'MODULE_SNAPSHOT' ? '基于已保存简历' : '历史手动资料' }}</p>
          <p v-else-if="version">新会话 · {{ version.label }} · {{ version.snapshot.language === 'en' ? '英文简历' : '中文简历' }}</p>
          <p v-else-if="isHome">优化简历表述、为简历评分、准备证件照，或翻译求职材料。</p>
        </div>
        <div v-if="current || version" class="chat-heading-actions">
          <RouterLink v-if="resumeId && !selected" :to="{ path: '/resumes/editor', query: { id: resumeId } }">打开简历 ↗</RouterLink>
          <button v-if="current" type="button" :disabled="extraBusy" @click="openScoreDrawer">简历评分</button>
          <button v-if="current || version" :aria-expanded="details" :disabled="extraBusy" @click="details = !details">{{ details ? '收起依据' : '查看简历与岗位' }}</button>
          <button v-if="current" :disabled="busy || loading" @click="act('refresh')">刷新状态</button>
        </div>
        <div v-else-if="isHome" class="glass-dialogue" aria-hidden="true"><i></i><b></b></div>
      </header>
      <p v-if="error" class="chat-error" role="alert">{{ error }}
        <button v-if="!loading && !version && !current && !isHome" type="button" @click="chat.load">重新读取</button>
      </p>
      <p v-if="workspace.info.value?.configured === false" class="chat-service-note" role="status">AI 服务暂不可用，暂时无法发送消息或翻译，已有会话仍可查看。</p>
      <div ref="transcript" class="chat-transcript" aria-live="polite" :aria-busy="locked">
        <div v-if="isHome" class="tool-home-grid">
          <section class="start-panel" aria-labelledby="start-title">
            <header class="start-heading">
              <span class="dialogue-icon" aria-hidden="true"></span>
              <div><h2 id="start-title">简历对话与优化</h2><p>{{ targetId ? '已带入目标岗位，选择一份简历即可开始定向优化。' : '选择一份简历，讨论措辞、项目经历和岗位要求。' }}</p></div>
            </header>
            <p v-if="workspace.loading.value && !workspace.resumes.value.length" class="resource-status" role="status">正在读取简历…</p>
            <div v-else-if="workspace.resumes.value.length" class="resume-quick-picks">
              <RouterLink v-for="item in workspace.resumes.value.slice(0, 4)" :key="item.id" :to="{ path: '/ai-tools', query: { resumeId: item.id, ...(targetId ? { targetId } : {}) } }" :title="item.name">
                <i class="file-icon" aria-hidden="true"></i><strong>{{ item.name }}</strong><span class="pick-arrow" aria-hidden="true">→</span>
              </RouterLink>
            </div>
            <div v-else-if="!workspace.error.value" class="new-resume">
              <p>简历库还是空的，先创建并保存第一份简历。</p>
              <RouterLink class="welcome-create" :to="{ path: '/resumes', query: { new: '1', ...(targetId ? { targetId } : {}) } }">创建简历 <span aria-hidden="true">→</span></RouterLink>
            </div>
            <p v-else class="resource-status">暂时无法取得简历列表。</p>
          </section>
          <nav class="quick-tools" aria-label="其他简历工具">
            <RouterLink v-if="latestConversation" :to="{ path: '/ai-tools', query: { ...(latestConversation.resumeId ? { resumeId: latestConversation.resumeId } : {}), conversationId: latestConversation.id } }">
              <i class="tool-icon score-icon" aria-hidden="true">分</i>
              <span><strong>简历评分</strong><small>进入最近会话，从清晰度、事实支撑和岗位覆盖打分</small></span>
              <span class="pick-arrow" aria-hidden="true">→</span>
            </RouterLink>
            <RouterLink to="/ai-tools/photo">
              <i class="tool-icon portrait-icon" aria-hidden="true"></i>
              <span><strong>证件照</strong><small>调整照片背景、正装与裁切尺寸</small></span>
              <span class="pick-arrow" aria-hidden="true">↗</span>
            </RouterLink>
            <RouterLink to="/ai-tools/translate">
              <i class="tool-icon language-icon" aria-hidden="true">译</i>
              <span><strong>中英互译</strong><small>导入简历段落或粘贴求职信一键互译</small></span>
              <span class="pick-arrow" aria-hidden="true">↗</span>
            </RouterLink>
          </nav>
        </div>
        <p v-else-if="loading" class="chat-loading" role="status">正在读取简历与会话…</p>
        <section v-else-if="version && !current" class="chat-welcome">
          <h2>想先修改哪一部分？</h2>
          <p>选一个方向起草消息，或写下具体需求。</p>
          <div class="prompt-starters">
            <button v-for="item in suggestions" :key="item.title" type="button" @click="usePrompt(item.prompt)">
              <span class="prompt-icon" aria-hidden="true">{{ item.icon }}</span><strong>{{ item.title }}</strong><small>{{ item.prompt }}</small>
            </button>
          </div>
          <p class="welcome-version">已读取 {{ version.snapshot.sections.length }} 段经历 · {{ targetId || version.snapshot.targetId ? '已绑定目标岗位' : '通用优化（未选择岗位）' }} <RouterLink v-if="!targetId && !version.snapshot.targetId" :to="{ path:'/resumes/editor', query:{ id:resumeId } }">选择目标岗位 →</RouterLink></p>
        </section>
        <div v-else-if="current" class="conversation-content">
          <p v-if="!current.messages.length" class="empty-conversation">会话已准备好，描述一下这份简历想改进的地方。</p>
          <article v-for="(turn, index) in current.messages" :key="index" class="chat-turn" :class="turn.role">
            <div class="turn-author">
              <span aria-hidden="true">{{ turn.role === 'user' ? '你' : '✳' }}</span>
              <strong>{{ turn.role === 'user' ? '你' : '简历助手' }}</strong>
              <button v-if="turn.role !== 'user'" type="button" class="copy-turn" @click="copyReply(index, turn.content)">{{ copiedIndex === index ? '已复制' : '复制' }}</button>
            </div>
            <p v-if="turn.role === 'user'">{{ turn.content }}</p>
            <div v-else class="markdown-body" v-html="renderSafeMarkdown(turn.content)"></div>
          </article>
          <article v-if="streamActive && streamingText" class="chat-turn assistant streaming-reply">
            <div class="turn-author"><span aria-hidden="true">✳</span><strong>简历助手 · 正在回复</strong></div>
            <div class="markdown-body" v-html="renderSafeMarkdown(streamingText)"></div>
            <small>回复完成前为临时内容</small>
          </article>
          <ol v-if="agentSteps.length" class="agent-steps" aria-label="执行进度"><li v-for="(step, i) in agentSteps" :key="i">{{ step.message }}</li></ol>
          <section v-if="(current.questions?.length || pendingAnswers) && current.state === 'OPEN' && !busy" class="agent-questions" aria-labelledby="agent-question-title">
            <h2 id="agent-question-title">需要你补充几条信息</h2>
            <p v-if="pendingAnswers">上次提交结果待确认。重试将发送原回答，{{ pendingAnswers.allowProfileSync ? '保留已授权的经历同步' : '仅用于本轮讨论' }}。</p>
            <p v-else>可多选、补充文字，或选择暂不确定。求职方向和表达偏好只用于本轮讨论。</p>
            <fieldset v-for="question in current.questions" :key="question.id" :disabled="locked || !!pendingAnswers">
              <legend>{{ question.prompt }}</legend>
              <div class="question-options">
                <button v-for="option in question.options" :key="option" type="button" :aria-pressed="questionSelections[question.id]?.includes(option)" @click="toggleQuestionOption(question.id, option)">{{ option }}</button>
                <button type="button" :aria-pressed="questionAnswers[question.id] === '暂不确定，请先基于已有确认事实处理'" @click="chooseQuestionUncertain(question.id)">暂不确定</button>
              </div>
              <label :for="`answer-${question.id}`">{{ canSyncFacts && question.kind === 'FACT' ? '经历事实' : '本轮讨论' }} · 你的回答</label>
              <textarea :id="`answer-${question.id}`" v-model="questionAnswers[question.id]" @focus="clearQuestionUncertain(question.id)" :aria-invalid="cardAnswer(question.id).length > 400" :aria-describedby="`length-${question.id}`" rows="2" maxlength="400" placeholder="也可以自行填写"></textarea>
              <small :id="`length-${question.id}`">含选项共 {{ cardAnswer(question.id).length }} / 400 字</small>
            </fieldset>
            <label v-if="canSyncFacts && !pendingAnswers"><input v-model="factSyncConsent" :disabled="locked || !!pendingAnswers" type="checkbox">允许将我确认的经历事实同步到经历库</label>
            <div class="answer-actions"><button class="question-submit" :disabled="!canSend" @click="submitAnswers">{{ pendingAnswers ? '重试上次回答' : '提交回答并自动继续' }}</button></div>
          </section>
          <p v-if="busy" class="assistant-thinking" role="status"><span aria-hidden="true">✳</span> 正在处理，请稍候…</p>
          <p v-else-if="['CHATTING', 'ENDING'].includes(current.state)" class="chat-service-note">该会话仍在处理中，可以刷新状态查看结果。</p>
          <p v-if="current.errorMessage" class="chat-error" role="alert">{{ current.errorMessage }}</p>
          <ConversationReview :conversation="current" :resume-name="heading" @update="current = $event; workspace.refresh()" />
        </div>
      </div>
      <div v-if="current?.state === 'ENDED'" class="finished-action">
        <span>本轮会话已结束</span>
        <RouterLink :to="{ path: '/ai-tools', query: nextRoundResume ? { resumeId: nextRoundResume.id } : {} }">
          {{ nextRoundResume ? '为这份简历开启下一轮会话' : '选择简历开始新会话' }} <span aria-hidden="true">→</span>
        </RouterLink>
      </div>
      <div v-else-if="current || version" class="composer-area">
        <form class="chat-composer" @submit.prevent="send"><label class="sr-only" for="ai-message">给简历助手的消息</label><textarea id="ai-message" ref="composer" v-model="message" rows="3" maxlength="2000" :disabled="locked || !!current && current.state !== 'OPEN'" placeholder="说说你想怎么优化这份简历…" @keydown="hotkey"></textarea><div class="composer-bottom"><span id="send-guidance" class="composer-hint">{{ sendHint }}</span><div><button v-if="streamActive" type="button" class="generate-suggestions" @click="stop">停止回复</button><button v-if="current && ['OPEN', 'END_FAILED'].includes(current.state)" type="button" class="generate-suggestions" :disabled="locked || !!current.questions?.length || !current.messages.some(m => m.role === 'user') || !workspace.info.value?.configured" @click="act('finish')">{{ current.state === 'END_FAILED' ? '重试生成建议' : '生成修改建议' }}</button><button type="submit" class="send-message" :disabled="!canSend || !message.trim()" aria-label="发送消息" aria-describedby="send-guidance">发送</button></div></div></form>
        <div v-if="version && !current" class="conversation-consents">
          <label class="conversation-consent"><input v-model="consent" type="checkbox" :disabled="busy">允许将简历正文、已确认经历、岗位和消息发给 AI 处理</label>
          <label class="conversation-consent"><input v-model="shareContact" type="checkbox" :disabled="busy">本轮问答附带简历抬头的姓名、电话、邮箱和城市</label>
          <label class="conversation-consent"><input v-model="autoSave" type="checkbox" :disabled="busy">允许自动采纳通过核对的修改，保存为新版本</label>
          <small>{{ autoSave ? '保留原版本，可在版本历史中恢复。' : '生成建议后，由你逐项确认保存。' }}</small>
        </div>
        <p v-else-if="current?.source === 'MODULE_SNAPSHOT' && current.state === 'OPEN'" class="composer-footnote">
          {{ current.shareResumeContact ? '本轮已共享简历抬头' : '本轮未共享简历抬头' }} · {{ current.allowAutonomousChanges ? '已授权自动采纳' : '修改由你确认' }}
        </p>
        <div class="composer-footnote"><span v-if="workspace.info.value">{{ workspace.info.value.storageMode === 'MYSQL' ? `会话自动保留 ${workspace.info.value.retentionDays} 天` : '当前为临时会话环境' }}</span></div>
      </div>
    </div>
    <aside v-if="details && (current || version)" class="chat-context" aria-label="简历与岗位依据"><header><h2>本轮上下文</h2><button :disabled="extraBusy" aria-label="关闭简历与岗位依据" @click="details = false">×</button></header>
      <section><span class="context-label">简历依据</span><p class="context-help">{{ current ? '会话开启时的保存版本，讨论不会直接改动它。' : '新会话将使用以下已保存内容。' }}</p><details v-for="section in (current?.base || version?.snapshot)?.sections" :key="section.sectionId"><summary>{{ section.title }}</summary><p class="context-source">{{ section.content }}</p></details></section>
      <section v-if="current?.target"><span class="context-label">目标公司与岗位</span><h3>{{ current.target.company }} · {{ current.target.target.title }}</h3><ul><li v-for="requirement in current.target.target.coreRequirements" :key="requirement">{{ requirement }}</li></ul><button class="context-action" :disabled="locked || current.state !== 'OPEN' || !workspace.info.value?.configured" @click="act('analyze')">{{ current.analysis ? '已分析经历覆盖' : '分析可补充的经历' }}</button><article v-for="(gap, i) in current.analysis?.gaps" :key="i" class="context-gap"><span :class="gap.status">{{ { COVERED: '已覆盖', AVAILABLE: '可补入', MISSING: '缺少事实' }[gap.status] }}</span><h4>{{ gap.requirement }}</h4><p>{{ gap.reason }}</p><p v-if="gap.question">{{ gap.question }}</p><button v-if="gap.status === 'AVAILABLE'" :disabled="!canSend" @click="supplement(gap.requirement, gap.factIds)">带入讨论</button><RouterLink v-if="gap.status === 'MISSING'" :to="{ path: '/profile', query: current.target ? { targetId: current.target.target.targetId } : {} }">去经历库补充 →</RouterLink></article></section>
      <section v-else><span class="context-label">目标岗位</span><p class="context-help">{{ targetId || version?.snapshot.targetId ? '已绑定岗位，开启会话后可查看岗位要求。' : '尚未指定岗位，可先通用润色，或到工作台设置目标。' }}</p><RouterLink v-if="resumeId" :to="{ path: '/resumes/editor', query: { id: resumeId } }">在工作台设置岗位 →</RouterLink></section>
      <details v-if="current" ref="scoreDetails" class="context-score"><summary>简历评分与优化建议</summary><ResumeScorePanel v-for="contextConversation in [current]" :key="contextConversation.id" :conversation="contextConversation" :configured="workspace.info.value?.configured" :disabled="locked" @busy="value => { if (current?.id === contextConversation.id) extraBusy = value }" @optimize="value => acceptSuggestion(value, contextConversation.id)" /></details>
      <section v-if="current" class="context-delete"><button :disabled="locked" @click="deleteConfirm = true">删除本轮会话</button><div v-if="deleteConfirm" role="alert"><p>将删除本轮消息、候选与关联评分，正式简历保留。确认删除？</p><button :disabled="locked" @click="act('delete')">确认删除</button><button @click="deleteConfirm = false">取消</button></div></section>
    </aside>
  </div>
</template>
<style scoped src="../conversation.css"></style>
<style scoped>
.copy-turn { margin-left: auto; border: 1px solid #c6d8ec; border-radius: 6px; padding: 2px 8px; background: #fff; color: #2b5a94; font-size: 11px; }
.copy-turn:hover { background: #eef5ff; }
.markdown-body :deep(p) { margin: 6px 0; line-height: 1.75; }
.markdown-body :deep(p:first-child) { margin-top: 0; }
.markdown-body :deep(p:last-child) { margin-bottom: 0; }
.markdown-body :deep(h3), .markdown-body :deep(h4) { margin: 12px 0 6px; font-size: 14px; font-weight: 650; color: #163354; }
.markdown-body :deep(ul), .markdown-body :deep(ol) { margin: 6px 0; padding-left: 1.35em; line-height: 1.75; }
.markdown-body :deep(li + li) { margin-top: 3px; }
.markdown-body :deep(strong) { font-weight: 650; color: #122c4a; }
.markdown-body :deep(code) { padding: 1px 5px; border-radius: 4px; background: #e8f1fb; font-size: 12px; }
.score-icon { display: grid; place-items: center; font-style: normal; font-weight: 700; color: #1b51c8; background: #e6f0ff; }
</style>
