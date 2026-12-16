<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ApiError } from '@/shared/api/http'
import { applicationApi, appointmentTitle, sameOpening, stageLabels, stages, toInstant, toLocalInput, type Application, type ApplicationDraft, type ApplicationInitial } from '../applications'

const props = defineProps<{ item?: Application; initial?: ApplicationInitial; day?: string; records?: Application[] }>()
const emit = defineEmits<{ close: []; saved: [entry: Application]; removed: [id: string]; refresh: [] }>()
const dialog = ref<HTMLDialogElement>()
const companyInput = ref<HTMLInputElement>()
const draft = reactive({
  company: props.item?.company ?? props.initial?.company ?? '',
  position: props.item?.position ?? props.initial?.position ?? '',
  stage: props.item?.stage ?? 'PLANNED',
  time: toLocalInput(props.item?.nextAt ?? null) || (props.day ? props.day + 'T09:00' : ''),
  note: props.item?.note ?? '',
})
const original = JSON.stringify(draft)
const existing = computed(() => !props.item && props.records?.find(row => row.stage !== 'CLOSED' && sameOpening(draft, row)))
const suggestedNote = computed(() => {
  if (!props.initial?.resumeNote || !sameOpening(draft, props.initial) || draft.note.includes(props.initial.resumeNote)) return ''
  return [draft.note, props.initial.resumeNote].filter(Boolean).join('\n')
})
const scheduleChanged = computed(() => props.item?.nextAt && draft.stage !== props.item.stage &&
  draft.stage !== 'CLOSED' && draft.time === toLocalInput(props.item.nextAt))
const action = ref<'edit' | 'remove' | 'discard'>('edit')
const busy = ref(false)
const problem = ref('')
const conflict = ref(false)
const timeZone = Intl.DateTimeFormat().resolvedOptions().timeZone
// An uncertain creation is retried with the same data and key, even if the first response was lost.
const pendingCreate = ref<{ draft: ApplicationDraft; requestId: string }>()
const title = computed(() => {
  if (action.value === 'discard') return '放弃未保存的修改？'
  if (action.value === 'remove') return '删除这条投递记录？'
  return props.item ? '编辑投递记录' : '新增投递记录'
})

onMounted(() => {
  dialog.value?.showModal()
  if (draft.company && draft.position) dialog.value?.querySelector('select')?.focus()
  else companyInput.value?.focus()
})
onBeforeUnmount(() => dialog.value?.close())

function cancel() {
  if (busy.value) return
  if (action.value !== 'edit') {
    action.value = 'edit'
  } else if (!conflict.value && !pendingCreate.value && JSON.stringify(draft) !== original) {
    action.value = 'discard'
  } else {
    if (pendingCreate.value || conflict.value) emit('refresh')
    emit('close')
  }
}

async function submit() {
  if (busy.value || conflict.value) return
  if (action.value === 'discard') {
    emit('close')
    return
  }
  busy.value = true
  problem.value = ''
  try {
    if (action.value === 'remove' && props.item) {
      const result = await applicationApi.remove(props.item)
      if (!result.deleted) throw new Error('删除结果待核对，请刷新记录。')
      emit('removed', props.item.id)
      return
    }
    const data: ApplicationDraft = {
      company: draft.company.trim(), position: draft.position.trim(), stage: draft.stage,
      nextAt: draft.stage === 'CLOSED' ? null : toInstant(draft.time), note: draft.note.trim(),
    }
    if (!data.company || !data.position) throw new Error('请填写公司名称和岗位名称。')
    if (props.item) {
      emit('saved', await applicationApi.change(props.item, data))
    } else {
      pendingCreate.value ??= { draft: data, requestId: crypto.randomUUID() }
      const { draft: input, requestId } = pendingCreate.value
      emit('saved', await applicationApi.create(input, requestId))
    }
  } catch (err) {
    conflict.value = err instanceof ApiError && [404, 409].includes(err.status)
    if (conflict.value) {
      problem.value = '这条记录已在其他页面更改或删除。请复制需要保留的内容，重新加载后再编辑。'
      action.value = 'edit'
    } else if (pendingCreate.value && err instanceof ApiError &&
      (err.status === 0 || err.status >= 500 || err.code === 'INVALID_RESPONSE')) {
      problem.value = '尚未收到保存结果，可重试本次提交或关闭后查看列表。'
    } else {
      pendingCreate.value = undefined
      problem.value = err instanceof Error ? err.message : '操作未完成，请重试。'
    }
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <dialog ref="dialog" aria-labelledby="application-heading" @cancel.prevent="cancel">
    <form @submit.prevent="submit">
      <header>
        <h2 id="application-heading">{{ title }}</h2>
        <button type="button" class="close" aria-label="关闭" :disabled="busy" @click="cancel">×</button>
      </header>
      <fieldset v-if="action === 'edit'" :disabled="busy || (!!pendingCreate && !conflict)">
        <label>公司名称<input ref="companyInput" v-model="draft.company" maxlength="100" required placeholder="填写公司或机构名称" /></label>
        <label>岗位名称<input v-model="draft.position" maxlength="100" required placeholder="例如：前端开发实习生" /></label>
        <small v-if="existing" class="duplicate" role="status">已有同公司同岗位记录，当前为“{{ stageLabels[existing.stage] }}”。请核对是否属于另一批次。</small>
        <div class="dates">
          <label>投递阶段
            <select v-model="draft.stage">
              <option v-for="stage in stages" :key="stage" :value="stage">{{ stageLabels[stage] }}</option>
            </select>
          </label>
          <label v-if="draft.stage !== 'CLOSED'">{{ appointmentTitle(draft.stage) }}时间（选填）
            <input v-model="draft.time" type="datetime-local" min="2000-01-01T00:00" max="2099-12-31T23:59" />
          </label>
        </div>
        <small v-if="scheduleChanged" role="status">仍是上一阶段的时间，请核对或清空后保存。</small>
        <small v-else-if="draft.stage !== 'CLOSED'">按设备所在时区 {{ timeZone }} 记录，可在日程里导出至个人日历。</small>
        <small v-else>结束后将清除该记录的待办时间。</small>
        <label>备注（选填）<textarea v-model="draft.note" maxlength="1000" rows="3" placeholder="记录岗位渠道、面试轮次、地点或下一步安排"></textarea></label>
        <small v-if="initial?.resumeNotice" role="status">{{ initial.resumeNotice }}</small>
        <div v-else-if="suggestedNote" class="export-note">
          <small>{{ initial?.resumeNote }}</small>
          <button type="button" :disabled="suggestedNote.length > 1000" @click="draft.note = suggestedNote">将简历版本加入备注</button>
          <small v-if="suggestedNote.length > 1000">请先精简备注，最多 1000 字。</small>
        </div>
      </fieldset>
      <p v-else-if="action === 'remove'">将同时删除「{{ item?.company }} · {{ item?.position }}」的备注和日程。删除后无法恢复。</p>
      <p v-else>关闭后将丢失本次填写的内容。</p>
      <p v-if="problem" role="alert">{{ problem }}</p>
      <footer>
        <button v-if="item && action === 'edit' && !conflict" type="button" class="danger" :disabled="busy" @click="action = 'remove'; problem = ''">删除记录</button>
        <button v-if="!conflict" type="button" :disabled="busy" @click="cancel">{{ action === 'edit' ? '取消' : '返回编辑' }}</button>
        <button v-if="conflict" class="save" type="button" @click="cancel">重新加载</button>
        <button v-else :class="action === 'edit' ? 'save' : 'confirm-danger'" :disabled="busy">
          {{ busy ? '处理中…' : action === 'remove' ? '确认删除' : action === 'discard' ? '放弃修改' : pendingCreate ? '重试保存' : '保存记录' }}
        </button>
      </footer>
    </form>
  </dialog>
</template>

<style scoped>
dialog { width: min(490px, calc(100% - 28px)); max-height: 92dvh; border: 0; border-radius: 18px; padding: 0; color: var(--jh-ink); box-shadow: 0 16px 78px #17386533; }
dialog::backdrop { background: #10284c65; backdrop-filter: blur(3px); }
form { padding: clamp(20px, 4vw, 30px); }
header, footer { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
h2 { font: 650 23px/1.5 var(--jh-serif); margin: 0; }
fieldset { display: grid; gap: 16px; min-width: 0; border: none; padding: 0; margin: 23px 0 4px; }
label { display: grid; gap: 7px; font-weight: 550; font-size: 14px; min-width: 0; }
input, select, textarea { color: var(--jh-ink); font: 400 14px/1.5 var(--jh-sans); padding: 10px; width: 100%; min-width: 0; border: 1px solid #c8d6e5; border-radius: 8px; background: #fff; }
textarea { resize: vertical; }
.dates { display: grid; grid-template-columns: 1fr 1.85fr; gap: 14px; }
small { color: var(--jh-muted); line-height: 1.6; margin-top: -7px; }
.duplicate { color: #92531b; }
.export-note { display: grid; gap: 6px; justify-items: start; padding: 10px 12px; border-radius: 10px; background: #f0f6ff; }
.export-note small { margin: 0; overflow-wrap: anywhere; }
.export-note button { font-size: 13px; padding: 5px 9px; color: var(--jh-accent); }
button { border: 1px solid #d3dfe8; background: white; color: var(--jh-ink); border-radius: 8px; padding: 9px 16px; font-size: 14px; }
button:hover { filter: brightness(.96); }
.close { font-size: 23px; border: none; padding: 2px 9px; }
.save { color: white; background: #245abd; border-color: #245abd; }
.danger, [role=alert] { color: #a23130; }
.danger { margin-right: auto; border: none; padding-left: 0; }
.confirm-danger { background: #a23130; color: white; }
footer { justify-content: end; margin-top: 25px; flex-wrap: wrap; }
p { font-size: 14px; overflow-wrap: anywhere; }
:focus-visible { outline: 2px solid #3972d5; outline-offset: 2px; }
@media(max-width: 450px) { .dates { grid-template-columns: 1fr; } }
</style>
