<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import type { AdminUser } from '../api/types'
import { avatarInitial } from '../avatar'
import { useAdminUsers } from '../adminUsers'
import { useDeletion } from '../deletion'
import { cleanupModuleLabels, impactLabels } from '../workflowLabels'
import { useAccountSession } from '../session'

const users = useAdminUsers()
const deletions = useDeletion()
const router = useRouter()
const session = useAccountSession()
const { previewUserId, preview, previewLoading, previewError, previewStale, confirmationUsername, submitting, createdJob, canSubmit } = deletions
const { filters, items, page, total, pageCount, loading, error, notice, selected, changing, actionError, selectionStale, isAdmin, targetStatus } = users
const dialog = ref<HTMLDialogElement | null>(null)
const cancelButton = ref<HTMLButtonElement | null>(null)
const deleteDialog = ref<HTMLDialogElement | null>(null)
const deleteCancelButton = ref<HTMLButtonElement | null>(null)
let returnFocus: HTMLElement | null = null
let deleteReturnFocus: HTMLElement | null = null
const statusLabels = { ACTIVE: '正常', DISABLED: '已禁用', DELETING: '删除处理中', DELETED: '已删除' }

function openConfirmation(row: AdminUser, event: Event): void {
  if (!users.select(row)) return
  returnFocus = event.currentTarget instanceof HTMLElement ? event.currentTarget : null
}
function openDeletion(row: AdminUser, event: Event): void {
  deleteReturnFocus = event.currentTarget instanceof HTMLElement ? event.currentTarget : null
  void deletions.openPreview(row.userId)
}

watch(previewUserId, async (userId) => {
  await nextTick()
  if (userId && deleteDialog.value && !deleteDialog.value.open) { deleteDialog.value.showModal(); deleteCancelButton.value?.focus() }
  if (!userId && deleteDialog.value?.open) {
    deleteDialog.value.close()
    if (deleteReturnFocus?.isConnected) deleteReturnFocus.focus()
    else document.getElementById('user-query')?.focus()
  }
})
watch(createdJob, (job) => { if (job) void router.push({ name: 'DeletionJobPage', params: { jobId: job.jobId } }) })

watch(selected, async (row) => {
  await nextTick()
  if (row && dialog.value && !dialog.value.open) { dialog.value.showModal(); cancelButton.value?.focus() }
  if (!row && dialog.value?.open) {
    dialog.value.close()
    if (returnFocus?.isConnected) returnFocus.focus()
    else document.getElementById('user-query')?.focus()
  }
})

const registrationTime = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium', timeStyle: 'short' })
function resetFilters() {
  filters.query = ''
  filters.status = ''
  void users.load(1)
}
onMounted(() => { void users.load() })
onBeforeUnmount(() => { dialog.value?.close(); deleteDialog.value?.close() })
</script>

<template>
  <section class="admin-page">
    <header class="admin-heading">
      <div>
        <h1>用户管理</h1>
        <p>仅可禁用、恢复或删除学生账号。</p>
      </div>
      <button class="admin-btn" type="button" :disabled="loading || changing || !isAdmin" @click="users.load(page)">
        <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <path d="M21 4v6h-6M3 20v-6h6M20.8 10a9 9 0 0 0-16.5-2.6M3.2 14a9 9 0 0 0 16.5 2.6" />
        </svg>
        刷新列表
      </button>
    </header>
    <div v-if="!isAdmin" class="admin-message error" role="alert">只有管理员可以查看用户列表。</div>
    <template v-else>
      <div class="admin-panel users-panel">
        <form class="filter-form" role="search" aria-label="查询用户" @submit.prevent="users.load(1)">
          <div class="search-field">
            <label for="user-query" class="visually-hidden">用户名</label>
            <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" aria-hidden="true">
              <circle cx="10.5" cy="10.5" r="7"/><path d="m16 16 5 5"/>
            </svg>
            <input id="user-query" v-model="filters.query" class="admin-input" type="search" maxlength="32"
              placeholder="搜索用户名" autocomplete="off" :disabled="changing" />
          </div>
          <label class="visually-hidden" for="user-status">账号状态</label>
          <select id="user-status" v-model="filters.status" class="admin-input" :disabled="changing">
            <option value="">全部状态</option>
            <option v-for="(label, key) in statusLabels" :key="key" :value="key">{{ label }}</option>
          </select>
          <button class="admin-btn primary" type="submit" :disabled="loading || changing">{{ loading ? '查询中…' : '查询' }}</button>
          <button class="admin-btn" type="button" :disabled="loading || changing" @click="resetFilters">重置</button>
        </form>
        <p v-if="notice" class="admin-message success" role="status">{{ notice }}</p>
        <div v-if="error" class="admin-message error query-error" role="alert">
          <span>{{ error }}</span>
          <button class="admin-btn small" type="button" :disabled="loading || changing" @click="users.load(page)">重试查询</button>
        </div>
        <div v-if="loading" class="admin-empty" role="status">正在加载用户列表…</div>
        <div v-else-if="!items.length && !error" class="admin-empty" role="status">
          没有符合条件的账号，请更换用户名或调整状态筛选。
        </div>
        <div v-if="items.length" class="admin-scroll">
          <table class="admin-table users-table">
            <caption class="visually-hidden">用户账号、角色、状态和注册时间</caption>
            <thead>
              <tr>
                <th scope="col">用户名</th>
                <th scope="col">角色</th>
                <th scope="col">状态</th>
                <th scope="col">注册时间</th>
                <th scope="col" class="actions-col">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in items" :key="row.userId">
                <th scope="row" class="username">
                  <div>
                    <span class="initial" :class="{ admin: row.role === 'ADMIN' }" aria-hidden="true">{{ avatarInitial(row.username).toUpperCase() }}</span>
                    <span>{{ row.username || '已清除账号资料' }}</span>
                  </div>
                </th>
                <td class="role">
                  <span v-if="row.role === 'ADMIN'" class="role-admin">管理员</span>
                  <template v-else>学生</template>
                </td>
                <td class="state">
                  <span class="admin-status" :class="{
                    positive: row.status === 'ACTIVE', warning: row.status === 'DISABLED', negative: row.status === 'DELETING',
                  }">{{ statusLabels[row.status] }}</span>
                </td>
                <td class="registered">
                  <span class="date-label">注册于 </span><time :datetime="row.createdAt">{{ registrationTime.format(new Date(row.createdAt)) }}</time>
                </td>
                <td class="actions-col">
                  <div class="actions">
                    <button v-if="users.canModify(row)" type="button" class="admin-btn small" :disabled="changing || loading"
                      @click="openConfirmation(row, $event)">{{ row.status === 'ACTIVE' ? '禁用' : '恢复' }}</button>
                    <span v-else-if="row.role === 'ADMIN' || row.status !== 'DELETING'" class="readonly">
                      {{ row.role === 'ADMIN' ? '管理员只读' : '状态不可调整' }}
                    </span>
                    <button v-if="row.role === 'STUDENT' && row.status !== 'DELETED' && row.userId !== session.user.value?.userId"
                      type="button" class="admin-btn small danger" :disabled="changing || loading || submitting"
                      @click="openDeletion(row, $event)">{{ row.status === 'DELETING' ? '查看删除预览' : '删除预览' }}</button>
                  </div>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div v-if="items.length" class="admin-pagination">
          <span>共 {{ total }} 个账号</span>
          <div class="pager">
            <label for="user-page-size">每页</label>
            <select id="user-page-size" v-model.number="filters.size" class="admin-input" :disabled="loading || changing" @change="users.load(1)">
              <option v-for="n in [10, 20, 50, 100]" :key="n" :value="n">{{ n }}</option>
            </select>
            <template v-if="pageCount > 1">
              <button type="button" class="admin-btn small" :disabled="page <= 1 || loading || changing" @click="users.load(page - 1)">上一页</button>
              <span>第 {{ page }} / {{ pageCount }} 页</span>
              <button type="button" class="admin-btn small" :disabled="page >= pageCount || loading || changing" @click="users.load(page + 1)">下一页</button>
            </template>
          </div>
        </div>
      </div>

      <dialog ref="dialog" class="status-dialog" aria-labelledby="status-dialog-title" aria-describedby="status-dialog-description"
        @cancel.prevent="users.cancelSelection()" @close="users.cancelSelection()">
        <template v-if="selected">
          <h2 id="status-dialog-title">{{ targetStatus === 'DISABLED' ? '禁用' : '恢复' }}账号 {{ selected.username }}</h2>
          <p id="status-dialog-description">
            {{ targetStatus === 'DISABLED'
              ? '禁用后，该学生将无法登录，现有会话也会失效。账号和求职资料会保留。'
              : '恢复后，该学生可以重新登录。之前失效的会话不会恢复。' }}
          </p>
          <p v-if="actionError" class="admin-message error" role="alert">{{ actionError }}</p>
          <div class="dialog-actions">
            <button ref="cancelButton" class="admin-btn" type="button" autofocus :disabled="changing" @click="users.cancelSelection()">取消</button>
            <button type="button" class="admin-btn primary" :class="{ danger: targetStatus === 'DISABLED' }"
              :disabled="changing || selectionStale" @click="users.confirmChange()">
              {{ changing ? '正在提交…' : targetStatus === 'DISABLED' ? '确认禁用' : '确认恢复' }}
            </button>
          </div>
        </template>
      </dialog>

      <dialog ref="deleteDialog" class="status-dialog deletion-dialog" aria-labelledby="deletion-dialog-title" aria-describedby="deletion-dialog-description"
        @cancel.prevent="deletions.closePreview()" @close="deletions.closePreview()">
        <h2 id="deletion-dialog-title">{{ preview ? `删除账号 ${preview.user.username || '已清除账号资料'}` : '账号删除预览' }}</h2>
        <p id="deletion-dialog-description">提交后，该账号将无法登录或发起新任务。系统会逐项清理关联资料，全部完成后才会标记为已删除。</p>
        <p v-if="previewLoading" role="status">正在检查影响范围和清理服务…</p>
        <p v-if="previewError" class="admin-message error" role="alert">{{ previewError }}</p>
        <template v-if="preview">
          <div class="preview-details">
            <section>
              <h3>影响范围</h3>
              <ul>
                <li v-for="category in preview.impactCategories" :key="category">{{ impactLabels[category] || category }}</li>
              </ul>
            </section>
            <section>
              <h3>清理服务</h3>
              <ul>
                <li v-for="dependency in preview.dependencies" :key="dependency.module" class="dependency">
                  {{ cleanupModuleLabels[dependency.module] }}
                  <span class="admin-status" :class="dependency.ready ? 'positive' : 'warning'">{{ dependency.ready ? '已就绪' : '尚未接入' }}</span>
                </li>
              </ul>
            </section>
          </div>
          <p v-if="!preview.canDelete || previewStale" class="admin-message warning">
            {{ preview.blockReason === 'ACCOUNT_STATE_CONFLICT'
              ? '账号当前状态不允许再次提交删除，请查看已有任务或重新查询。'
              : '清理条件尚未全部就绪，当前不能提交删除。你仍可以使用账号禁用功能。' }}
          </p>
          <RouterLink v-if="preview.existingJobId" class="admin-btn" :to="{ name: 'DeletionJobPage', params: { jobId: preview.existingJobId } }">查看已有删除任务</RouterLink>
          <div v-if="preview.canDelete && !preview.existingJobId && !previewStale" class="confirmation-field">
            <label for="deletion-username">删除后无法恢复。请输入完整用户名 <strong>{{ preview.user.username }}</strong> 确认。</label>
            <input id="deletion-username" v-model="confirmationUsername" class="admin-input" autocomplete="off" spellcheck="false" :disabled="submitting" />
          </div>
        </template>
        <div class="dialog-actions">
          <button ref="deleteCancelButton" class="admin-btn" type="button" autofocus :disabled="submitting" @click="deletions.closePreview()">取消</button>
          <button v-if="previewUserId && (previewError || previewStale || !preview?.canDelete)" type="button" class="admin-btn"
            :disabled="previewLoading || submitting" @click="deletions.openPreview(previewUserId)">重新获取预览</button>
          <button type="button" class="admin-btn primary danger" :disabled="!canSubmit" @click="deletions.confirmDeletion()">
            {{ submitting ? '正在受理…' : '确认提交删除任务' }}
          </button>
        </div>
      </dialog>
    </template>
  </section>
</template>

<style scoped>
.visually-hidden {
  position: absolute; width: 1px; height: 1px; overflow: hidden; padding: 0;
  margin: -1px; clip-path: inset(50%); white-space: nowrap;
}
.filter-form {
  display: grid; grid-template-columns: minmax(230px, 360px) minmax(140px, 176px) auto auto;
  justify-content: start; gap: 12px; margin-bottom: 20px;
}
.filter-form .admin-btn { min-width: 80px; }
.search-field { position: relative; }
.search-field svg { position: absolute; top: 50%; transform: translateY(-50%); left: 13px; color: var(--admin-muted); pointer-events: none; }
.search-field .admin-input { padding-left: 39px; }
.users-panel > .admin-message { margin-bottom: 14px; }
.query-error { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.users-table .username { width: 30%; white-space: normal; overflow-wrap: anywhere; }
.username div, .actions, .dialog-actions, .pager, .dependency { display: flex; align-items: center; gap: 10px; }
.initial {
  flex: none; display: grid; place-items: center; width: 34px; height: 34px;
  border: 1px solid #bcd2edab; border-radius: 50%; background: #e1edfc; color: #396195;
  font-size: 15px; font-weight: 600;
}
.initial.admin { background: #d0e3ff; color: #1648a0; }
.role-admin { color: var(--admin-accent); font-weight: 600; }
.registered, .readonly { color: var(--admin-muted); font-size: 13px; }
.date-label { display: none; }
.users-table .actions-col { text-align: right; }
.actions, .dialog-actions { justify-content: flex-end; }
.pager, .dialog-actions { flex-wrap: wrap; }
.pager .admin-input { width: auto; min-height: 32px; padding: 5px 9px; font-size: 13px; }
.status-dialog {
  width: min(470px, calc(100vw - 32px)); max-width: none; max-height: calc(100dvh - 40px);
  padding: var(--admin-pad); border: 1px solid #fff; border-radius: 19px; overflow-wrap: anywhere; overscroll-behavior: contain;
  color: var(--jh-ink); background: linear-gradient(140deg, #fff, #f2f7ff); box-shadow: 0 22px 72px #122e5b40;
}
.status-dialog::backdrop { background: #132e5059; -webkit-backdrop-filter: blur(4px); backdrop-filter: blur(4px); }
.status-dialog h2 { font-size: 20px; margin: 0; }
.status-dialog p:not(.admin-message) { color: var(--admin-muted); margin: 10px 0 0; }
.status-dialog .admin-message { margin-block: 14px; }
.dialog-actions { margin-top: 24px; }
.deletion-dialog { width: min(640px, calc(100vw - 32px)); }
.preview-details {
  display: grid; grid-template-columns: 1fr 1.15fr; gap: 16px; margin: 18px 0; padding: 16px 18px;
  background: #e8f1fc; border-radius: 12px;
}
.preview-details h3 { margin: 0 0 8px; font-size: 15px; }
.preview-details ul { margin: 0; padding-left: 18px; color: #405b77; font-size: 13px; line-height: 1.95; }
.preview-details section + section { border-left: 1px solid var(--admin-line); padding-left: 18px; }
.preview-details section + section ul { padding-left: 0; }
.dependency { justify-content: space-between; gap: 6px; margin-bottom: 5px; }
.confirmation-field label { display: block; margin-bottom: 9px; }
.confirmation-field strong { color: #a42d3a; }
@media (max-width: 850px) {
  .users-table :is(th, td) { padding-inline: 9px; }
  .filter-form { grid-template-columns: minmax(0, 1fr) 140px auto auto; }
  .users-table .username { width: 25%; }
}
@media (max-width: 800px) {
  .users-table, .users-table tbody { display: block; }
  .users-table thead { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
  .users-table tr {
    display: grid; grid-template-columns: minmax(0, 1fr) auto auto; padding-block: 14px;
    gap: 9px 12px; align-items: center; border-top: 1px solid var(--admin-line);
  }
  .users-table tr:last-child { border-bottom: 1px solid var(--admin-line); }
  .users-table tr > :is(th, td) { padding: 0; border: 0; }
  .users-table tbody th.username { width: auto; min-width: 0; }
  .username div > span:last-child { min-width: 0; }
  .users-table .registered { grid-column: 1 / -1; grid-row: 2; white-space: normal; }
  .date-label { display: inline; }
  .users-table .actions-col { grid-column: 1 / -1; }
  .actions { justify-content: flex-start; }
  .pager { gap: 7px; }
}
@media (max-width: 600px) {
  .filter-form { grid-template-columns: minmax(0, 1fr) auto auto; gap: 10px; margin-bottom: 16px; }
  .filter-form .admin-btn { min-width: 0; padding-inline: 14px; }
  .search-field { grid-column: 1 / -1; }
  .preview-details { grid-template-columns: 1fr; }
  .preview-details section + section { border: 0; padding-left: 0; }
  .initial { width: 28px; height: 28px; font-size: 13px; }
}
@media (max-width: 370px) {
  .initial { display: none; }
  .filter-form #user-status { grid-column: 1 / -1; }
  .filter-form { grid-template-columns: 1fr 1fr; }
}
@media (prefers-reduced-transparency: reduce) {
  .status-dialog::backdrop { -webkit-backdrop-filter: none; backdrop-filter: none; }
}
</style>
