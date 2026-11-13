<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink } from 'vue-router'
import { useResumeChat } from '../composables/useResumeChat'
import { conversationStateLabel } from '../model/workspace'
import ConversationReview from '../components/ConversationReview.vue'
import ResumeScorePanel from '../components/ResumeScorePanel.vue'
const chat = useResumeChat()
const { workspace, current, version, resumeId, selected, resumeName, message, consent, editConsent, factSyncConsent, loading, busy, locked, canSend, error, details, extraBusy, transcript, deleteConfirm, send, act, supplement, acceptSuggestion, streamingText, streamActive, agentSteps, questionAnswers, submitAnswers, stop } = chat
const sendHint = computed(() => {
  if (workspace.info.value?.configured === false) return 'AI 服务暂不可用，已有简历和会话仍可查看。'
  if (!version.value && !current.value) return '先选择或创建一份简历，再开始优化。'
  if (version.value && !current.value && !consent.value) return '首次发送前，请勾选下方的本轮处理授权。'
  if (current.value?.state === 'ENDED') return '本轮已结束，可开启下一轮会话继续修改。'
  return message.value.trim() ? 'Ctrl / ⌘ + Enter 发送' : '直接输入需求，或点击上方的快捷建议。'
})
const heading = computed(() => selected.value?.name || resumeName.value || (current.value ? '历史简历会话' : '每份简历，都有自己的对话'))
const suggestions = [
  { icon: '↗', title: '突出项目亮点', prompt: '请帮我梳理项目经历的重点，让职责和成果更清晰，保留真实事实。' },
  { icon: '◎', title: '贴合目标岗位', prompt: '请对照当前目标岗位，找出简历还可以补充哪些已确认经历。' },
  { icon: '≋', title: '精简简历表达', prompt: '请检查冗长和重复的表达，在不改变事实的前提下精简内容。' },
]
function hotkey(event: KeyboardEvent) { if ((event.ctrlKey || event.metaKey) && event.key === 'Enter' && !event.isComposing) { event.preventDefault(); void send() } }
</script>
<template>
  <div class="chat-workbench" :class="{ 'with-context': details }">
    <div class="chat-main">
      <header class="chat-heading"><div><h1>{{ heading }}</h1><p v-if="current">{{ conversationStateLabel(current.state) }} · {{ current.source === 'MODULE_SNAPSHOT' ? '基于已保存简历' : '历史手动资料' }}</p><p v-else-if="version">新会话 · {{ version.label }} · {{ version.snapshot.language === 'en' ? '英文简历' : '中文简历' }}</p><p v-else>选一份简历，开始有上下文的优化</p></div><div class="chat-heading-actions"><RouterLink v-if="resumeId" :to="{ path: '/resumes/editor', query: { id: resumeId } }">打开简历 ↗</RouterLink><button v-if="current || version" :aria-expanded="details" :disabled="extraBusy" @click="details = !details">{{ details ? '收起依据' : '查看简历与岗位' }}</button><button v-if="current" :disabled="busy || loading" @click="act('refresh')">刷新状态</button></div></header>
      <p v-if="error" class="chat-error" role="alert">{{ error }}</p>
      <p v-if="workspace.info.value?.configured === false" class="chat-service-note" role="status">AI 服务尚未配置，暂时无法发送消息或翻译。已有会话仍可查看。</p>
      <div ref="transcript" class="chat-transcript" aria-live="polite" :aria-busy="locked">
        <p v-if="loading" class="chat-loading" role="status">正在读取简历与会话…</p>
        <section v-else-if="!current" class="chat-welcome">
          <h2>{{ version ? '这份简历，想从哪里开始？' : '先选一份简历，我们再聊聊' }}</h2><p>{{ version ? '我会结合这份简历与已确认经历，帮你梳理亮点、匹配岗位和打磨表达。' : '左侧每一份简历就像一个独立项目，相关会话都会保存在它的下面。' }}</p>
          <div v-if="!version && !error" class="resume-quick-picks"><RouterLink v-for="item in workspace.resumes.value.slice(0, 4)" :key="item.id" :to="{ path: '/ai-tools', query: { resumeId: item.id } }"><span aria-hidden="true">▤</span><strong>{{ item.name }}</strong><small>开始新会话 →</small></RouterLink><RouterLink v-if="!workspace.resumes.value.length && !workspace.loading.value" to="/resumes?new=1" class="welcome-create">＋ 创建第一份简历</RouterLink></div>
          <div v-if="version" class="prompt-starters"><button v-for="item in suggestions" :key="item.title" @click="message = item.prompt"><span aria-hidden="true">{{ item.icon }}</span><strong>{{ item.title }}</strong><small>{{ item.prompt }}</small></button></div>
          <p v-if="version" class="welcome-version">已读取 {{ version.snapshot.sections.length }} 段经历 · {{ version.snapshot.targetId ? '已绑定目标岗位' : '通用优化（未选择岗位）' }} <RouterLink v-if="!version.snapshot.targetId" :to="{ path:'/resumes/editor', query:{ id:resumeId } }">选择目标岗位 →</RouterLink></p>
        </section>
        <div v-else class="conversation-content">
          <p v-if="!current.messages.length" class="empty-conversation">会话已准备好，描述一下这份简历想改进的地方。</p>
          <article v-for="(turn, index) in current.messages" :key="index" class="chat-turn" :class="turn.role"><div class="turn-author"><span aria-hidden="true">{{ turn.role === 'user' ? '你' : '✳' }}</span><strong>{{ turn.role === 'user' ? '你' : '简历助手' }}</strong></div><p>{{ turn.content }}</p></article>
          <article v-if="streamActive && streamingText" class="chat-turn assistant streaming-reply"><div class="turn-author"><span aria-hidden="true">✳</span><strong>简历助手 · 正在回复</strong></div><p>{{ streamingText }}</p><small>回复完成前为临时内容</small></article>
          <ol v-if="agentSteps.length" class="agent-steps" aria-label="执行进度"><li v-for="(step, i) in agentSteps" :key="i">{{ step.message }}</li></ol>
          <section v-if="current.questions?.length && current.state === 'OPEN' && !busy" class="agent-questions" aria-labelledby="agent-question-title"><h2 id="agent-question-title">需要你补充几条信息</h2><p>每张卡片都是一次明确的问题。回答会作为下一轮输入；允许同步时，会作为带来源的经历补充写入经历库。</p><fieldset v-for="question in current.questions" :key="question.id" :disabled="locked"><legend>{{ question.prompt }}</legend><div class="question-options"><button v-for="option in question.options" :key="option" type="button" :aria-pressed="questionAnswers[question.id] === option" @click="questionAnswers[question.id] = option">{{ option }}</button><button type="button" @click="questionAnswers[question.id] = '暂不确定，请先基于已有确认事实处理'">暂不确定</button></div><label :for="`answer-${question.id}`">你的回答（也可自行填写）</label><textarea :id="`answer-${question.id}`" v-model="questionAnswers[question.id]" rows="2" maxlength="400" placeholder="输入具体事实、时间、职责或成果"></textarea></fieldset><label class="answer-permission"><input v-model="factSyncConsent" type="checkbox" :disabled="locked">允许 DeepSeek 将我明确填写的回答同步到经历库，并据此继续修改这份简历</label><div class="answer-actions"><button class="question-submit" :disabled="!canSend" @click="submitAnswers">提交回答，作为下一次输入</button><small>不勾选同步时，回答只进入下一轮对话，不会写入经历库。</small></div></section>
          <p v-if="busy" class="assistant-thinking" role="status"><span aria-hidden="true">✳</span> 正在处理，请稍候…</p>
          <p v-else-if="['CHATTING', 'ENDING'].includes(current.state)" class="chat-service-note">该会话仍在处理中，可以刷新状态查看结果。</p>
          <p v-if="current.errorMessage" class="chat-error" role="alert">{{ current.errorMessage }}</p>
          <ConversationReview :conversation="current" @update="current = $event; workspace.refresh()" />
          <div v-if="current.state === 'ENDED'" class="finished-action"><RouterLink :to="{ path: '/ai-tools', query: current.source === 'MODULE_SNAPSHOT' ? { resumeId: current.base.resumeId } : {} }">＋ 为这份简历开启下一轮会话</RouterLink></div>
        </div>
      </div>
      <div class="composer-area">
        <form class="chat-composer" @submit.prevent="send"><label class="sr-only" for="ai-message">给简历助手的消息</label><textarea id="ai-message" v-model="message" rows="3" maxlength="2000" :disabled="locked || (!version && !current) || !!current && current.state !== 'OPEN'" :placeholder="current?.state === 'ENDED' ? '本轮已结束，开启新会话继续优化' : version || current ? '说说你想怎么优化这份简历…' : '先从左侧选择一份简历'" @keydown="hotkey"></textarea><div class="composer-bottom"><span id="send-guidance" class="composer-hint">{{ sendHint }}</span><div><button v-if="streamActive" type="button" class="generate-suggestions" @click="stop">停止回复</button><button v-if="current && ['OPEN', 'END_FAILED'].includes(current.state)" type="button" class="generate-suggestions" :disabled="locked || !current.messages.some(m => m.role === 'user') || !workspace.info.value?.configured" @click="act('finish')">{{ current.state === 'END_FAILED' ? '重试生成建议' : '生成修改建议' }}</button><button type="submit" class="send-message" :disabled="!canSend || !message.trim()" aria-label="发送消息" aria-describedby="send-guidance">发送</button></div></div></form>
        <div v-if="version && !current" class="conversation-consents"><label class="conversation-consent"><input v-model="consent" type="checkbox" :disabled="busy">允许将本轮简历、已确认经历与消息发送至 DeepSeek，用于本次优化</label><label class="conversation-consent"><input v-model="editConsent" type="checkbox" :disabled="busy">允许 DeepSeek 直接采纳通过事实核对的修改（保留原版本，可恢复）</label><small>不勾选时，DeepSeek 只生成候选，仍由你确认保存。</small></div>
        <div class="composer-footnote"><span>读取简历 → 讨论或提问 → 校验修改 → 确认保存与下载。</span><span v-if="workspace.info.value">{{ workspace.info.value.model }} · {{ workspace.info.value.storageMode === 'MYSQL' ? `会话保留 ${workspace.info.value.retentionDays} 天` : '临时记录，重启后失效' }}</span></div>
      </div>
    </div>
    <aside v-if="details" class="chat-context" aria-label="简历与岗位依据"><header><h2>本轮上下文</h2><button :disabled="extraBusy" aria-label="关闭简历与岗位依据" @click="details = false">×</button></header>
      <section><span class="context-label">简历依据</span><p class="context-help">{{ current ? '会话开启时的保存版本，讨论不会直接改动它。' : '新会话将使用以下已保存内容。' }}</p><details v-for="section in (current?.base || version?.snapshot)?.sections" :key="section.sectionId"><summary>{{ section.title }}</summary><p class="context-source">{{ section.content }}</p></details></section>
      <section v-if="current?.target"><span class="context-label">目标公司与岗位</span><h3>{{ current.target.company }} · {{ current.target.target.title }}</h3><ul><li v-for="requirement in current.target.target.coreRequirements" :key="requirement">{{ requirement }}</li></ul><button class="context-action" :disabled="locked || current.state !== 'OPEN' || !workspace.info.value?.configured" @click="act('analyze')">{{ current.analysis ? '已分析经历覆盖' : '分析可补充的经历' }}</button><article v-for="(gap, i) in current.analysis?.gaps" :key="i" class="context-gap"><span :class="gap.status">{{ { COVERED: '已覆盖', AVAILABLE: '可补入', MISSING: '缺少事实' }[gap.status] }}</span><h4>{{ gap.requirement }}</h4><p>{{ gap.reason }}</p><p v-if="gap.question">{{ gap.question }}</p><button v-if="gap.status === 'AVAILABLE'" :disabled="!canSend" @click="supplement(gap.requirement, gap.factIds)">带入讨论</button><RouterLink v-if="gap.status === 'MISSING'" to="/profile">去经历库补充 →</RouterLink></article></section>
      <section v-else><span class="context-label">目标岗位</span><p class="context-help">{{ version?.snapshot.targetId ? '已绑定岗位，开启会话后可查看岗位要求。' : '尚未指定岗位，可先通用润色，或到工作台设置目标。' }}</p><RouterLink v-if="resumeId" :to="{ path: '/resumes/editor', query: { id: resumeId } }">在工作台设置岗位 →</RouterLink></section>
      <details v-if="current" class="context-score"><summary>简历评分与优化建议</summary><ResumeScorePanel v-for="contextConversation in [current]" :key="contextConversation.id" :conversation="contextConversation" :configured="workspace.info.value?.configured" :disabled="locked" @busy="value => { if (current?.id === contextConversation.id) extraBusy = value }" @optimize="value => acceptSuggestion(value, contextConversation.id)" /></details>
      <section v-if="current" class="context-delete"><button :disabled="locked" @click="deleteConfirm = true">删除本轮会话</button><div v-if="deleteConfirm" role="alert"><p>将删除本轮消息、候选与关联评分，正式简历保留。确认删除？</p><button :disabled="locked" @click="act('delete')">确认删除</button><button @click="deleteConfirm = false">取消</button></div></section>
    </aside>
  </div>
</template>
<style scoped src="../workspace.css"></style>
