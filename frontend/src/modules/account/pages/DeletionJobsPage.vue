<script setup lang="ts">
import { onMounted } from 'vue'
import { RouterLink } from 'vue-router'
import { useDeletion } from '../deletion'
import { deletionStateLabels } from '../workflowLabels'
const state = useDeletion()
const { jobs, listLoading, listError, page, pageCount, total, isAdmin } = state
onMounted(() => { void state.loadList() })
</script>

<template>
  <section><span class="eyebrow">管理员</span><h1>账号删除任务</h1><p class="muted">查看已受理任务与各模块进度。受理和处理中均不代表删除已完成。</p><RouterLink to="/admin/users">返回用户管理</RouterLink>
    <div class="module-card"><div class="list-heading"><h2>任务列表</h2><button class="primary-button" type="button" :disabled="listLoading || !isAdmin" @click="state.loadList(page)">{{ listLoading ? '加载中…' : '刷新列表' }}</button></div>
      <p v-if="listError" class="error-message" role="alert">{{ listError }}</p><p v-if="listLoading" role="status">正在查询删除任务…</p><p v-if="!listLoading && !listError && !jobs.length" class="muted">暂无删除任务。</p>
      <div v-if="jobs.length" class="table-scroll"><table><thead><tr><th scope="col">任务</th><th scope="col">目标账号标识</th><th scope="col">状态</th><th scope="col">受理时间</th><th scope="col">完成时间</th></tr></thead><tbody><tr v-for="job in jobs" :key="job.jobId"><th scope="row"><RouterLink :to="{ name: 'DeletionJobPage', params: { jobId: job.jobId } }" :title="job.jobId">{{ job.jobId.slice(0, 8) }}…</RouterLink></th><td>{{ job.targetUserId }}</td><td>{{ deletionStateLabels[job.state] }}</td><td>{{ new Date(job.createdAt).toLocaleString('zh-CN') }}</td><td>{{ job.state === 'COMPLETED' && job.completedAt ? new Date(job.completedAt).toLocaleString('zh-CN') : '尚未完成' }}</td></tr></tbody></table></div>
      <div class="pagination"><span>{{ listLoading ? '正在查询…' : `共 ${total} 个任务 · 第 ${page} / ${pageCount} 页` }}</span><div><button type="button" :disabled="listLoading || page <= 1" @click="state.loadList(page - 1)">上一页</button><button type="button" :disabled="listLoading || page >= pageCount" @click="state.loadList(page + 1)">下一页</button></div></div>
    </div>
  </section>
</template>

<style scoped>
.list-heading, .pagination { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 14px; } .list-heading h2 { margin: 0; }
.table-scroll { overflow-x: auto; margin-top: 22px; } table { border-collapse: collapse; width: 100%; text-align: left; font-size: 13px; } th, td { padding: 14px 12px; border-bottom: 1px solid #e3ecea; white-space: nowrap; } thead th { background: #f3f8f6; color: #466269; } tbody th { font-weight: 500; }
.error-message { padding: 12px 14px; border-radius: 6px; background: #fff0ed; color: #983831; font-size: 14px; line-height: 1.8; }
.pagination { margin-top: 24px; color: #64777e; font-size: 13px; } .pagination div { display: flex; gap: 10px; } .pagination button { border: 1px solid #b8cdce; border-radius: 6px; background: #fff; color: #315157; padding: 9px 13px; }
</style>
