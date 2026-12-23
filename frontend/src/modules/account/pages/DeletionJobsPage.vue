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
  <section class="admin-page">
    <header class="admin-heading">
      <div>
        <h1>账号删除任务</h1>
        <p>跟踪删除进度，查看各模块的数据清理结果。</p>
      </div>
      <div class="list-actions">
        <RouterLink v-if="jobs.length || listError" class="admin-btn" to="/admin/users">返回用户管理</RouterLink>
        <button class="admin-btn" type="button" :disabled="listLoading || !isAdmin" @click="state.loadList(page)">
          <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <path d="M21 4v6h-6M3 20v-6h6M20.8 10a9 9 0 0 0-16.5-2.6M3.2 14a9 9 0 0 0 16.5 2.6" />
          </svg>
          {{ listLoading ? '加载中…' : '刷新列表' }}
        </button>
      </div>
    </header>
    <div class="admin-panel" :aria-busy="listLoading">
      <p v-if="listError" class="admin-message error" role="alert">{{ listError }}</p>
      <div v-else-if="listLoading" class="admin-empty" role="status">正在查询删除任务…</div>
      <div v-else-if="!jobs.length" class="admin-empty no-jobs">
        <svg width="112" height="92" viewBox="0 0 112 92" fill="none" aria-hidden="true">
          <ellipse cx="56" cy="81" rx="40" ry="4" fill="#b1cefa" opacity=".42" />
          <circle cx="55" cy="44" r="39" fill="#e1edff" />
          <g stroke-linecap="round" stroke-linejoin="round" stroke-width="2">
            <rect x="32" y="17" width="49" height="60" rx="7" fill="#c1dafa" stroke="#89afeb" />
            <rect x="28" y="15" width="49" height="60" rx="7" fill="#fff" stroke="#5e90da" />
            <rect x="41" y="11" width="23" height="9" rx="4" fill="#d9eaff" stroke="#5e90da" />
            <path d="M39 34h4m-4 11h4m-4 11h4" stroke="#376dc5" stroke-width="3" />
            <path d="M50 34h16M50 45h16M50 56h9" stroke="#9cbce9" />
            <circle cx="77" cy="64" r="15" fill="#487ed4" stroke="#fff" />
            <path d="M77 56v8l5 3" stroke="#fff" />
            <path d="M13 40h7m-3.5-3.5v7M90 24h8m-4-4v8" stroke="#91b5ec" />
          </g>
        </svg>
        <h2>暂无删除任务</h2>
        <p>在用户管理中确认删除账号后，任务会显示在这里。</p>
        <RouterLink class="admin-btn primary" to="/admin/users">返回用户管理</RouterLink>
      </div>
      <template v-else>
        <div class="admin-scroll">
          <table class="admin-table task-records" aria-label="账号删除任务">
            <thead>
              <tr>
                <th scope="col">任务编号</th>
                <th scope="col">目标账号标识</th>
                <th scope="col">状态</th>
                <th scope="col">受理时间</th>
                <th scope="col">完成时间</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="job in jobs" :key="job.jobId">
                <th scope="row">
                  <RouterLink class="task-id" :to="{ name: 'DeletionJobPage', params: { jobId: job.jobId } }"
                    :title="job.jobId" :aria-label="`查看删除任务 ${job.jobId}`">{{ job.jobId.slice(0, 8) }}…</RouterLink>
                </th>
                <td class="target-id" data-label="目标账号标识">{{ job.targetUserId }}</td>
                <td class="task-state">
                  <span class="admin-status" :class="{
                    positive: job.state === 'COMPLETED',
                    warning: job.state === 'BLOCKED_DEPENDENCY',
                    negative: job.state === 'RETRY_REQUIRED',
                  }">{{ deletionStateLabels[job.state] }}</span>
                </td>
                <td data-label="受理时间">{{ new Date(job.createdAt).toLocaleString('zh-CN') }}</td>
                <td data-label="完成时间">{{ job.state === 'COMPLETED' && job.completedAt ? new Date(job.completedAt).toLocaleString('zh-CN') : '尚未完成' }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="admin-pagination">
          <span>共 {{ total }} 个任务<span v-if="pageCount > 1"> · 第 {{ page }} / {{ pageCount }} 页</span></span>
          <div v-if="pageCount > 1" class="list-actions">
            <button class="admin-btn small" type="button" :disabled="listLoading || page <= 1" @click="state.loadList(page - 1)">上一页</button>
            <button class="admin-btn small" type="button" :disabled="listLoading || page >= pageCount" @click="state.loadList(page + 1)">下一页</button>
          </div>
        </div>
      </template>
    </div>
  </section>
</template>

<style scoped>
.list-actions { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; }
.no-jobs { display: flex; flex-direction: column; align-items: center; justify-content: center; min-height: 335px; text-align: center; }
.no-jobs h2 { margin: 14px 0 6px; font-size: 19px; color: var(--jh-ink); }
.no-jobs p { margin: 0 0 20px; font-size: 14px; color: var(--admin-muted); }
.task-id { color: var(--admin-accent); text-underline-offset: 3px; }
.task-records .target-id { min-width: 160px; max-width: 320px; overflow-wrap: anywhere; white-space: normal; }
@media (max-width: 700px) {
  .list-actions a { display: none; }
}
</style>
