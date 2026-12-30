<script setup lang="ts">
import type { MatchView } from '../model/matching'

defineProps<{ view: MatchView }>()
defineEmits<{ reveal: [] }>()
</script>

<template>
  <div v-if="view.state !== 'idle'" class="match-feedback">
    <span v-if="view.state === 'loading'" role="status">{{ view.message || '正在核对岗位要求和经历证据…' }}</span>
    <span v-else-if="view.state === 'error'" class="failure">{{ view.message }}</span>
    <template v-else>
      <span role="status">
        <template v-if="view.stale">上次分析已过期</template>
        <template v-else-if="view.result.items.length">已核对 {{ view.result.items.length }} 项岗位要求</template>
        <template v-else>暂无可计算的要求</template>
      </span>
      <button type="button" aria-controls="jobs-match-result" @click="$emit('reveal')">查看匹配结果</button>
    </template>
  </div>
</template>

<style scoped>
.match-feedback {
  display: flex; flex-wrap: wrap; align-items: center; gap: 4px 12px; margin-top: 14px;
  font-size: 14px; line-height: 1.6; color: var(--detail-ink);
}
button {
  padding: 3px 0; border: 0; background: none; font: inherit; font-weight: 600;
  color: var(--detail-accent); text-decoration: underline; text-underline-offset: 3px; cursor: pointer;
}
.failure { color: #923f36; }
</style>
