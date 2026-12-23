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
  <section class="admin-page">
    <header class="admin-heading">
      <div>
        <h1>删除任务详情</h1>
        <p>系统清理完关联数据并注销账号后，任务才会显示为已完成。</p>
      </div>
      <RouterLink class="admin-btn" to="/admin/deletion-jobs">
        <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <path d="M20 12H4m7-7-7 7 7 7" />
        </svg>
        返回任务列表
      </RouterLink>
    </header>
    <div v-if="jobError" class="admin-message error load-error" role="alert">
      <span>{{ jobError }}</span>
      <button v-if="!jobBusy" class="admin-btn small" type="button" @click="state.loadJob(route.params.jobId)">重新查询任务</button>
    </div>
    <div v-if="jobBusy === 'LOAD'" class="admin-panel">
      <div class="admin-empty" role="status">正在查询删除任务…</div>
    </div>
    <DeletionJobPanel v-if="job" :job="job" :busy="Boolean(jobBusy)" @refresh="state.loadJob(route.params.jobId)" @retry="state.retryJob()" />
  </section>
</template>

<style scoped>
.load-error { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 12px; }
</style>
