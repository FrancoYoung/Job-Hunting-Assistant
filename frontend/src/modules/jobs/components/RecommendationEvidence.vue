<script setup lang="ts">
import { computed } from 'vue'
import type { Recommendation } from '../api/business'
import { statusLabels } from '../model/matching'

const props = defineProps<{ recommendation: Recommendation }>()
const matchItems = computed(() => props.recommendation.match?.items ?? [])
const alternativeLabel = computed(() => {
  if (props.recommendation.basis === 'PREFERENCE') return '符合求职偏好'
  if (props.recommendation.basis === 'DISCOVERY') return '可先看看'
  return ''
})
const matchedPreferences = computed(() => props.recommendation.conditions.filter(
  condition => condition.status === 'MATCHED' && condition.expected,
))

const reasons = computed(() => matchItems.value.flatMap(item => {
  if (item.status !== 'MATCHED' && item.status !== 'PARTIAL') return []
  return item.evidence.filter(entry => !entry.explicitlyAbsent && entry.quote.trim()).map(entry => {
    const title = props.recommendation.experienceTitles?.[entry.factId]
    return {
      key: `${item.requirement.id}:${entry.factId}:${entry.quote}`,
      label: item.requirement.label,
      title: (typeof title === 'string' && title.trim()) || '已确认经历原文',
      quote: entry.quote,
      status: statusLabels[item.status],
    }
  })
}))
const pendingConditions = computed(() => props.recommendation.conditions.filter(
  condition => condition.status === 'UNKNOWN' || condition.status === 'UNMET',
))
const gaps = computed(() => matchItems.value.filter(
  item => item.requirement.group === 'CORE' && item.status !== 'MATCHED' && item.status !== 'PARTIAL',
))
</script>

<template>
  <section v-if="reasons.length" class="recommendation-evidence" aria-label="推荐理由">
    <p><strong>推荐理由</strong> · {{ reasons[0]?.label }}（{{ reasons[0]?.status }}）</p>
    <figure>
      <figcaption>{{ reasons[0]?.title }}</figcaption>
      <blockquote class="recommendation-quote" aria-label="已确认经历原文">{{ reasons[0]?.quote }}</blockquote>
    </figure>
    <ul v-if="pendingConditions.length" class="recommendation-conditions" aria-label="招聘条件核对">
      <li v-for="condition in pendingConditions" :key="condition.field">
        {{ condition.field }}{{ condition.expected ? `（${condition.expected}）` : '' }} · {{ condition.status === 'UNKNOWN' ? '待核对' : '与所选条件不符' }}
      </li>
    </ul>
    <details v-if="reasons.length > 1 || gaps.length">
      <summary>查看其他依据与能力差距</summary>
      <ul v-if="reasons.length > 1" class="other-reasons">
        <li v-for="reason in reasons.slice(1)" :key="reason.key">
          <p>{{ reason.label }}（{{ reason.status }}）</p>
          <figure>
            <figcaption>{{ reason.title }}</figcaption>
            <blockquote>{{ reason.quote }}</blockquote>
          </figure>
        </li>
      </ul>
      <ul v-if="gaps.length" class="recommendation-conditions" aria-label="待核对的核心要求">
        <li v-for="item in gaps" :key="item.requirement.id">{{ item.requirement.label }} · {{ statusLabels[item.status] }}</li>
      </ul>
    </details>
  </section>
  <p v-else-if="alternativeLabel" class="recommendation-alternative">
    <strong>{{ alternativeLabel }}</strong>
    <span v-for="condition in matchedPreferences" :key="condition.field"> · {{ condition.field === '城市偏好' ? '工作城市' : condition.field }} {{ condition.expected }}</span>
  </p>
</template>

<style scoped>
.recommendation-evidence {
  margin: 0 0 12px;
  padding: 9px 12px;
  border: 1px solid #d7e4f1;
  border-radius: 10px;
  background: #f7fbffe0;
  color: #415c74;
  font-size: 13px;
  line-height: 1.6;
  overflow-wrap: anywhere;
}
.recommendation-alternative {
  margin: 0 0 12px;
  color: #415c74;
  font-size: 13px;
  overflow-wrap: anywhere;
}
.recommendation-alternative strong { display: inline-block; border-radius: 6px; padding: 2px 8px; background: #e6f0fe; }
p { margin: 0; }
strong { color: #254f82; }
figure { margin: 3px 0 0; }
figcaption { color: #526a82; font-size: 12px; font-weight: 550; }
blockquote { margin: 3px 0 0; padding-left: 9px; border-left: 2px solid #b6cee7; white-space: pre-wrap; }
.recommendation-conditions, .other-reasons { list-style: none; margin: 5px 0 0; padding: 0; }
.recommendation-conditions { display: flex; flex-wrap: wrap; gap: 2px 14px; font-size: 12px; }
.other-reasons { display: grid; gap: 6px; padding-bottom: 4px; }
summary { margin-top: 4px; color: #1953c4; cursor: pointer; }
summary:focus-visible { outline: 2px solid #1953c4; outline-offset: 2px; }
</style>
