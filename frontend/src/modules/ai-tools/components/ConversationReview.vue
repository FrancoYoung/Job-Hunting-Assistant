<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink } from 'vue-router'
import type { CopilotConversation } from '../api/copilot'
const props = defineProps<{ conversation: CopilotConversation }>()
const result = computed(() => props.conversation.result)
const adopted = computed(() => props.conversation.adoption?.status === 'ADOPTED')
</script>
<template>
  <section v-if="result" class="review-card" aria-labelledby="suggestions-title">
    <span class="review-kicker">本轮修改建议</span><h2 id="suggestions-title">{{ adopted ? '这轮修改已采纳' : result.status === 'READY' ? '建议已准备好，等你审核' : '需要先澄清事实' }}</h2>
    <ul><li v-for="change in result.proposal.changes" :key="change">{{ change }}</li></ul>
    <p v-for="conflict in result.proposal.conflicts" :key="conflict" class="review-conflict">{{ conflict }}</p>
    <details v-if="result.proposal.candidate"><summary>查看修改前后对比</summary><article v-for="section in result.proposal.candidate.sections" :key="section.sectionId"><h3>{{ section.title }}</h3><div class="review-compare"><div><small>修改前</small><p>{{ conversation.base.sections.find(s => s.sectionId === section.sectionId)?.content || '当前简历尚未使用此经历' }}</p></div><div><small>修改建议</small><p>{{ section.content }}</p></div></div></article></details>
    <details><summary>查看事实依据与核对结果</summary><p v-for="check in result.checks" :key="check.sectionId">{{ check.status === 'SUPPORTED' ? '✓' : '待核对' }} {{ check.reason }}<small v-for="(evidence, i) in check.evidence" :key="i">依据：{{ evidence.quote }}</small></p></details>
    <RouterLink v-if="adopted" class="review-submit" :to="{ path: '/resumes/versions', query: { id: conversation.base.resumeId } }">查看已保存版本 →</RouterLink>
    <RouterLink v-else-if="result.status === 'READY' && conversation.source === 'MODULE_SNAPSHOT'" class="review-submit" :to="{ path: '/resumes/editor', query: { id: conversation.base.resumeId, conversationId: conversation.id } }">审核建议并保存简历 →</RouterLink>
    <p class="review-note">{{ adopted ? '采纳记录已保留，后续修改可另开会话。' : '建议不会自动覆盖简历，保存前会再次核对版本与事实。' }}</p>
  </section>
</template>
<style scoped>
.review-card{padding:24px;border:1px solid #dedfdc;border-radius:16px;background:#fafbf8;margin:26px 0;color:#283b30}.review-kicker{font-size:11px;color:#6d856a;letter-spacing:1px}h2{font-size:20px;margin:10px 0}h3{font-size:14px;margin-top:20px}.review-card li,.review-card p{font-size:13px;line-height:1.9}details{margin-top:18px;font-size:12px}summary{cursor:pointer}.review-compare{display:grid;grid-template-columns:1fr 1fr;gap:12px}.review-compare>div{padding:14px;background:white;border:1px solid #e6e9e2;border-radius:10px;min-width:0}.review-compare p{white-space:pre-wrap;overflow-wrap:anywhere}small{display:block;color:#697669;font-size:11px}.review-submit{display:inline-block;margin-top:22px;background:#253d2c;color:white;border-radius:8px;padding:11px 15px;font-size:13px;text-decoration:none}.review-note{font-size:11px!important;color:#788475}.review-conflict{color:#a35637}@media(max-width:600px){.review-compare{grid-template-columns:1fr}.review-card{padding:18px}}
</style>
