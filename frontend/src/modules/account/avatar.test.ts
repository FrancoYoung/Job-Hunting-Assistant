import { ref } from 'vue'
import { describe, expect, it, vi } from 'vitest'
import { avatarInitial, createAccountAvatar } from './avatar'

const png = 'data:image/png;base64,dGVzdA=='
function setup() {
  const session = { epoch: ref(1), isAuthenticated: ref(true) }
  const api = { load: vi.fn(async () => ({ image: null as string | null })), upload: vi.fn(async (_file: File) => ({ image: png as string | null })), clear: vi.fn(async () => ({ image: null as string | null })) }
  return { session, api, avatar: createAccountAvatar(session, api) }
}
describe('account avatars', () => {
  it('uses the first Unicode character of the username for the default avatar', () => {
    expect(avatarInitial('e_mysql')).toBe('e'); expect(avatarInitial('张同学')).toBe('张'); expect(avatarInitial('😀test')).toBe('😀')
  })
  it('shares a single load and applies saved uploads and reset to both views', async () => {
    const { avatar, api } = setup()
    await Promise.all([avatar.load(), avatar.load()]); expect(api.load).toHaveBeenCalledTimes(1)
    expect(avatar.image.value).toBeNull()
    expect(await avatar.upload(new File(['fixture'], 'avatar.png', { type: 'image/png' }))).toBe(true)
    expect(avatar.image.value).toBe(png)
    await avatar.clear(); expect(avatar.image.value).toBeNull()
  })
  it('rejects unsupported and oversized uploads before making a request', async () => {
    const { avatar, api } = setup()
    await avatar.upload(new File(['<svg/>'], 'avatar.svg', { type: 'image/svg+xml' }))
    await avatar.upload(new File([new Uint8Array(2 * 1024 * 1024 + 1)], 'avatar.png', { type: 'image/png' }))
    expect(api.upload).not.toHaveBeenCalled(); expect(avatar.error.value).toContain('2 MB')
  })
  it('clears the previous avatar immediately on identity changes and ignores a late response', async () => {
    const { avatar, api, session } = setup()
    await avatar.upload(new File(['fixture'], 'avatar.png', { type: 'image/png' }))
    let finish!: (value: { image: string }) => void
    api.load.mockImplementation(() => new Promise(resolve => { finish = resolve }))
    const pending = avatar.load(true)
    session.epoch.value++
    expect(avatar.image.value).toBeNull()
    finish({ image: png }); await pending
    expect(avatar.image.value).toBeNull()
  })
  it('a slow earlier read cannot overwrite a later saved avatar', async () => {
    const { avatar, api } = setup()
    let finish!: (value: { image: null }) => void
    api.load.mockImplementation(() => new Promise(resolve => { finish = resolve }))
    const pending = avatar.load()
    await avatar.upload(new File(['fixture'], 'avatar.png', { type: 'image/png' }))
    finish({ image: null }); await pending
    expect(avatar.image.value).toBe(png)
  })
  it('failed writes preserve the saved avatar without claiming success', async () => {
    const { avatar, api } = setup()
    await avatar.upload(new File(['fixture'], 'avatar.png', { type: 'image/png' }))
    api.clear.mockRejectedValue(new Error('保存失败'))
    expect(await avatar.clear()).toBe(false); expect(avatar.image.value).toBe(png); expect(avatar.error.value).toBe('保存失败')
  })
})
