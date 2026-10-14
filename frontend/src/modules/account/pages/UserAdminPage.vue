<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import type { AdminUser } from '../api/types'
import { useAdminUsers } from '../adminUsers'

const users = useAdminUsers()
const { filters, items, page, total, pageCount, loading, error, notice, selected, changing, actionError, selectionStale, isAdmin, targetStatus } = users
const dialog = ref<HTMLDialogElement | null>(null)
const cancelButton = ref<HTMLButtonElement | null>(null)
let returnFocus: HTMLElement | null = null
const statusLabels = { ACTIVE: '正常', DISABLED: '已禁用', DELETING: '删除处理中', DELETED: '已删除' }

function openConfirmation(row: AdminUser, event: Event): void {
  if (!users.select(row)) return
  returnFocus = event.currentTarget instanceof HTMLElement ? event.currentTarget : null
}

watch(selected, async (row) => {
  await nextTick()
  if (row && dialog.value && !dialog.value.open) { dialog.value.showModal(); cancelButton.value?.focus() }
  if (!row && dialog.value?.open) {
    dialog.value.close()
    if (returnFocus?.isConnected) returnFocus.focus()
    else document.getElementById('user-query')?.focus()
  }
})

function formatDate(value: string): string {
  return new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(value))
}
onMounted(() => { void users.load() })
onBeforeUnmount(() => { dialog.value?.close() })
</script>

<template>
  <section>
    <span class="eyebrow">管理员</span><h1>用户管理</h1>
    <p class="muted">查询账号并调整学生账号状态。禁用会使已有登录会话失效，恢复后用户需要重新登录。</p>
    <div v-if="!isAdmin" class="module-card" role="alert"><h2>无权访问</h2><p>只有管理员可以查看用户列表。</p></div>
    <template v-else>
      <div class="module-card">
        <form class="filter-form" @submit.prevent="users.load(1)">
          <div class="filter-field"><label for="user-query">用户名</label><input id="user-query" v-model="filters.query" maxlength="32" placeholder="输入用户名关键词" autocomplete="off" :disabled="changing" /></div>
          <div class="filter-field"><label for="user-status">账号状态</label><select id="user-status" v-model="filters.status" :disabled="changing"><option value="">全部</option><option value="ACTIVE">正常</option><option value="DISABLED">已禁用</option><option value="DELETING">删除处理中</option><option value="DELETED">已删除</option></select></div>
          <div class="filter-field page-size"><label for="user-page-size">每页数量</label><select id="user-page-size" v-model.number="filters.size" :disabled="changing"><option :value="10">10</option><option :value="20">20</option><option :value="50">50</option><option :value="100">100</option></select></div>
          <button class="primary-button" type="submit" :disabled="loading || changing">{{ loading ? '查询中…' : '查询' }}</button>
        </form>
        <p v-if="notice" class="success-message" role="status">{{ notice }}</p>
        <div v-if="error" class="error-message" role="alert"><span>{{ error }}</span><button type="button" :disabled="loading || changing" @click="users.load(page)">重试查询</button></div>
        <p v-if="loading" role="status" aria-live="polite">正在加载用户列表…</p>
        <p v-else-if="!items.length && !error" class="empty-state">没有符合条件的账号。</p>
        <div v-if="items.length" class="table-scroll">
          <table><caption class="visually-hidden">用户账号、角色、状态和注册时间</caption>
            <thead><tr><th scope="col">用户名</th><th scope="col">角色</th><th scope="col">状态</th><th scope="col">注册时间</th><th scope="col">操作</th></tr></thead>
            <tbody><tr v-for="row in items" :key="row.userId"><th scope="row">{{ row.username || '已清除账号资料' }}</th><td>{{ row.role === 'ADMIN' ? '管理员' : '学生' }}</td><td><span class="status-badge" :class="row.status.toLowerCase()">{{ statusLabels[row.status] }}</span></td><td>{{ formatDate(row.createdAt) }}</td><td>
              <button v-if="users.canModify(row)" type="button" class="row-action" :class="{ destructive: row.status === 'ACTIVE' }" :disabled="changing || loading" @click="openConfirmation(row, $event)">{{ row.status === 'ACTIVE' ? '禁用' : '恢复' }}</button>
              <span v-else class="muted">{{ row.role === 'ADMIN' ? '管理员只读' : '状态不可调整' }}</span>
            </td></tr></tbody>
          </table>
        </div>
        <div class="pagination"><span>{{ loading ? '正在查询账号…' : `共 ${total} 个账号 · 第 ${page} / ${pageCount} 页` }}</span><div><button type="button" :disabled="page <= 1 || loading || changing" @click="users.load(page - 1)">上一页</button><button type="button" :disabled="page >= pageCount || loading || changing" @click="users.load(page + 1)">下一页</button></div></div>
      </div>

      <dialog ref="dialog" class="status-dialog" aria-labelledby="status-dialog-title" aria-describedby="status-dialog-description" @cancel.prevent="users.cancelSelection()" @close="users.cancelSelection()">
        <template v-if="selected">
          <h2 id="status-dialog-title">{{ targetStatus === 'DISABLED' ? '禁用' : '恢复' }}账号 {{ selected.username }}</h2>
          <p id="status-dialog-description">{{ targetStatus === 'DISABLED' ? '确认后，这个学生账号将无法登录，已有登录会话也会失效。该操作不会删除账号或求职资料。' : '确认后，这个学生账号可以重新登录。之前失效的会话不会恢复。' }}</p>
          <p v-if="actionError" class="error-message" role="alert">{{ actionError }}</p>
          <div class="dialog-actions"><button ref="cancelButton" type="button" autofocus :disabled="changing" @click="users.cancelSelection()">取消</button><button type="button" class="primary-button" :class="{ 'danger-button': targetStatus === 'DISABLED' }" :disabled="changing || selectionStale" @click="users.confirmChange()">{{ changing ? '正在提交…' : targetStatus === 'DISABLED' ? '确认禁用' : '确认恢复' }}</button></div>
        </template>
      </dialog>
    </template>
  </section>
</template>

<style scoped>
.filter-form { display: flex; flex-wrap: wrap; align-items: end; gap: 16px; } .filter-field { flex: 1; min-width: 160px; } .page-size { flex: 0 1 100px; min-width: 100px; }
label { display: block; font-size: 13px; font-weight: 650; margin-bottom: 8px; } input, select { width: 100%; min-height: 42px; border: 1px solid #b8cdce; border-radius: 6px; padding: 9px 11px; font: inherit; background: #fff; }
input:focus-visible, select:focus-visible { outline: 3px solid #16746740; border-color: #167467; outline-offset: 1px; }
.filter-form .primary-button { min-height: 42px; } .table-scroll { width: 100%; overflow-x: auto; margin-top: 24px; }
table { border-collapse: collapse; width: 100%; text-align: left; font-size: 14px; } th, td { padding: 15px 12px; border-bottom: 1px solid #e3ecea; white-space: nowrap; } thead th { background: #f3f8f6; color: #466269; font-size: 13px; } tbody th { font-weight: 500; }
.status-badge { display: inline-block; border-radius: 20px; padding: 5px 10px; background: #eef2f3; font-size: 12px; color: #536c73; } .status-badge.active { background: #eaf7f0; color: #216047; } .status-badge.disabled { background: #fff1e5; color: #885320; }
.row-action { border: 1px solid #b8cdce; border-radius: 6px; color: #186a56; background: #fff; padding: 7px 12px; } .row-action.destructive { color: #983831; border-color: #e9c5c0; }
.pagination { display: flex; flex-wrap: wrap; justify-content: space-between; align-items: center; gap: 12px; margin-top: 24px; font-size: 13px; color: #536c73; } .pagination div { display: flex; gap: 10px; }
.pagination button, .error-message button, .dialog-actions > button:first-child { border: 1px solid #b8cdce; border-radius: 6px; color: #315157; background: #fff; padding: 8px 12px; }
.error-message, .success-message { border-radius: 6px; padding: 12px; font-size: 13px; line-height: 1.8; overflow-wrap: anywhere; } .error-message { color: #983831; background: #fff0ed; } .success-message { color: #17654e; background: #edf8f1; }
.error-message button { margin-left: 12px; } .empty-state { text-align: center; margin: 36px 0; color: #64777e; }
.status-dialog { width: min(480px, calc(100vw - 40px)); border: 1px solid #d4e2df; border-radius: 12px; padding: 28px; color: #172b36; } .status-dialog::backdrop { background: #0e283b70; }
.status-dialog h2 { line-height: 1.6; overflow-wrap: anywhere; } .status-dialog p { font-size: 14px; color: #536c73; } .dialog-actions { display: flex; justify-content: flex-end; gap: 12px; margin-top: 28px; } .danger-button { background: #a43d35; }
.visually-hidden { position: absolute; width: 1px; height: 1px; padding: 0; margin: -1px; overflow: hidden; clip: rect(0, 0, 0, 0); white-space: nowrap; border: 0; }
</style>
