<script setup lang="ts">
import { computed, reactive, ref, toRaw, watch } from 'vue'
import type { Experience, ImportPreview, ProfileDocument } from '../api/types'
import { moduleLabels } from '../domain/profile'
import {
  candidateFromUnassigned,
  duplicateOf,
  mergeCandidates,
  splitCandidate,
} from '../domain/import-review'
import type { ImportSelection } from '../domain/text-import'

const props = defineProps<{
  preview: ImportPreview
  document: ProfileDocument
  busy: boolean
  pdfImportId?: string
}>()
const emit = defineEmits<{
  apply: [preview: ImportPreview, selection: ImportSelection, confirmed: boolean]
  cancel: []
}>()
const review = ref<ImportPreview>(structuredClone(toRaw(props.preview)))
const selection = reactive<ImportSelection>({ basics: [], factIds: [] })
const confirmed = ref(false),
  error = ref('')
const splits = reactive<Record<string, number>>({})
const basicLabels = { name: '姓名', phone: '联系电话', email: '邮箱', city: '所在城市' } as const
const selectedCount = computed(() => selection.factIds.length + selection.basics.length)
const submitLabel = computed(() =>
  props.busy
    ? '正在保存…'
    : !confirmed.value
      ? '将所选内容保存为待核对'
      : selection.factIds.length
        ? `确认加入所选 ${selection.factIds.length} 条经历${selection.basics.length ? '及基本信息' : ''}`
        : '确认补齐基本信息',
)
const duplicate = (entry: Experience, index: number) =>
  duplicateOf(entry, [...props.document.experiences, ...review.value.experiences.slice(0, index)])
function clearSelection() {
  selection.basics = []
  selection.factIds = []
}
function chooseAll() {
  selection.basics = (Object.keys(basicLabels) as (keyof typeof basicLabels)[]).filter(
    (key) => !!review.value.basics[key].trim() && !props.document.basics[key].trim(),
  )
  selection.factIds = review.value.experiences
    .filter((entry, index) => !duplicate(entry, index))
    .map((entry) => entry.factId)
}
watch(
  () => props.preview,
  (value) => {
    review.value = structuredClone(toRaw(value))
    error.value = ''
    confirmed.value = false
    chooseAll()
  },
)
watch(
  review,
  () => {
    confirmed.value = false
  },
  { deep: true },
)
watch(
  selection,
  () => {
    confirmed.value = false
  },
  { deep: true },
)
chooseAll()
function mutate(action: () => void) {
  error.value = ''
  try {
    action()
    confirmed.value = false
  } catch (e) {
    error.value = e instanceof Error ? e.message : '候选调整失败，请重试。'
  }
}
function remove(index: number) {
  const [entry] = review.value.experiences.splice(index, 1)
  selection.factIds = selection.factIds.filter((id) => id !== entry?.factId)
}
function split(index: number) {
  mutate(() => {
    const entry = review.value.experiences[index]!,
      chosen = selection.factIds.includes(entry.factId)
    if (!splits[entry.factId]) throw new Error('请先选择第二条经历的起始行。')
    const parts = splitCandidate(toRaw(entry), splits[entry.factId]!)
    review.value.experiences.splice(index, 1, ...parts)
    if (chosen) selection.factIds.push(parts[1]!.factId)
  })
}
function merge(index: number) {
  mutate(() => {
    const a = review.value.experiences[index]!,
      b = review.value.experiences[index + 1]!
    const merged = mergeCandidates(toRaw(a), toRaw(b)),
      chosen = selection.factIds.includes(a.factId) || selection.factIds.includes(b.factId)
    review.value.experiences.splice(index, 2, merged)
    selection.factIds = selection.factIds.filter((id) => id !== a.factId && id !== b.factId)
    if (chosen) selection.factIds.push(merged.factId)
  })
}
function recover(index: number) {
  mutate(() => {
    const pending = review.value.unassigned?.[index]
    if (!pending) return
    const entry = candidateFromUnassigned(
      pending,
      props.pdfImportId ? 'PDF_IMPORT' : 'TEXT_IMPORT',
      props.pdfImportId,
    )
    review.value.experiences.push(entry)
    review.value.unassigned!.splice(index, 1)
    selection.factIds.push(entry.factId)
  })
}
function apply() {
  error.value = ''
  if (!selectedCount.value) return
  const snapshot = structuredClone(toRaw(review.value))
  emit(
    'apply',
    snapshot,
    { basics: [...selection.basics], factIds: [...selection.factIds] },
    confirmed.value,
  )
}
</script>
<template>
  <section class="card candidate-review" aria-label="核对候选经历">
    <header class="review-heading">
      <div>
        <p class="eyebrow">{{ review.method === 'AI' ? '智能拆分完成' : '规则拆分结果' }}</p>
        <h2>识别到 {{ review.experiences.length }} 条候选经历</h2>
      </div>
      <span class="selection-count">已选 {{ selection.factIds.length }} 条经历</span>
    </header>
    <p>逐条检查分类和内容，勾选后加入经历库。上传与解析本身不会创建经历。</p>
    <p v-for="warning in review.warnings" :key="warning" class="note">{{ warning }}</p>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <fieldset :disabled="busy">
      <details class="basics-review">
        <summary>基本信息单独核对</summary>
        <div class="basic-grid">
          <label v-for="(label, key) in basicLabels" :key="key">
            <span class="check"
              ><input
                v-model="selection.basics"
                type="checkbox"
                :value="key"
                :disabled="!review.basics[key].trim() || !!document.basics[key].trim()"
              />{{ label }}</span
            >
            <input
              v-model="review.basics[key]"
              :maxlength="key === 'email' ? 200 : 100"
              :disabled="!!document.basics[key].trim()"
              placeholder="原文未明确，保持空白"
            />
            <small v-if="document.basics[key].trim()"
              >已有：{{ document.basics[key] }}。本次保留，不覆盖。</small
            >
          </label>
        </div>
      </details>
      <div class="actions review-tools">
        <button type="button" class="secondary-button" @click="chooseAll">选择全部新内容</button
        ><button
          type="button"
          class="secondary-button"
          @click="clearSelection"
        >
          取消全选</button
        ><small>重复或疑似重复的条目默认不勾选。</small>
      </div>
      <p v-if="!review.experiences.length" class="note">
        尚未识别到独立经历。可以将下方待处理内容转为候选，或调整原文后重新拆分。
      </p>
      <article v-for="(entry, index) in review.experiences" :key="entry.factId" class="candidate-card">
        <header>
          <label class="check"
            ><input v-model="selection.factIds" type="checkbox" :value="entry.factId" /><strong
              >{{ index + 1 }}. {{ entry.title || '未命名经历' }}</strong
            ></label
          ><button type="button" class="text-button" @click="remove(index)">移除候选</button>
        </header>
        <p v-if="duplicate(entry, index)" class="duplicate-note" role="status">
          {{
            duplicate(entry, index)?.kind === 'exact'
              ? '内容重复，导入时自动去重'
              : '可能重复，请与已有经历核对；仍可勾选作为独立经历'
          }}：{{ duplicate(entry, index)?.entry.title }}
        </p>
        <div class="candidate-columns">
          <details class="source-panel" open>
            <summary>对应原文 · {{ entry.source.origin === 'PDF_IMPORT' ? 'PDF' : '粘贴文字' }}</summary>
            <pre>{{ entry.source.excerpt }}</pre>
          </details>
          <div class="candidate-fields">
            <div class="field-pair">
              <label
                >分类<select v-model="entry.module">
                  <option v-for="(label, module) in moduleLabels" :key="module" :value="module">
                    {{ label }}
                  </option>
                </select></label
              ><label>标题<input v-model="entry.title" maxlength="200" /></label>
            </div>
            <label v-if="entry.module === 'CUSTOM'"
              >自定义分类名称<input
                v-model="entry.customModule"
                maxlength="100"
                placeholder="请填写分类名称"
            /></label>
            <label
              >学校 / 公司 / 组织<input
                v-model="entry.organization"
                maxlength="200"
                placeholder="原文未明确时留空"
            /></label>
            <div class="field-pair">
              <label>开始时间<input v-model="entry.startDate" type="month" /></label
              ><label
                >结束时间<input v-model="entry.endDate" type="month" /><small
                  >至今或未明确时留空</small
                ></label
              >
            </div>
            <label
              >经历正文<textarea v-model="entry.originalText" rows="6" maxlength="10000"></textarea>
            </label>
          </div>
        </div>
        <div class="candidate-adjust">
          <details v-if="entry.originalText.split('\n').length > 1">
            <summary>拆成两条经历</summary>
            <label
              >从这一行开始作为第二条<select v-model.number="splits[entry.factId]">
                <option :value="undefined" disabled>选择拆分位置</option>
                <option
                  v-for="(line, row) in entry.originalText.split('\n').slice(1)"
                  :key="row"
                  :value="row + 1"
                >
                  第 {{ row + 2 }} 行：{{ line.slice(0, 45) || '（空行）' }}
                </option>
              </select></label
            ><button type="button" class="secondary-button" @click="split(index)">确认拆分</button>
          </details>
          <button
            v-if="index + 1 < review.experiences.length"
            type="button"
            class="text-button"
            @click="merge(index)"
          >
            与下一条合并
          </button>
        </div>
      </article>
      <section v-if="review.unassigned?.length" class="unassigned-panel" aria-label="待处理内容">
        <h3>待处理内容（{{ review.unassigned.length }} 段）</h3>
        <p>以下文字尚未归入经历。请检查是否遗漏了项目、学校或任职记录。</p>
        <article v-for="(item, index) in review.unassigned" :key="`${item.startLine}-${index}`">
          <small>原文第 {{ item.startLine }}–{{ item.endLine }} 行</small>
          <pre>{{ item.text }}</pre>
          <div class="actions">
            <button type="button" class="secondary-button" @click="recover(index)">转为候选经历</button
            ><button type="button" class="text-button" @click="review.unassigned.splice(index, 1)">
              忽略这段内容
            </button>
          </div>
        </article>
      </section>
      <footer class="import-submit">
        <label class="check"
          ><input v-model="confirmed" type="checkbox" />我已核对所选经历，均为真实内容，可用于简历</label
        >
        <div class="actions">
          <button type="button" class="primary-button" :disabled="!selectedCount" @click="apply">
            {{ submitLabel }}</button
          ><button type="button" class="secondary-button" @click="emit('cancel')">取消候选</button>
        </div>
        <small>只有确认后的经历才用于简历；未勾选的候选不会入库。</small>
      </footer>
    </fieldset>
  </section>
</template>
<style scoped>
.review-heading,
.candidate-card > header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}
.review-heading h2 {
  margin: 0;
}
.eyebrow {
  color: var(--jh-accent);
  font-size: 13px;
  margin: 0 0 8px;
}
.selection-count {
  color: var(--jh-accent);
  white-space: nowrap;
}
fieldset {
  border: 0;
  padding: 0;
  margin: 0;
  min-width: 0;
}
.basics-review {
  padding: 16px;
  background: #f5f9fa;
  border-radius: 10px;
}
summary {
  cursor: pointer;
  color: var(--jh-accent);
}
.basic-grid,
.field-pair {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}
.basic-grid {
  margin-top: 16px;
}
.review-tools {
  margin: 20px 0;
}
small {
  color: var(--jh-muted);
  line-height: 1.6;
}
.candidate-card {
  border: 1px solid var(--jh-line);
  border-radius: 12px;
  padding: 20px;
  margin: 18px 0;
}
.candidate-card > header {
  padding-bottom: 14px;
  border-bottom: 1px solid var(--jh-line);
}
.candidate-card > header label {
  margin: 0;
}
.text-button {
  border: 0;
  background: transparent;
  color: var(--jh-accent);
  padding: 6px 0;
  font: inherit;
  font-size: 14px;
  cursor: pointer;
}
.candidate-columns {
  display: grid;
  grid-template-columns: minmax(0, 0.8fr) minmax(0, 1.2fr);
  gap: 24px;
  margin-top: 20px;
}
.source-panel {
  background: #f5f8fa;
  border-radius: 8px;
  padding: 14px;
  align-self: start;
}
pre {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  font: inherit;
  font-size: 14px;
  line-height: 1.8;
  max-height: 420px;
  overflow: auto;
}
.candidate-fields label {
  margin: 0 0 14px;
}
.candidate-fields input,
.candidate-fields select,
.candidate-fields textarea {
  width: 100%;
  box-sizing: border-box;
}
.duplicate-note {
  background: #fff5de;
  padding: 12px;
  border-radius: 8px;
  font-size: 14px;
}
.candidate-adjust {
  display: flex;
  flex-wrap: wrap;
  align-items: start;
  gap: 20px;
}
.candidate-adjust details {
  max-width: 100%;
}
.unassigned-panel {
  padding: 20px;
  border: 1px dashed #b4c8d2;
  border-radius: 10px;
}
.unassigned-panel article + article {
  border-top: 1px solid var(--jh-line);
  margin-top: 16px;
  padding-top: 16px;
}
.import-submit {
  position: sticky;
  bottom: 12px;
  z-index: 3;
  background: #fff;
  border: 1px solid var(--jh-line);
  padding: 16px;
  border-radius: 10px;
  margin-top: 20px;
  box-shadow: 0 4px 18px #1232;
}
.import-submit .actions {
  margin: 12px 0;
}
@media (max-width: 850px) {
  .candidate-columns {
    grid-template-columns: 1fr;
  }
  .source-panel pre {
    max-height: 200px;
  }
}
@media (max-width: 540px) {
  .basic-grid,
  .field-pair {
    grid-template-columns: 1fr;
  }
  .review-heading {
    align-items: start;
    flex-direction: column;
  }
  .candidate-card {
    padding: 14px;
  }
  .import-submit {
    position: static;
  }
}
</style>
