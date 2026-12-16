<script setup lang="ts">
import { computed, ref } from 'vue'
import { request } from '@/shared/api/http'
import { loadProfile } from '../api/client'
import type { Experience, ProfileDocument } from '../api/types'
import { moduleLabels } from '../domain/profile'

import { libraryLimit, restoreSelected } from '../domain/library-tools'

const selected = ref(new Set<string>())
const props = defineProps<{ entries: Experience[] }>()
const emit = defineEmits<{ restore: [entries: Experience[]] }>()
const latest = ref(0)
const revision = ref(1)
const snapshot = ref<ProfileDocument>()
const error = ref('')
const busy = ref(false)
function comparable(entry?: Experience) {
  if (!entry) return ''
  return JSON.stringify([
    entry.module,
    entry.customModule,
    entry.title,
    entry.organization,
    entry.startDate,
    entry.endDate,
    entry.originalText,
    entry.confirmed,
    entry.mastery,
    entry.source.origin,
    entry.source.importId ?? null,
    entry.source.excerpt,
  ])
}
const changes = computed(() => {
  const before = new Map(props.entries.map((entry) => [entry.factId, entry]))
  const after = new Map(snapshot.value?.experiences.map((entry) => [entry.factId, entry]))
  return [...new Set([...before.keys(), ...after.keys()])]
    .map((id) => {
      const current = before.get(id)
      const past = after.get(id)
      return { id, current, past, action: !current ? '恢复' : !past ? '移除' : '修改' }
    })
    .filter((row) => comparable(row.current) !== comparable(row.past))
})
const proposed = computed(() =>
  restoreSelected(props.entries, snapshot.value?.experiences ?? [], selected.value),
)
const removals = computed(
  () => changes.value.filter((row) => !row.past && selected.value.has(row.id)).length,
)
function chooseAll() {
  selected.value = new Set(changes.value.map((row) => row.id))
}
async function preview(index?: number) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  selected.value = new Set()
  snapshot.value = undefined
  try {
    if (!index) {
      const current = await loadProfile()
      latest.value = current.revision
      index = latest.value - 1
    }
    if (index < 1 || index >= latest.value) return
    revision.value = index
    snapshot.value = await request<ProfileDocument>('/api/profile/history/' + index)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '历史版本暂时不可用。'
  } finally {
    busy.value = false
  }
}
function toggle(event: Event) {
  if ((event.target as HTMLDetailsElement).open) void preview()
}
function restore() {
  if (!snapshot.value || snapshot.value.revision !== revision.value || !selected.value.size) return
  if (proposed.value.length > libraryLimit) return
  const summary =
    '应用第 ' +
    revision.value +
    ' 版的 ' +
    selected.value.size +
    ' 项变更，其中移除 ' +
    removals.value +
    ' 条当前经历。未选经历、联系方式和求职偏好将保留。继续吗？'
  if (window.confirm(summary)) {
    emit(
      'restore',
      selected.value.size === changes.value.length ? snapshot.value.experiences : proposed.value,
    )
  }
}
</script>
<template>
  <details @toggle="toggle">
    <summary>经历版本历史</summary>
    <p v-if="busy" role="status">正在读取版本…</p>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-else-if="!busy && latest < 2">保存多个账号版本后可查看差异。</p>
    <template v-if="latest > 1">
      <p>当前为第 {{ latest }} 版，仅对比和恢复经历列表。</p>
      <form @submit.prevent="preview(revision)">
        <input
          v-model.number="revision"
          aria-label="历史版本号"
          type="number"
          min="1"
          :max="latest - 1"
          required
        />
        <button :disabled="busy">对比版本</button>
      </form>
      <template v-if="snapshot && revision === snapshot.revision">
        <p>与第 {{ revision }} 版有 {{ changes.length }} 条不同。勾选要应用的改动。</p>
        <div v-if="changes.length">
          <button type="button" @click="chooseAll">全选</button>
          <button type="button" @click="selected = new Set()">取消全选</button>
        </div>
        <div class="changes">
          <article v-for="row in changes" :key="row.id">
            <label :class="{ danger: !row.past }">
              <input type="checkbox" v-model="selected" :value="row.id" />
              <strong>{{ row.action }} · {{ row.past?.title || row.current?.title }}</strong>
            </label>
            <template v-for="(entry, i) in [row.current, row.past]" :key="i">
              <p v-if="entry">
                <b>{{ i ? '历史' : '当前' }}</b> · {{ entry.customModule || moduleLabels[entry.module] }} ·
                {{ entry.title }} {{ entry.organization }} <br />{{ entry.startDate }} {{ entry.endDate }} ·
                {{ entry.confirmed ? '已确认' : '待核对' }} <br />{{
                  entry.mastery === 'MASTERED'
                    ? '已掌握 · '
                    : entry.mastery === 'NOT_MASTERED'
                      ? '未掌握 · '
                      : ''
                }}{{ entry.originalText }}
              </p>
            </template>
          </article>
        </div>
        <p v-if="selected.size">应用后共 {{ proposed.length }} 条，将移除 {{ removals }} 条。</p>
        <p v-if="proposed.length > libraryLimit" class="danger" role="alert">
          超出 200 条上限，请调整选择。
        </p>
        <button
          v-if="changes.length"
          :disabled="busy || !selected.size || proposed.length > libraryLimit"
          @click="restore"
        >
          应用选中的 {{ selected.size }} 项
        </button>
      </template>
    </template>
  </details>
</template>
<style scoped>
details {
  background: #ffffffca;
  padding: 18px;
  border-radius: 16px;
  color: #23405e;
}
summary {
  font-weight: 600;
  cursor: pointer;
}
form {
  display: flex;
  gap: 8px;
}
button,
input {
  padding: 8px 10px;
  background: #e6efff;
  color: #174cae;
  border: none;
  border-radius: 9px;
}
input {
  min-width: 0;
  width: 6em;
  background: white;
  border: 1px solid #a7bcdb;
}
button {
  cursor: pointer;
}
button:disabled {
  opacity: 0.55;
}
p {
  font-size: 13px;
  white-space: pre-wrap;
  color: #506880;
  line-height: 1.6;
}
.changes {
  max-height: 340px;
  overflow: auto;
  overflow-wrap: anywhere;
}
article {
  padding: 10px 0;
  border-top: 1px solid #dbe6f4;
}
label {
  display: flex;
  gap: 6px;
  align-items: baseline;
  cursor: pointer;
}
input[type='checkbox'] {
  width: auto;
}
.danger {
  color: #a23526;
}
</style>
