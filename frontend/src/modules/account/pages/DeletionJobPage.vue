<script setup lang="ts">
import { watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import DeletionJobPanel from '../components/DeletionJobPanel.vue'
import { useDeletion } from '../deletion'
const route = useRoute()
const state = useDeletion()
const { job, jobBusy, jobError } = state
watch(() => route.params.jobId, (jobId) => { void state.loadJob(jobId) }, { immediate: true })
</script>

<template>
  <section><span class="eyebrow">管理员</span><h1>删除任务详情</h1><RouterLink to="/admin/deletion-jobs">返回任务列表</RouterLink>
    <p v-if="jobError" class="error-message" role="alert">{{ jobError }}</p><p v-if="jobBusy === 'LOAD'" role="status">正在查询删除任务…</p>
    <DeletionJobPanel v-if="job" :job="job" :busy="Boolean(jobBusy)" @refresh="state.loadJob(route.params.jobId)" @retry="state.retryJob()" />
    <button v-if="jobError && !jobBusy" class="primary-button" type="button" @click="state.loadJob(route.params.jobId)">重新查询任务</button>
  </section>
</template>

<style scoped>.error-message { margin-top: 24px; padding: 12px 14px; border-radius: 6px; background: #fff0ed; color: #983831; font-size: 14px; line-height: 1.8; }</style>
