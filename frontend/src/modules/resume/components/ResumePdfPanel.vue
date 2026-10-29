<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ApiError } from '@/shared/api/http'
import { useAccountSession } from '@/modules/account'
import { errorMessage } from '../api/workspace'
import type { PreviewController } from '../editor/preview'
const props = defineProps<{ preview: PreviewController; dirty?: boolean; historical?: boolean; canGenerate: boolean }>()
const downloadError = ref(''), downloading = ref(false)
const session = useAccountSession()
const status = computed(() => ({ QUEUED: '等待编译', RUNNING: '正在编译', SUCCEEDED: 'PDF 已生成', FAILED: 'PDF 未更新', CANCELLED: '任务已取消' })[props.preview.state.job?.status ?? 'SUCCEEDED'])
const stale = computed(() => !!props.preview.state.successful && (!props.preview.matchesTarget || (!props.historical && !props.preview.state.successful.current)))
watch(() => props.preview.target?.revision, () => { downloadError.value = '' })
async function download() {
  const epoch = session.epoch.value, exportId = props.preview.state.successful?.exportId
  downloading.value = true; downloadError.value = ''
  try {
    const result = await props.preview.download()
    if (!result || epoch !== session.epoch.value) return
    const url = URL.createObjectURL(result.blob), anchor = document.createElement('a')
    anchor.href = url; anchor.download = '简历.pdf'; anchor.click(); setTimeout(() => URL.revokeObjectURL(url), 1000)
  } catch (error) {
    if (epoch !== session.epoch.value || props.preview.state.successful?.exportId !== exportId) return
    downloadError.value = errorMessage(error)
    if (error instanceof ApiError && error.status === 401) await session.retry()
  } finally { downloading.value = false }
}
</script>
<template>
  <section class="resume-card resume-preview" aria-label="PDF 预览">
    <div class="resume-section-heading"><h2>{{ historical ? '历史版本 PDF' : 'PDF 预览' }}</h2><span class="resume-pill">A4 · 单页</span></div>
    <p v-if="historical" class="resume-note">正在查看选中的历史修订，不会改变当前版本。</p>
    <p v-else-if="dirty && preview.state.url" class="resume-note">有未保存修改：下方 PDF 仍对应已保存内容。</p>
    <p v-if="stale" class="resume-note">当前显示旧预览，与所选修订或当前排版资源不一致。</p>
    <p v-if="preview.state.job" class="resume-hint" role="status">{{ status }}<span v-if="preview.state.working">…</span></p>
    <p v-if="preview.state.error || downloadError" class="resume-error" role="alert">{{ preview.state.error || downloadError }}</p>
    <div class="resume-inline-actions resume-preview-actions">
      <button type="button" class="resume-secondary" :disabled="!canGenerate || preview.state.working" @click="preview.generate()">{{ preview.state.job?.status === 'FAILED' ? '重试生成 PDF' : '生成已保存内容的 PDF' }}</button>
      <button type="button" class="resume-small" :disabled="!canGenerate || preview.state.working" @click="preview.existing()">检查已有预览</button>
      <button type="button" class="resume-secondary" :disabled="!preview.state.successful || downloading" @click="download">{{ downloading ? '下载中…' : stale ? '下载所示旧 PDF' : '下载 PDF' }}</button>
    </div>
    <template v-if="preview.state.url">
      <p class="resume-hint">对应修订：{{ preview.state.successful?.revision.slice(0, 8) }} · 预览与下载使用同一份文件</p>
      <iframe :src="`${preview.state.url}#toolbar=0&view=FitH`" title="简历 PDF 预览" />
    </template>
    <div v-else class="resume-empty-preview"><span aria-hidden="true">▤</span><h3>{{ canGenerate ? '等待生成预览' : '保存后生成预览' }}</h3><p>填写并保存内容后，生成可搜索的单页 PDF。</p></div>
  </section>
</template>
