import { ref } from 'vue'
import { describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/shared/api/http'
import { useAdminUsers } from './adminUsers'
import type { AdminUser, AdminUsersPage, CurrentUser, SessionStatus } from './api/types'

const studentRow: AdminUser = { userId: 'student-demo', username: 'student_1', role: 'STUDENT', status: 'ACTIVE', createdAt: '2026-10-01T10:00:00Z', rowVersion: 3 }
function page(items: AdminUser[] = [studentRow]): AdminUsersPage { return { items, page: 1, size: 20, total: items.length } }
function setup() {
  const status = ref<SessionStatus>('AUTHENTICATED')
  const user = ref<CurrentUser | null>({ userId: 'admin-demo', username: 'admin_1', role: 'ADMIN' })
  const epoch = ref(1)
  const client = { list: vi.fn().mockResolvedValue(page()), changeStatus: vi.fn() }
  const state = useAdminUsers({ status, user, epoch, initialize: async () => {}, ensureGuest: async () => {} }, client)
  return { state, status, user, epoch, client }
}

describe('admin user state', () => {
  it('requests one-based pagination with the chosen search and status filter', async () => {
    const { state, client } = setup()
    try {
      state.filters.query = ' Student_ '
      state.filters.status = 'DISABLED'
      state.filters.size = 50
      client.list.mockResolvedValue({ items: [], page: 2, size: 50, total: 80 })
      await state.load(2)
      expect(client.list).toHaveBeenCalledWith({ query: 'Student_', status: 'DISABLED', page: 2, size: 50 })
      expect(state.page.value).toBe(2)
      expect(state.total.value).toBe(80)
    } finally { state.dispose() }
  })

  it('does not query as a student or offer actions on admin, self, or deleting accounts', async () => {
    const { state, status, client } = setup()
    try {
      expect(state.canModify({ ...studentRow, role: 'ADMIN' })).toBe(false)
      expect(state.canModify({ ...studentRow, userId: 'admin-demo' })).toBe(false)
      expect(state.canModify({ ...studentRow, status: 'DELETING' })).toBe(false)
      status.value = 'ANONYMOUS'
      await state.load()
      expect(client.list).not.toHaveBeenCalled()
      expect(state.items.value).toEqual([])
      expect(state.error.value).toContain('只有管理员')
    } finally { state.dispose() }
  })

  it('keeps a failed status mutation unchanged and does not automatically retry a conflict', async () => {
    const { state, client } = setup()
    try {
      await state.load()
      state.select(studentRow)
      client.changeStatus.mockRejectedValue(new ApiError(409, 'REVISION_CONFLICT', 'Conflict'))
      await state.confirmChange()
      expect(state.items.value[0].status).toBe('ACTIVE')
      expect(state.notice.value).toBe('')
      expect(state.selectionStale.value).toBe(true)
      expect(state.actionError.value).toContain('刷新列表')
      await state.confirmChange()
      expect(client.changeStatus).toHaveBeenCalledTimes(1)
    } finally { state.dispose() }
  })

  it('uses the selected row version and updates only after a confirmed server result', async () => {
    const { state, client } = setup()
    let finishChange!: (row: AdminUser) => void
    try {
      await state.load()
      state.select(studentRow)
      client.changeStatus.mockImplementation(() => new Promise<AdminUser>((resolve) => { finishChange = resolve }))
      const operation = state.confirmChange()
      expect(state.items.value[0].status).toBe('ACTIVE')
      expect(state.changing.value).toBe(true)
      expect(client.changeStatus).toHaveBeenCalledWith('student-demo', { status: 'DISABLED', expectedVersion: 3 })
      const disabled = { ...studentRow, status: 'DISABLED' as const, rowVersion: 4 }
      client.list.mockResolvedValue(page([disabled]))
      finishChange(disabled)
      await operation
      expect(state.items.value[0].status).toBe('DISABLED')
      expect(state.notice.value).toContain('已有登录会话已失效')
      expect(state.selected.value).toBeNull()
    } finally { state.dispose() }
  })

  it('discards admin rows and ignores a pending list after the account changes', async () => {
    const { state, client, epoch, user } = setup()
    let finishList!: (result: AdminUsersPage) => void
    try {
      await state.load()
      client.list.mockImplementation(() => new Promise<AdminUsersPage>((resolve) => { finishList = resolve }))
      const pending = state.load()
      epoch.value += 1
      user.value = { userId: 'student-demo', username: 'student_1', role: 'STUDENT' }
      expect(state.items.value).toEqual([])
      finishList(page())
      await pending
      expect(state.items.value).toEqual([])
      expect(state.total.value).toBe(0)
    } finally { state.dispose() }
  })

  it('ignores older search results that arrive after a newer query', async () => {
    const { state, client } = setup()
    let finishFirst!: (result: AdminUsersPage) => void
    try {
      client.list.mockImplementationOnce(() => new Promise<AdminUsersPage>((resolve) => { finishFirst = resolve }))
      const first = state.load()
      const other = { ...studentRow, userId: 'student-2', username: 'student_2' }
      client.list.mockResolvedValueOnce(page([other]))
      state.filters.query = 'student_2'
      await state.load()
      finishFirst(page())
      await first
      expect(state.items.value[0].userId).toBe('student-2')
    } finally { state.dispose() }
  })

  it('reports forbidden reads without treating them as a login or successful empty list', async () => {
    const { state, client } = setup()
    try {
      client.list.mockRejectedValue(new ApiError(403, 'FORBIDDEN', 'Forbidden'))
      await state.load()
      expect(state.error.value).toContain('无权')
      expect(state.items.value).toEqual([])
      expect(state.notice.value).toBe('')
    } finally { state.dispose() }
  })
})
