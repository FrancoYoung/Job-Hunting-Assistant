<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import type { Experience } from '../api/types'
import { emptyProfile, moduleLabels, validateProfile } from '../domain/profile'
import { writingHints } from '../domain/library'
const props = defineProps<{ entry: Experience; isNew: boolean }>()
const emit = defineEmits<{ complete: [entry: Experience]; close: [] }>()
const draft = ref<Experience>(JSON.parse(JSON.stringify(props.entry)))
const initial = JSON.stringify(props.entry), dialog = ref<HTMLDialogElement>(), discard = ref(false), error = ref('')
const hint = computed(() => writingHints[draft.value.module])
function close() {
  if (JSON.stringify(draft.value) !== initial) { discard.value = true; return }
  emit('close')
}
function complete() {
  error.value = ''
  try {
    const document = emptyProfile(); document.experiences = [draft.value]; validateProfile(document)
    if (draft.value.confirmed && !draft.value.originalText.trim()) throw new Error('请先填写经历描述，再确认可用于简历。')
    emit('complete', JSON.parse(JSON.stringify(draft.value)))
  } catch (e) { error.value = e instanceof Error ? e.message : '请检查填写内容。'; void nextTick(() => document.getElementById('entry-error')?.focus()) }
}
onMounted(() => dialog.value?.showModal())
</script>
<template>
  <dialog ref="dialog" class="experience-dialog" aria-labelledby="editor-title" @cancel.prevent="close">
    <form @submit.prevent="complete">
      <header><div><span class="eyebrow">{{ isNew ? '记录一段真实经历' : '完善经历内容' }}</span><h2 id="editor-title">{{ isNew ? '添加' : '编辑' }}{{ moduleLabels[draft.module] }}</h2></div><button type="button" class="close-button" aria-label="关闭经历编辑" @click="close">×</button></header>
      <div class="editor-body">
        <p class="editor-hint">{{ hint.description }}<br><small>如实记录即可，之后可针对不同岗位优化表达。</small></p>
        <div class="grid" @input="draft.confirmed = false">
          <label>经历类别<select v-model="draft.module" @change="draft.confirmed = false"><option v-for="(label, key) in moduleLabels" :key="key" :value="key">{{ label }}</option></select></label>
          <label v-if="draft.module === 'CUSTOM'">自定义类别名称<input v-model="draft.customModule" maxlength="100" required></label>
          <label class="full">经历标题 <span class="required">必填</span><input v-model="draft.title" autofocus maxlength="200" required :placeholder="hint.title"></label>
          <label class="full">{{ hint.organization }}<input v-model="draft.organization" maxlength="200"></label>
          <label>开始时间 · 选填<input v-model="draft.startDate" type="month"></label><label>结束时间 · 选填<input v-model="draft.endDate" type="month"><small>进行中可留空</small></label>
          <label v-if="draft.module === 'SKILL'" class="full">掌握状态<select v-model="draft.mastery" @change="draft.confirmed = false"><option value="UNSPECIFIED">尚未说明</option><option value="MASTERED">确认掌握</option><option value="NOT_MASTERED">明确不会（不用于简历）</option></select></label>
          <label class="full">经历描述<textarea v-model="draft.originalText" rows="6" maxlength="10000" :placeholder="hint.description"></textarea><small>{{ draft.originalText.length }} / 10000 字</small></label>
        </div>
        <details v-if="draft.source.origin !== 'MANUAL'" class="source"><summary>查看导入原文</summary><pre>{{ draft.source.excerpt }}</pre></details>
        <label class="check confirmation"><input v-model="draft.confirmed" type="checkbox">我已核对，以上是我的真实经历，可用于简历</label>
        <p v-if="draft.originalText.length > 6000" class="note">经历库可保留完整描述；用于简历的单条描述需精简到 6000 字以内。</p>
        <p class="small">未勾选可先保留为待核对内容。修改后需要重新确认。</p>
        <p v-if="error" id="entry-error" class="error" role="alert" tabindex="-1">{{ error }}</p>
        <div v-if="discard" class="discard" role="alert"><p>放弃本次尚未完成的编辑？</p><button type="button" class="secondary-button" @click="discard = false">继续编辑</button> <button type="button" class="danger-button" @click="emit('close')">放弃编辑</button></div>
      </div>
      <footer><span>保存后自动同步到经历库</span><button type="button" class="secondary-button" @click="close">取消</button><button class="primary-button" type="submit">{{ draft.confirmed ? '保存经历' : '保存为待核对' }}</button></footer>
    </form>
  </dialog>
</template>
<style scoped>
.experience-dialog{width:min(660px,calc(100vw - 28px));max-height:90dvh;padding:0;border:1px solid #cfddd7;border-radius:18px;color:#203d33;box-shadow:0 24px 90px #17382938}.experience-dialog::backdrop{background:#152c285e;backdrop-filter:blur(3px)}header{display:flex;align-items:center;justify-content:space-between;padding:24px 28px 18px;border-bottom:1px solid #e3ebe6}h2{font-size:23px;margin:6px 0 0}.close-button{border:0;background:#f1f5f2;width:34px;height:34px;border-radius:50%;font-size:24px;color:#496257}.editor-body{padding:20px 28px}.editor-hint{background:#f0f6f1;border-radius:10px;padding:14px 16px;margin:0 0 22px;font-size:14px}.editor-hint small,small{color:#728079;font-size:12px}.required{color:#97712e;font-size:11px}.confirmation{padding:14px;background:#edf5f0;border-radius:9px}.source{margin-top:16px}.discard{padding:12px;border:1px solid #e2c99f;border-radius:8px;background:#fff9ed}footer{position:sticky;bottom:0;display:flex;align-items:center;justify-content:flex-end;gap:10px;padding:16px 24px;background:#fff;border-top:1px solid #e3ebe6}footer span{margin-right:auto;font-size:12px;color:#708077}@media(max-width:600px){header,.editor-body{padding:18px}footer{padding:14px;flex-wrap:wrap}footer span{flex-basis:100%}}
</style>
