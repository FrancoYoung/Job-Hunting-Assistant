import { computed, readonly, ref, watch, type Ref } from 'vue'
import { ApiError } from '@/shared/api/http'
import { clearAccountAvatar, loadAccountAvatar, uploadAccountAvatar, type AccountAvatar } from './api/client'
import { useAccountSession } from './session'

export function avatarInitial(username: string) { return Array.from(username)[0] ?? '?' }

/** The same private avatar is shared by the header and settings, never by different identities. */
export function createAccountAvatar(session: { epoch: Readonly<Ref<number>>; isAuthenticated: Readonly<Ref<boolean>> },
  api = { load: loadAccountAvatar, upload: uploadAccountAvatar, clear: clearAccountAvatar }) {
  const image = ref<string | null>(null), busy = ref(false), error = ref('')
  let loaded = false, loading: Promise<void> | null = null, serial = 0
  watch(session.epoch, () => { serial++; image.value = null; loaded = false; loading = null; busy.value = false; error.value = '' }, { flush: 'sync' })
  function apply(value: AccountAvatar) {
    if (!value || (value.image !== null && (typeof value.image !== 'string' || !value.image.startsWith('data:image/png;base64,'))))
      throw new Error('头像响应格式无效，请重新加载。')
    image.value = value.image
  }
  async function load(force = false) {
    if (!session.isAuthenticated.value || (!force && loaded)) return
    if (loading) return loading
    const epoch = session.epoch.value, requestSerial = serial
    const task = (async () => {
      try {
        const value = await api.load()
        if (epoch === session.epoch.value && requestSerial === serial) { apply(value); loaded = true; error.value = '' }
      } catch (cause) {
        if (epoch === session.epoch.value && requestSerial === serial) error.value = cause instanceof Error ? cause.message : '头像加载失败，请重试。'
      }
    })().finally(() => { if (loading === task) loading = null })
    loading = task
    return task
  }
  async function change(action: () => Promise<AccountAvatar>) {
    if (busy.value || !session.isAuthenticated.value) return false
    busy.value = true; error.value = ''
    const epoch = session.epoch.value, requestSerial = ++serial
    try {
      const value = await action()
      if (epoch !== session.epoch.value || requestSerial !== serial) throw new ApiError(0, 'SESSION_CHANGED', '登录状态已变化，请重新登录后查看头像。')
      apply(value); loaded = true
      return true
    } catch (cause) {
      if (epoch === session.epoch.value && requestSerial === serial) error.value = cause instanceof Error ? cause.message : '头像保存失败，请重试。'
      return false
    } finally { if (requestSerial === serial) busy.value = false }
  }
  async function upload(file: File) {
    if (!['image/png', 'image/jpeg'].includes(file.type) || !file.size) { error.value = '请选择 PNG 或 JPG 图片。'; return false }
    if (file.size > 2 * 1024 * 1024) { error.value = '头像图片不能超过 2 MB。'; return false }
    return change(() => api.upload(file))
  }
  return { image: readonly(image), busy: readonly(busy), error: readonly(error), hasImage: computed(() => Boolean(image.value)), load, upload, clear: () => change(api.clear) }
}
let shared: ReturnType<typeof createAccountAvatar> | undefined
export function useAccountAvatar() { return shared ??= createAccountAvatar(useAccountSession()) }
