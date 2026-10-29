<script setup lang="ts">
import { computed, onBeforeUnmount, watch } from 'vue'
import { useAccountSession } from '@/modules/account'
import { generationApi, type GenerationTask } from '../api/generation'
import { exportError } from '../api/workspace'
import { GenerationController } from '../editor/generation'
const props = defineProps<{ resumeId: string; initialTaskId?: string; saved: boolean; dirty: boolean }>()
const emit = defineEmits<{ task: [task: GenerationTask]; loadSaved: [] }>()
const session = useAccountSession()
const generation = new GenerationController(generationApi, undefined, undefined, task => emit('task', task))
const state = generation.state
const status = computed(() => ({ QUEUED: '等待生成', GENERATING: '正在组织岗位定向内容', VALIDATING: '正在校验事实', PDF_PENDING: '内容已保存，正在处理 PDF', SUCCEEDED: '本次生成完成', FAILED: '生成未完成', SAVED_PDF_FAILED: '内容已保存，PDF 未完成' })[state.task?.status ?? 'QUEUED'])
const pdfStatus = computed(() => ({ NOT_REQUESTED: '尚未开始', QUEUED: '等待编译', RUNNING: '正在编译', SUCCEEDED: '单页 PDF 已生成', FAILED: 'PDF 未生成', CANCELLED: 'PDF 任务已取消' })[state.task?.pdfStatus ?? 'NOT_REQUESTED'])
const canStart = computed(() => !!state.capabilities?.ready && !props.saved && !props.dirty && !state.working && !generation.active)
watch(() => props.resumeId, id => { if (id) void generation.load(id, props.initialTaskId); else generation.clear() }, { immediate: true })
watch(() => props.initialTaskId, id => { if (id && id !== state.task?.taskId) void generation.load(props.resumeId, id) })
watch(session.epoch, () => generation.clear(), { flush: 'sync' })
onBeforeUnmount(() => generation.clear())
</script>
<template>
  <section class="resume-card resume-generation" aria-label="中文岗位定向生成">
    <div class="resume-section-heading"><h2>中文岗位定向生成</h2><button class="resume-small" :disabled="state.checking" @click="generation.capabilities()">{{ state.checking ? '检查中…' : '检查服务状态' }}</button></div>
    <p class="resume-hint">首次生成使用经历库中已确认的事实和指定岗位目标。内容通过事实校验后保存为首版，再生成单页 PDF。</p>
    <div v-if="state.capabilities && !state.capabilities.ready" class="resume-note" role="status">
      <strong>定向生成暂不可用</strong>
      <p>可继续使用下方表单手动编辑、保存和生成 PDF。</p>
      <ul class="resume-generation-readiness">
        <li>已确认经历：{{ state.capabilities.sourceReady ? '接口可用' : '尚未就绪' }}</li>
        <li>生成模型：{{ state.capabilities.modelReady ? '已配置' : '尚未就绪' }}</li>
        <li>事实校验：{{ state.capabilities.validatorReady ? '接口可用' : '尚未就绪' }}</li>
      </ul>
      <p>不会把未通过校验的 AI 内容保存为正式简历。</p>
    </div>
    <p v-if="!state.capabilities && !state.checking" class="resume-note">尚未确认生成服务是否可用；手动编辑不受影响。</p>
    <p v-if="state.error" class="resume-error" role="alert">{{ state.error }}</p>
    <p v-if="state.notice" class="resume-note" role="status">{{ state.notice }}</p>
    <template v-if="!saved && state.task?.contentStatus !== 'SAVED'">
      <label>岗位目标 ID<input v-model="state.targetId" aria-label="生成使用的岗位目标 ID" :disabled="state.working || generation.active || generation.pendingRequest" maxlength="128" placeholder="从职位匹配中选定的岗位目标 ID" /></label>
      <p v-if="dirty" class="resume-note">你已有未保存的手动输入。首次生成仅用于空草稿；可先保存手动内容，或另建一份空简历。</p>
      <p v-if="generation.active" class="resume-hint">生成期间仍可手动编辑；若保存了手动内容，本次生成将不能覆盖它。</p>
      <button v-if="state.task?.status === 'FAILED'" class="resume-primary" :disabled="!canStart" @click="generation.submit(true)">发起新的生成任务</button>
      <button v-else-if="!state.task" class="resume-primary" :disabled="!canStart" @click="generation.submit()">{{ generation.pendingRequest ? '重新检查这次请求' : '按岗位生成中文简历' }}</button>
    </template>
    <div v-if="state.task" class="resume-generation-progress" aria-live="polite">
      <p><strong>{{ status }}</strong></p>
      <dl><dt>正文</dt><dd>{{ state.task.contentStatus === 'SAVED' ? '已保存为正式版本' : '尚未保存正式内容' }}</dd><dt>PDF</dt><dd>{{ pdfStatus }}</dd></dl>
      <p v-if="state.task.contentStatus === 'SAVED'" class="resume-hint">本次保存修订：{{ state.task.revision?.slice(0, 8) }}。查看时会重新读取服务器内容，不自动替换正在输入的文字。</p>
      <p v-if="state.task.status === 'SAVED_PDF_FAILED'" class="resume-note">{{ exportError(state.task.errorCode) }} 可载入已保存内容，在 PDF 面板重试或精简后重新保存，无须再次生成正文。</p>
      <div class="resume-inline-actions">
        <button class="resume-small" :disabled="state.working" @click="generation.check()">{{ state.working ? '正在更新任务…' : '检查任务' }}</button>
        <button v-if="state.task.contentStatus === 'SAVED'" class="resume-secondary" @click="emit('loadSaved')">载入已保存内容</button>
      </div>
    </div>
  </section>
</template>
<style scoped>
.resume-generation-readiness { padding-left: 20px; line-height: 1.9; }
.resume-generation-progress { margin-top: 16px; border-top: 1px solid #dce6e7; padding-top: 4px; }
dl { display: grid; grid-template-columns: 48px 1fr; gap: 9px 14px; font-size: 13px; }
dt { color: #6b8085; } dd { margin: 0; }
</style>
