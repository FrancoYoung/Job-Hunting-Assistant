import { computed, getCurrentScope, onScopeDispose, reactive, readonly, ref, watch } from 'vue'
import { ApiError } from '@/shared/api/http'
import { changeAccountStatus, getAdminUsers } from './api/client'
import type { AccountStatusChange, AdminUser, AdminUsersPage, AdminUsersQuery } from './api/types'
import type { AccessSession } from './routeAccessPolicy'
import { useAccountSession } from './session'

interface AdminUsersClient {
  list: (filters: AdminUsersQuery) => Promise<AdminUsersPage>
  changeStatus: (userId: string, change: AccountStatusChange) => Promise<AdminUser>
}
const defaultClient: AdminUsersClient = { list: getAdminUsers, changeStatus: changeAccountStatus }

function validUserRow(value: unknown): value is AdminUser {
  if (!value || typeof value !== 'object') return false
  const row = value as AdminUser
  return typeof row.userId === 'string' && Boolean(row.userId) && typeof row.username === 'string' &&
    ['STUDENT', 'ADMIN'].includes(row.role) && ['ACTIVE', 'DISABLED', 'DELETING', 'DELETED'].includes(row.status) &&
    typeof row.createdAt === 'string' && Number.isFinite(Date.parse(row.createdAt)) && Number.isSafeInteger(row.rowVersion) && row.rowVersion >= 1
}

function failureMessage(cause: unknown): string {
  if (!(cause instanceof ApiError)) return '请求未完成，请重试。'
  if (cause.code === 'REVISION_CONFLICT') return '账号状态已被其他操作修改。请关闭确认框，刷新列表后重新选择。'
  if (cause.code === 'FORBIDDEN' || cause.status === 403) return '当前账号无权执行此操作。'
  if (cause.status === 501) return '用户管理服务当前不可用，请确认后端持久化存储已启用。'
  return cause.message
}

export function useAdminUsers(session: AccessSession = useAccountSession(), client: AdminUsersClient = defaultClient) {
  const filters = reactive<{ query: string; status: AdminUsersQuery['status']; size: number }>({ query: '', status: '', size: 20 })
  const items = ref<AdminUser[]>([])
  const page = ref(1)
  const total = ref(0)
  const appliedPageSize = ref(20)
  const loading = ref(false)
  const error = ref('')
  const notice = ref('')
  const selected = ref<AdminUser | null>(null)
  const changing = ref(false)
  const actionError = ref('')
  const selectionStale = ref(false)
  const isAdmin = computed(() => session.status.value === 'AUTHENTICATED' && session.user.value?.role === 'ADMIN')
  const pageCount = computed(() => Math.max(1, Math.ceil(total.value / appliedPageSize.value)))
  const targetStatus = computed<'ACTIVE' | 'DISABLED'>(() => selected.value?.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE')
  let loadVersion = 0

  function clearPrivateState(): void {
    loadVersion += 1
    items.value = []
    total.value = 0
    page.value = 1
    selected.value = null
    error.value = ''
    notice.value = ''
    actionError.value = ''
    selectionStale.value = false
    loading.value = false
  }
  const stop = watch([session.epoch, isAdmin], clearPrivateState, { flush: 'sync' })
  if (getCurrentScope()) onScopeDispose(() => { stop(); clearPrivateState() })

  function canModify(row: AdminUser): boolean {
    return isAdmin.value && row.role === 'STUDENT' && row.userId !== session.user.value?.userId &&
      ['ACTIVE', 'DISABLED'].includes(row.status)
  }

  async function load(nextPage = 1): Promise<void> {
    if (!isAdmin.value) { clearPrivateState(); error.value = '只有管理员可以查看用户列表。'; return }
    const query = filters.query.trim()
    if (!/^[A-Za-z0-9_]{0,32}$/.test(query)) { error.value = '查询仅支持最多 32 位英文字母、数字或下划线。'; return }
    if (!Number.isInteger(nextPage) || nextPage < 1 || ![10, 20, 50, 100].includes(filters.size)) {
      error.value = '分页参数无效，请重新选择。'
      return
    }
    const requestVersion = ++loadVersion
    const requestEpoch = session.epoch.value
    const requestedSize = filters.size
    loading.value = true
    error.value = ''
    items.value = []
    total.value = 0
    try {
      const result = await client.list({ query, status: filters.status, page: nextPage, size: requestedSize })
      if (requestVersion !== loadVersion || requestEpoch !== session.epoch.value || !isAdmin.value) return
      if (!result || !Array.isArray(result.items) || !result.items.every(validUserRow) ||
        result.page !== nextPage || result.size !== requestedSize || !Number.isSafeInteger(result.total) || result.total < 0) {
        throw new ApiError(200, 'INVALID_RESPONSE', '用户列表响应不符合约定，请重试。')
      }
      items.value = result.items
      page.value = result.page
      appliedPageSize.value = result.size
      total.value = result.total
      // If another administrator removed the last page, show the preceding valid page.
      if (nextPage > Math.max(1, Math.ceil(result.total / requestedSize))) await load(Math.max(1, Math.ceil(result.total / requestedSize)))
    } catch (cause) {
      if (requestVersion === loadVersion && requestEpoch === session.epoch.value && isAdmin.value) error.value = failureMessage(cause)
    } finally { if (requestVersion === loadVersion) loading.value = false }
  }

  function select(row: AdminUser): boolean {
    if (changing.value || !canModify(row)) return false
    selected.value = { ...row }
    selectionStale.value = false
    actionError.value = ''
    notice.value = ''
    return true
  }

  function cancelSelection(): void {
    if (changing.value) return
    selected.value = null
    actionError.value = ''
    selectionStale.value = false
  }

  async function confirmChange(): Promise<void> {
    const snapshot = selected.value
    if (changing.value || !snapshot || selectionStale.value || !canModify(snapshot)) return
    const nextStatus = targetStatus.value
    const requestEpoch = session.epoch.value
    changing.value = true
    actionError.value = ''
    try {
      const changed = await client.changeStatus(snapshot.userId, { status: nextStatus, expectedVersion: snapshot.rowVersion })
      if (requestEpoch !== session.epoch.value || !isAdmin.value) return
      if (!validUserRow(changed) || changed.userId !== snapshot.userId || changed.status !== nextStatus) {
        throw new ApiError(200, 'INVALID_RESPONSE', '无法确认账号状态修改结果，请刷新列表后核对。')
      }
      items.value = items.value.map((row) => row.userId === changed.userId ? changed : row)
      selected.value = null
      notice.value = nextStatus === 'DISABLED'
        ? `已禁用 ${snapshot.username}，已有登录会话已失效。`
        : `已恢复 ${snapshot.username}，该用户需要重新登录。`
      await load(page.value)
    } catch (cause) {
      if (requestEpoch === session.epoch.value && isAdmin.value) {
        actionError.value = failureMessage(cause)
        if (cause instanceof ApiError && ['REVISION_CONFLICT', 'INVALID_RESPONSE'].includes(cause.code)) selectionStale.value = true
      }
    } finally { changing.value = false }
  }

  return {
    filters, items: readonly(items), page: readonly(page), total: readonly(total), pageCount,
    loading: readonly(loading), error: readonly(error), notice: readonly(notice), selected: readonly(selected),
    changing: readonly(changing), actionError: readonly(actionError), selectionStale: readonly(selectionStale),
    isAdmin, targetStatus, canModify, load, select, cancelSelection, confirmChange,
    dispose: () => { stop(); clearPrivateState() },
  }
}
