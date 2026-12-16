<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import type { Experience } from '../api/types'
import { emptyProfile, moduleLabels, validateProfile } from '../domain/profile'
import { writingHints } from '../domain/library'
const props = defineProps<{ entry: Experience; isNew: boolean }>()
const emit = defineEmits<{ complete: [entry: Experience]; close: [] }>()
const draft = ref<Experience>(JSON.parse(JSON.stringify(props.entry)))
const dialog = ref<HTMLDialogElement>(),
  discard = ref(false),
  error = ref('')
const facts = computed(() => JSON.stringify({ ...draft.value, confirmed: false }))
const initialFacts = facts.value,
  initiallyConfirmed = props.isNew && draft.value.source.origin === 'MANUAL' ? true : draft.value.confirmed
const edited = computed(() => facts.value !== initialFacts)
const confirmed = ref(initiallyConfirmed)
const modified = computed(() => edited.value || confirmed.value !== draft.value.confirmed)
defineExpose({ modified })
const hint = computed(() => writingHints[draft.value.module])
const keepEditing = ref<HTMLButtonElement>()
const titleInput = ref<HTMLInputElement>()
function resumeEditing() {
  discard.value = false
  void nextTick(() => titleInput.value?.focus())
}
function close() {
  if (modified.value) {
    discard.value = true
    void nextTick(() => keepEditing.value?.focus())
    return
  }
  emit('close')
}
function complete() {
  if (!props.isNew && !modified.value) {
    emit('close')
    return
  }
  error.value = ''
  try {
    const entry = { ...draft.value, confirmed: confirmed.value }
    const document = emptyProfile()
    document.experiences = [entry]
    validateProfile(document)
    if (entry.confirmed && !entry.originalText.trim())
      throw new Error('请先填写经历描述，再确认可用于简历。')
    emit('complete', JSON.parse(JSON.stringify(entry)))
  } catch (e) {
    error.value = e instanceof Error ? e.message : '请检查填写内容。'
    void nextTick(() => document.getElementById('entry-error')?.focus())
  }
}
onMounted(() => dialog.value?.showModal())
</script>
<template>
  <dialog ref="dialog" class="experience-dialog" aria-labelledby="editor-title" @cancel.prevent="close">
    <form @submit.prevent="complete">
      <header class="editor-heading">
        <h2 id="editor-title">{{ isNew ? '添加' : '编辑' }}{{ moduleLabels[draft.module] }}</h2>
        <button type="button" class="close-button" aria-label="关闭经历编辑" @click="close">×</button>
      </header>
      <div class="editor-body">
        <div class="editor-fields">
          <label class="full"
            ><span>经历标题 <small class="required">必填</small></span
            ><input
              ref="titleInput"
              v-model="draft.title"
              autofocus
              maxlength="200"
              required
              :placeholder="hint.title"
          /></label>
          <label
            >经历类别<select v-model="draft.module">
              <option v-for="(label, key) in moduleLabels" :key="key" :value="key">{{ label }}</option>
            </select></label
          >
          <label>{{ hint.organization }}<input v-model="draft.organization" maxlength="200" /></label>
          <label v-if="draft.module === 'CUSTOM'" class="full"
            >自定义类别名称<input v-model="draft.customModule" maxlength="100" required
          /></label>
          <label>开始时间 · 选填<input v-model="draft.startDate" type="month" /></label>
          <label
            >结束时间 · 选填<input v-model="draft.endDate" type="month" /><small>进行中可留空</small></label
          >
          <label v-if="draft.module === 'SKILL'" class="full"
            >掌握状态<select v-model="draft.mastery">
              <option value="UNSPECIFIED">尚未说明</option>
              <option value="MASTERED">确认掌握</option>
              <option value="NOT_MASTERED">明确不会（不用于简历）</option>
            </select></label
          >
          <label class="full description-field">
            <span class="field-caption"
              >经历描述 <small>{{ draft.originalText.length }} / 10000 字</small></span
            >
            <textarea
              v-model="draft.originalText"
              rows="4"
              maxlength="10000"
              :placeholder="hint.description"
            ></textarea>
          </label>
        </div>
        <details v-if="draft.source.origin !== 'MANUAL'" class="source">
          <summary>查看导入原文</summary>
          <pre>{{ draft.source.excerpt }}</pre>
        </details>
        <div class="verification">
          <label class="check confirmation"
            ><input v-model="confirmed" type="checkbox" />我已核对，以上是我的真实经历，可用于简历</label
          >
          <p>手动添加的经历默认已确认；若暂不用于简历，可取消勾选先保留为待核对。</p>
        </div>
        <p v-if="draft.originalText.length > 6000" class="note">
          经历库可保留完整描述，用于简历的单条描述需精简到 6000 字以内。
        </p>
        <p v-if="error" id="entry-error" class="error" role="alert" tabindex="-1">{{ error }}</p>
      </div>
      <footer v-if="discard" class="discard">
        <span role="alert">放弃本次尚未完成的编辑？</span>
        <button ref="keepEditing" type="button" class="secondary-button" @click="resumeEditing">
          继续编辑
        </button>
        <button type="button" class="danger-button" @click="emit('close')">放弃编辑</button>
      </footer>
      <footer v-else>
        <span>保存后自动同步到经历库</span>
        <button type="button" class="secondary-button" @click="close">取消</button>
        <button class="primary-button" type="submit">{{ confirmed ? '保存经历' : '保存为待核对' }}</button>
      </footer>
    </form>
  </dialog>
</template>

<style scoped>
.experience-dialog {
  width: min(670px, calc(100vw - 42px));
  max-height: calc(100dvh - 56px);
  padding: 0;
  overflow: hidden;
  border: 1px solid #ffffffde;
  border-radius: 22px;
  color: #152f4a;
  background: linear-gradient(160deg, #e3f0fffa, #f8fbfff5 40%, #f4f8fffa);
  box-shadow:
    inset 0 1px #fff,
    0 24px 80px #143e6852;
}
.experience-dialog::backdrop {
  background: #19365753;
  backdrop-filter: blur(5px);
}
.experience-dialog form {
  display: flex;
  flex-direction: column;
  max-height: calc(100dvh - 60px);
}
.editor-heading,
footer,
.field-caption {
  display: flex;
  align-items: center;
  gap: 12px;
}
.editor-heading,
footer {
  flex-shrink: 0;
  padding-inline: 27px;
}
.editor-heading {
  justify-content: space-between;
  padding-block: 19px;
  border-bottom: 1px solid #cddff0;
}
.editor-heading h2 {
  margin: 0;
  color: #132f4a;
  font: 680 26px/1.35 var(--jh-sans);
  letter-spacing: -0.035em;
}
.close-button {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  padding: 0;
  border: 1px solid #bfd5e8;
  border-radius: 50%;
  background: #f8fcffb3;
  color: #38546e;
  font-size: 22px;
  line-height: 1;
}
.close-button:hover {
  background: #fff;
}
.editor-body {
  min-height: 0;
  padding: 20px 27px;
  overflow-y: auto;
  overscroll-behavior: contain;
}
.editor-fields {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px 18px;
}
.editor-fields .full {
  grid-column: 1 / -1;
}
.editor-fields label {
  color: #294660;
  font-size: 14px;
  font-weight: 550;
}
.editor-fields small {
  color: #546a80;
  font-size: 12px;
  font-weight: 400;
}
.editor-fields .required {
  margin-inline-start: 5px;
  color: #5c6f85;
}
.experience-dialog .editor-fields :is(input:not([type='checkbox']), select, textarea) {
  font-size: 14px;
  font-weight: 400;
  border-color: #bacfe4;
  border-radius: 9px;
  background: #ffffffdb;
}
.field-caption {
  justify-content: space-between;
}
.field-caption small {
  font-variant-numeric: tabular-nums;
}
.source {
  margin-top: 14px;
  font-size: 13px;
  color: #285a87;
}
.source summary {
  cursor: pointer;
}
.verification {
  margin-top: 16px;
  padding: 13px 15px;
  border: 1px solid #d3e2f1;
  border-radius: 11px;
  background: #ebf4ffbf;
}
.verification .confirmation {
  margin: 0;
  color: #2b4762;
}
.verification p {
  margin: 4px 0 0 25px;
  color: #536b81;
  font-size: 12px;
  line-height: 1.65;
}
footer {
  justify-content: flex-end;
  padding-block: 13px;
  border-top: 1px solid #d3e0ec;
  background: #f4f9ffed;
}
footer span {
  margin-right: auto;
  font-size: 12px;
  color: #546a80;
}
.experience-dialog footer button {
  border-radius: 9px;
}
.experience-dialog footer .primary-button {
  background: linear-gradient(180deg, #397bff, #2055df);
  border-color: #2c65e0;
  color: white;
}
.experience-dialog footer .primary-button:hover {
  background: #174dcc;
}
footer.discard {
  background: #fff6ed;
  border-color: #e4cdbd;
}
footer.discard span {
  color: #75472c;
  font-size: 13px;
}
</style>
