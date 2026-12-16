<script setup lang="ts">
import { computed, ref } from 'vue'
import type { Experience } from '../api/types'
import { moduleLabels } from '../domain/profile'
import { suggestions } from '../domain/diagnosis'

const props = defineProps<{ entries: Experience[]; busy: boolean }>()
defineEmits<{ edit: [entry: Experience] }>()
const timeline = ref(false)
const groups = computed(() =>
  Object.entries(moduleLabels)
    .map(([key, label]) => ({
      label,
      count: props.entries.filter((item) => item.module === key).length,
    }))
    .filter((item) => item.count)
    .sort((a, b) => b.count - a.count),
)
const rows = computed(() =>
  props.entries
    .map((entry) => ({ entry, tips: suggestions(entry) }))
    .sort((a, b) => (b.entry.startDate || '').localeCompare(a.entry.startDate || '')),
)
const pending = computed(() => rows.value.filter((row) => row.tips.length))
</script>

<template>
  <section v-if="entries.length" class="insights">
    <h3>经历分布</h3>
    <div v-for="group in groups" :key="group.label" class="bar">
      <span>{{ group.label }}</span
      ><meter :value="group.count" :max="entries.length" :aria-label="group.label" />{{ group.count }}
    </div>
    <div class="tabs">
      <button :aria-pressed="!timeline" @click="timeline = false">完善建议 · {{ pending.length }}</button>
      <button :aria-pressed="timeline" @click="timeline = true">时间轴</button>
    </div>
    <small v-if="!timeline">按字段和关键词检查，仅供参考。请以真实经历为准。</small>
    <p v-if="!timeline && !pending.length">暂未发现需要补充的内容。</p>
    <div class="rows">
      <button
        v-for="{ entry, tips } in timeline ? rows : pending"
        :key="entry.factId"
        :disabled="busy"
        @click="$emit('edit', entry)"
      >
        <small v-if="timeline"
          >{{ entry.startDate || '未填开始时间' }} {{ entry.endDate ? '至 ' + entry.endDate : '' }}</small
        >
        <strong>{{ entry.title || moduleLabels[entry.module] }} ↗</strong>
        <span v-if="!timeline">{{ tips.join(' ') }}</span>
        <span v-else>{{ entry.organization }}</span>
      </button>
    </div>
  </section>
</template>

<style scoped>
.insights {
  padding: 18px;
  border: 1px solid white;
  border-radius: 16px;
  background: #ffffffca;
  color: #23405e;
  font-size: 14px;
}
h3 {
  margin: 0 0 14px;
}
.bar {
  display: grid;
  grid-template-columns: 6em 1fr 2em;
  gap: 8px;
  align-items: center;
  margin: 7px 0;
}
meter {
  width: 100%;
}
meter::-webkit-meter-optimum-value {
  background: #4379de;
}
.tabs {
  display: flex;
  gap: 4px;
  margin: 16px 0 8px;
  flex-wrap: wrap;
}
button {
  border: 0;
  background: transparent;
  color: inherit;
  text-align: left;
  padding: 8px;
  cursor: pointer;
  font: inherit;
}
button:hover,
button[aria-pressed='true'] {
  background: #e6efff;
  color: #174cae;
  border-radius: 8px;
}
.rows {
  max-height: 320px;
  overflow: auto;
}
.rows button {
  display: grid;
  width: 100%;
  gap: 4px;
  border-left: 2px solid #95b9f1;
  margin: 10px 0;
  overflow-wrap: anywhere;
}
small,
.rows span {
  color: #506880;
  font-size: 13px;
  line-height: 1.6;
}
</style>
