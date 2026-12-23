<script setup lang="ts">
import type { DeepReadonly } from 'vue'
import type { DeletionJob } from '../api/types'
import { cleanupModuleLabels, deletionStateLabels, stepStateLabels } from '../workflowLabels'

defineProps<{ job: DeepReadonly<DeletionJob>; busy: boolean }>()
defineEmits<{ refresh: []; retry: [] }>()
function time(value: string | null): string { return value ? new Date(value).toLocaleString('zh-CN') : '—' }
</script>

<template>
  <section class="admin-panel job-panel" :aria-busy="busy">
    <div class="job-heading">
      <h2>{{ deletionStateLabels[job.state] }}</h2>
      <button type="button" class="admin-btn" :disabled="busy" @click="$emit('refresh')">
        {{ busy ? '处理中…' : '刷新任务' }}
      </button>
    </div>
    <dl class="job-metadata">
      <div><dt>任务标识</dt><dd>{{ job.jobId }}</dd></div>
      <div><dt>目标账号标识</dt><dd>{{ job.targetUserId }}</dd></div>
      <div><dt>受理时间</dt><dd>{{ time(job.createdAt) }}</dd></div>
      <div><dt>完成时间</dt><dd>{{ job.state === 'COMPLETED' ? time(job.completedAt) : '尚未完成' }}</dd></div>
    </dl>
    <p v-if="job.state === 'COMPLETED'" class="admin-message success" role="status">该账号的业务数据已清理，账号已注销。</p>
    <p v-else-if="job.state === 'BLOCKED_DEPENDENCY'" class="admin-message warning">
      部分清理服务暂不可用，删除尚未完成。系统会保留已完成的步骤，服务恢复后可继续重试。
    </p>
    <p v-else-if="job.state === 'RETRY_REQUIRED'" class="admin-message warning">删除尚未完成，请核对失败的步骤和处理原因。</p>
    <p v-if="job.errorCode" class="admin-message error" role="alert">任务处理原因 {{ job.errorCode }}</p>
    <div class="admin-scroll">
      <table class="admin-table task-records">
        <caption>各模块准备与清理步骤</caption>
        <thead>
          <tr>
            <th scope="col">模块</th>
            <th scope="col">阶段</th>
            <th scope="col">状态</th>
            <th scope="col">尝试次数</th>
            <th scope="col">处理原因</th>
            <th scope="col">后续重试</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="step in job.steps" :key="`${step.module}:${step.phase}`">
            <th scope="row">{{ cleanupModuleLabels[step.module] }}</th>
            <td data-label="阶段">{{ step.phase === 'PREPARE' ? '停止与隔离任务' : '清理数据' }}</td>
            <td class="task-state">
              <span class="admin-status" :class="{
                positive: step.state === 'COMPLETED',
                warning: step.state === 'BLOCKED_DEPENDENCY',
                negative: step.state === 'RETRY_REQUIRED',
              }">{{ stepStateLabels[step.state] }}</span>
            </td>
            <td data-label="尝试次数">{{ step.attemptCount }}</td>
            <td data-label="处理原因" class="reason" :class="{ 'no-value': !step.errorCode }">{{ step.errorCode || '—' }}</td>
            <td data-label="后续重试" :class="{ 'no-value': !step.nextRetryAt && !step.retryAllowed }">{{ step.nextRetryAt ? time(step.nextRetryAt) : step.retryAllowed ? '可手动重试' : '—' }}</td>
          </tr>
        </tbody>
      </table>
    </div>
    <button v-if="job.retryAllowed && job.state !== 'COMPLETED'" class="admin-btn primary retry-button" type="button"
      :disabled="busy" @click="$emit('retry')">重试未完成步骤</button>
  </section>
</template>

<style scoped>
.job-panel { display: grid; grid-template-columns: minmax(0, 1fr); gap: 18px; }
.job-heading { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.job-heading h2 { margin: 0; font-size: 19px; }
.job-metadata {
  display: grid; grid-template-columns: repeat(2, minmax(0, 1.6fr)) repeat(2, minmax(0, 1fr));
  margin: 0; gap: 16px 24px; padding: 18px; background: var(--admin-wash); border-radius: 12px;
}
dt { color: var(--admin-muted); font-size: 13px; }
dd { margin: 6px 0 0; font-size: 14px; font-variant-numeric: tabular-nums; overflow-wrap: anywhere; }
caption { text-align: left; font-size: 16px; font-weight: 600; padding-bottom: 14px; }
.task-records .reason { max-width: 230px; white-space: normal; overflow-wrap: anywhere; }
.retry-button { justify-self: end; }
@media (max-width: 1120px) {
  .job-metadata { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 710px) {
  .job-metadata { grid-template-columns: 1fr; }
}
</style>
