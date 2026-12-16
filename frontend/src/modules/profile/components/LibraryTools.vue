<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue'
import type { Experience } from '../api/types'
import { moduleLabels } from '../domain/profile'
import {
  backupLimit,
  backupText,
  csvText,
  findDuplicates,
  isSupplement,
  parseBackup,
  planImport,
  selectNew,
  type SortOrder,
} from '../domain/library-tools'

const props = defineProps<{ entries: Experience[]; visible: Experience[]; busy: boolean }>()
const emit = defineEmits<{
  append: [rows: Experience[]]
  edit: [entry: Experience]
  remove: [entry: Experience]
}>()
const order = defineModel<SortOrder>('order', { required: true })
const mode = ref<'backup' | 'duplicates' | 'export'>()
const candidates = ref<Experience[]>([])
const selected = ref(new Set<string>())
const plan = computed(() => planImport(props.entries, candidates.value, selected.value))
const duplicates = computed(() =>
  mode.value === 'duplicates' ? findDuplicates(props.entries.filter((item) => !isSupplement(item))) : [],
)
const status = ref('')
const error = ref('')
const reading = ref(false)
let ticket = 0
// Invalidate outstanding file reads when the session changes or the panel closes.
onBeforeUnmount(() => {
  ticket++
})
function clear() {
  ticket++
  reading.value = false
  candidates.value = []
  selected.value = new Set()
  error.value = ''
  status.value = ''
}
function toggle(panel: typeof mode.value) {
  if (
    mode.value === 'backup' &&
    candidates.value.length &&
    !window.confirm('关闭后将清空这次备份预览，继续吗？')
  )
    return
  clear()
  mode.value = mode.value === panel ? undefined : panel
}
async function read(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  clear()
  const current = ticket
  reading.value = true
  try {
    if (file.size > backupLimit) throw new Error('文件超过 16 MB，请选择较小的 JSON 备份。')
    const text = await file.text()
    if (current !== ticket) return
    candidates.value = parseBackup(text)
    selected.value = selectNew(props.entries, candidates.value)
    status.value = candidates.value.length ? file.name : '这份备份没有可导入的常规经历。'
  } catch (cause) {
    if (current === ticket) error.value = cause instanceof Error ? cause.message : '文件读取失败。'
  } finally {
    if (current === ticket) reading.value = false
  }
}
function append() {
  if (props.busy || !plan.value.accepted.length || plan.value.remaining < 0) return
  const rows = plan.value.accepted
  if (!window.confirm('将追加 ' + rows.length + ' 条待核对经历，已有内容不会被替换。继续吗？')) return
  emit('append', rows)
  clear()
  status.value = '已追加到待核对列表，请查看账号保存状态。'
}
function download(format: 'csv' | 'json') {
  error.value = ''
  try {
    const csv = format === 'csv'
    const content = csv ? csvText(props.visible) : backupText(props.visible)
    const blob = new Blob([content], { type: csv ? 'text/csv;charset=utf-8' : 'application/json' })
    const link = document.createElement('a')
    const url = URL.createObjectURL(blob)
    link.href = url
    link.download = '经历档案-' + props.visible.length + '条.' + format
    link.click()
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '导出失败，请重试。'
  }
}
</script>

<template>
  <div class="library-tools">
    <div class="controls">
      <select v-model="order" aria-label="经历排序">
        <option value="original">原始顺序</option>
        <option value="recent">开始时间从近到远</option>
        <option value="oldest">开始时间从远到近</option>
        <option value="title">按标题排序</option>
      </select>
      <button :aria-expanded="mode === 'duplicates'" @click="toggle('duplicates')">查重</button>
      <button :aria-expanded="mode === 'backup'" @click="toggle('backup')">导入备份</button>
      <button :aria-expanded="mode === 'export'" @click="toggle('export')">
        导出 · {{ visible.length }}
      </button>
    </div>
    <section v-if="mode">
      <template v-if="mode === 'export'">
        <h3>导出当前筛选的 {{ visible.length }} 条经历</h3>
        <p>不附带联系方式、求职偏好和原始附件。描述中可能含有个人信息，请妥善保管。</p>
        <button :disabled="!visible.length" @click="download('csv')">下载 CSV 表格</button>
        <button :disabled="!visible.length" @click="download('json')">下载 JSON 备份</button>
      </template>
      <template v-else-if="mode === 'backup'">
        <h3>从 JSON 备份选择经历</h3>
        <p>仅追加常规经历，导入后需重新核对。完全重复的内容自动跳过，疑似重复的内容请对比后选择。</p>
        <input type="file" aria-label="选择 JSON 备份" accept=".json,application/json" @change="read" />
        <p role="status">{{ reading ? '正在检查文件…' : status }}</p>
        <template v-if="candidates.length">
          <button @click="selected = selectNew(entries, candidates)">仅选新内容</button>
          <button @click="selected = new Set()">清空选择</button>
          <div class="scroll">
            <article v-for="item in candidates" :key="item.factId">
              <label>
                <input
                  v-model="selected"
                  type="checkbox"
                  :value="item.factId"
                  :disabled="plan.matches.get(item.factId)?.kind === 'exact'"
                />
                {{ moduleLabels[item.module] }} · {{ item.title }}
                <small v-if="plan.matches.has(item.factId)">{{
                  plan.matches.get(item.factId)?.kind === 'exact' ? '重复，已跳过' : '疑似重复'
                }}</small>
              </label>
              <details>
                <summary>查看内容</summary>
                <p>{{ item.organization }} {{ item.startDate }} {{ item.endDate }}</p>
                <p>{{ item.originalText }}</p>
                <template v-if="plan.matches.has(item.factId)">
                  <strong>匹配到的经历 · {{ plan.matches.get(item.factId)?.entry.title }}</strong>
                  <p>{{ plan.matches.get(item.factId)?.entry.originalText }}</p>
                </template>
              </details>
            </article>
          </div>
          <p v-if="plan.remaining < 0" role="alert">超出容量，请少选 {{ -plan.remaining }} 条。</p>
          <button :disabled="busy || !plan.accepted.length || plan.remaining < 0" @click="append">
            追加 {{ plan.accepted.length }} 条到待核对
          </button>
        </template>
      </template>
      <template v-else>
        <h3>全部经历中有 {{ duplicates.length }} 条可能重复</h3>
        <p>同类别中标题相同，或组织、开始月份均相同，都会提示核对。不同岗位可以同时保留。</p>
        <div class="scroll">
          <details v-for="pair in duplicates" :key="pair.current.factId">
            <summary>
              {{ pair.match.kind === 'exact' ? '内容一致' : '疑似重复' }} · {{ pair.current.title }}
            </summary>
            <div class="pair">
              <article v-for="entry in [pair.match.entry, pair.current]" :key="entry.factId">
                <strong>{{ entry.title }} · {{ entry.confirmed ? '已确认' : '待核对' }}</strong>
                <p>{{ entry.organization }} {{ entry.startDate }} {{ entry.endDate }}</p>
                <p>{{ entry.originalText }}</p>
                <button :disabled="busy" @click="emit('edit', entry)">编辑此条</button>
                <button :disabled="busy" @click="emit('remove', entry)">删除此条</button>
              </article>
            </div>
          </details>
        </div>
      </template>
      <p v-if="error" role="alert">{{ error }}</p>
    </section>
  </div>
</template>

<style scoped>
.library-tools {
  color: #294662;
  font-size: 14px;
  margin: 12px 0;
}
.controls {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}
select {
  margin-right: auto;
  max-width: 100%;
}
button,
select {
  border: 1px solid #cedef2;
  border-radius: 10px;
  background: white;
  color: #234f98;
  padding: 8px 10px;
  cursor: pointer;
  font: inherit;
}
button:hover,
button[aria-expanded='true'] {
  background: #e3eeff;
}
button:disabled {
  opacity: 0.5;
  cursor: default;
}
section {
  background: #f3f8ff;
  border-radius: 14px;
  padding: 16px;
  margin-top: 10px;
  overflow-wrap: anywhere;
}
h3 {
  font-size: 16px;
  margin: 0;
}
p {
  white-space: pre-wrap;
  line-height: 1.6;
  margin: 8px 0;
}
input {
  max-width: 100%;
}
summary {
  cursor: pointer;
  padding: 10px 0;
  color: #214d92;
}
article {
  padding: 12px;
  background: white;
  border-radius: 10px;
  min-width: 0;
  margin: 6px 0;
}
.pair {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 230px), 1fr));
  gap: 8px;
}
.scroll {
  max-height: 420px;
  overflow: auto;
  margin: 10px 0;
}
[role='alert'],
small {
  color: #943c24;
}
</style>
