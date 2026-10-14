<script setup lang="ts">
import type { DeepReadonly } from 'vue'
import type { DeletionJob } from '../api/types'
import { cleanupModuleLabels, deletionStateLabels, stepStateLabels } from '../workflowLabels'
defineProps<{ job: DeepReadonly<DeletionJob>; busy: boolean }>()
defineEmits<{ refresh: []; retry: [] }>()
function time(value: string | null): string { return value ? new Date(value).toLocaleString('zh-CN') : '—' }
</script>

<template>
  <div class="module-card">
    <div class="job-heading"><h2>{{ deletionStateLabels[job.state] }}</h2><button type="button" class="secondary-button" :disabled="busy" @click="$emit('refresh')">{{ busy ? '处理中…' : '刷新任务' }}</button></div>
    <p v-if="job.state === 'COMPLETED'" class="success-message" role="status">各模块清理和账号收尾已完成。此状态表示业务数据清理完成。</p>
    <p v-else class="warning-message">删除尚未完成。账号已进入删除流程，各模块准备和清理结果分别记录。</p>
    <dl class="job-metadata"><dt>任务标识</dt><dd>{{ job.jobId }}</dd><dt>目标账号标识</dt><dd>{{ job.targetUserId }}</dd><dt>受理时间</dt><dd>{{ time(job.createdAt) }}</dd><dt>完成时间</dt><dd>{{ job.state === 'COMPLETED' ? time(job.completedAt) : '尚未完成' }}</dd></dl>
    <p v-if="job.errorCode" class="error-message">任务处理原因：{{ job.errorCode }}</p>
    <div class="table-scroll"><table><caption>各模块准备与清理步骤</caption><thead><tr><th scope="col">模块</th><th scope="col">阶段</th><th scope="col">状态</th><th scope="col">尝试次数</th><th scope="col">处理原因</th><th scope="col">后续重试</th></tr></thead>
      <tbody><tr v-for="step in job.steps" :key="`${step.module}:${step.phase}`"><th scope="row">{{ cleanupModuleLabels[step.module] }}</th><td>{{ step.phase === 'PREPARE' ? '停止与隔离任务' : '清理数据' }}</td><td>{{ stepStateLabels[step.state] }}</td><td>{{ step.attemptCount }}</td><td>{{ step.errorCode || '—' }}</td><td>{{ step.nextRetryAt ? time(step.nextRetryAt) : step.retryAllowed ? '可手动重试' : '—' }}</td></tr></tbody>
    </table></div>
    <p v-if="job.state === 'BLOCKED_DEPENDENCY'" class="warning-message">部分数据清理服务尚未接入，需要对应模块负责人完成接入后继续。不会将未接入步骤记为完成。</p>
    <button v-if="job.retryAllowed && job.state !== 'COMPLETED'" class="primary-button retry-button" type="button" :disabled="busy" @click="$emit('retry')">重试未完成步骤</button>
  </div>
</template>

<style scoped>
.job-heading { display: flex; align-items: center; justify-content: space-between; gap: 14px; flex-wrap: wrap; } .job-heading h2 { margin: 0; }
.secondary-button { border: 1px solid #b8cdce; background: #fff; color: #315157; border-radius: 6px; padding: 9px 13px; }
.job-metadata { display: grid; grid-template-columns: 110px minmax(0, 1fr); gap: 12px; font-size: 14px; } dt { color: #64777e; } dd { margin: 0; overflow-wrap: anywhere; }
.success-message, .warning-message, .error-message { border-radius: 6px; padding: 12px 14px; font-size: 14px; line-height: 1.8; overflow-wrap: anywhere; }
.success-message { color: #17654e; background: #edf8f1; } .warning-message { color: #71541d; background: #fff6df; } .error-message { color: #983831; background: #fff0ed; }
.table-scroll { overflow-x: auto; margin-top: 24px; } table { border-collapse: collapse; width: 100%; text-align: left; font-size: 13px; } caption { text-align: left; font-size: 15px; font-weight: 650; padding-bottom: 12px; }
th, td { padding: 13px 10px; border-bottom: 1px solid #e3ecea; white-space: nowrap; } thead th { background: #f3f8f6; color: #466269; } tbody th { font-weight: 500; } .retry-button { margin-top: 18px; }
</style>
