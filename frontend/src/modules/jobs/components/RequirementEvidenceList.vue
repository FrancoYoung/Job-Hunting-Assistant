<script setup lang="ts">
import type { MatchItem } from '../model/matching'
import { statusLabels, reasonLabels, actionLabels } from '../model/matching'
defineProps<{ items: MatchItem[] }>()
defineEmits<{ supplement: [requirementKey: string] }>()
function cleanLabel(text: string) {
  return text.replace(/（按原文列举选项核对）|\(按原文列举选项核对\)/g, '')
}
</script>

<template>
  <ul class="requirements">
    <li v-for="item in items" :key="item.requirement.id" class="requirement">
      <div class="requirement-heading">
        <h3>{{ cleanLabel(item.requirement.label) }}</h3>
        <span class="badge" :data-status="item.status">{{ statusLabels[item.status] }}</span>
      </div>
      <p class="group">{{ item.requirement.group === 'CORE' ? '核心要求' : '加分要求' }}</p>
      <p>{{ reasonLabels[item.reason] }}</p>
      <details v-if="item.requirement.sourceQuote">
        <summary>查看岗位原文</summary><blockquote>{{ item.requirement.sourceQuote }}</blockquote>
      </details>
      <details v-if="item.evidence.length">
        <summary>查看 {{ item.evidence.length }} 条事实依据</summary>
        <ul class="evidence">
          <li v-for="(evidence, index) in item.evidence" :key="index" :data-fact-id="evidence.factId">
            <blockquote>{{ evidence.quote }}</blockquote>
          </li>
        </ul>
      </details>
      <div class="next-step">
        <strong>{{ actionLabels[item.action] }}</strong><p>{{ cleanLabel(item.nextStep) }}</p>
        <button v-if="item.action === 'SUPPLEMENT_FACTS' || item.action === 'RESOLVE_CONFLICT'"
          type="button" @click="$emit('supplement', item.requirement.key)">前往个人经历库核对</button>
      </div>
    </li>
  </ul>
</template>

<style scoped>
.requirements { list-style: none; margin: 0; padding: 0; display: grid; gap: 16px; }
.requirement { border: 1px solid var(--detail-line, #d9e3e1); border-radius: 12px; padding: 20px; overflow-wrap: anywhere; }
.requirement-heading { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 12px; }
h3 { margin: 0; font-size: 17px; } .group { color: var(--detail-muted, #536963); font-size: 13px; }
.badge { padding: 4px 10px; border-radius: 20px; background: #edf0f2; color: #35434d; font-size: 13px; }
.badge[data-status="MATCHED"] { background: var(--detail-wash, #e4f3eb); color: var(--detail-accent, #24583a); }
.badge[data-status="PARTIAL"] { background: #fff2d8; color: #755000; }
.badge[data-status="UNMET"] { background: #fae8e6; color: #873e38; }
details { margin: 12px 0; } summary { cursor: pointer; color: var(--detail-accent, #285c54); }
blockquote { margin: 12px 0; padding-left: 12px; border-left: 3px solid var(--detail-line, #c8d8d4); white-space: pre-wrap; }
.evidence { padding-left: 20px; } small { color: var(--detail-muted, #536963); }
.next-step { margin-top: 16px; padding: 14px; border-radius: 8px; background: var(--detail-wash, #f4f7f6); }
.next-step p { line-height: 1.7; margin: 8px 0; }
button { border: 1px solid var(--detail-line, #466a60); color: var(--detail-accent, #234c40); background: white; border-radius: 6px; padding: 8px 12px; cursor: pointer; }
button:focus-visible, summary:focus-visible { outline: 3px solid var(--detail-accent, #397e6f); outline-offset: 3px; }
</style>
