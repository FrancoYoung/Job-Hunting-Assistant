import { readonly, ref } from 'vue'
import type { MissingField } from '@/modules/profile'
import type { ResumeSnapshot } from '@/modules/resume'

export type JourneyStep = 1 | 2 | 3 | 4
export const journeySteps = [
  { id: 1 as const, title: '整理经历', detail: '准备真实的简历素材' },
  { id: 2 as const, title: '选择目标岗位', detail: '确定这次申请的机会' },
  { id: 3 as const, title: '生成简历', detail: '选择经历、模板并保存' },
  { id: 4 as const, title: '优化与导出', detail: '核对简历，按需使用 AI' },
]
export interface JourneyState {
  active: boolean; step: JourneyStep; targetId: string; resumeId: string; versionId: string; conversationId: string
  exported: { resumeId: string; versionId: string; targetId: string; revision: string } | null
}
const empty = (): JourneyState => ({ active: false, step: 1, targetId: '', resumeId: '', versionId: '', conversationId: '', exported: null })
const reference = (value: unknown): string => typeof value === 'string' && /^[\w-]{1,128}$/.test(value) ? value : ''
export function readJourney(value: unknown): JourneyState {
  if (!value || typeof value !== 'object') return empty()
  const row = value as Record<string, unknown>, exported = row.exported as Record<string, unknown> | null
  return { active: row.active === true, step: [1, 2, 3, 4].includes(Number(row.step)) ? Number(row.step) as JourneyStep : 1,
    targetId: reference(row.targetId), resumeId: reference(row.resumeId), versionId: reference(row.versionId), conversationId: reference(row.conversationId),
    exported: exported && reference(exported.resumeId) && reference(exported.versionId) && reference(exported.targetId)
      && reference(exported.revision) && exported.resumeId === row.resumeId && exported.versionId === row.versionId && exported.targetId === row.targetId ? {
      resumeId: reference(exported.resumeId), versionId: reference(exported.versionId), targetId: reference(exported.targetId),
      revision: reference(exported.revision),
    } : null }
}
interface JourneyStorage { getItem(key: string): string | null; setItem(key: string, value: string): void }
/** Only opaque references and navigation choices are kept here, never resume/profile content. */
export function createJourneyStore(storage: () => JourneyStorage | null) {
  const state = ref<JourneyState>(empty()), storageError = ref('')
  let owner = '', key = ''
  function reload() {
    state.value = empty(); storageError.value = ''
    try { const raw = key ? storage()?.getItem(key) : null; if (raw) state.value = readJourney(JSON.parse(raw)) }
    catch { storageError.value = '向导进度暂时无法从本机读取，可以继续操作。' }
  }
  function bindOwner(userId: string | null) {
    const next = userId ? `user-${encodeURIComponent(userId)}` : 'guest'
    if (owner === next) return
    const continueGuest = owner === 'guest' && state.value.active && !!userId
    owner = next; key = `jobassistant.journey.v1.${next}`; reload()
    if (continueGuest) update({ active: true })
  }
  function update(patch: Partial<JourneyState>) {
    state.value = readJourney({ ...state.value, ...patch }); storageError.value = ''
    try {
      const destination = storage()
      if (!destination || !key) throw new Error('Storage unavailable')
      destination.setItem(key, JSON.stringify(state.value))
    } catch { storageError.value = '进度暂未保存到本机；当前页面仍可继续，请勿清除浏览器数据。' }
  }
  function step(value: JourneyStep) { update({ step: value }) }
  function target(id: string) {
    if (!state.value.active || !owner.startsWith('user-') || !reference(id)) return
    update({ targetId: id, ...(id !== state.value.targetId ? { conversationId: '', exported: null } : {}) })
  }
  function resume(id: string, versionId: string, targetId = '', revision = '') {
    if (!state.value.active || !owner.startsWith('user-') || !reference(id) || !reference(versionId)) return
    const changed = id !== state.value.resumeId || versionId !== state.value.versionId ||
      (!!revision && (revision !== state.value.exported?.revision || targetId !== state.value.exported?.targetId))
    update({ resumeId: id, versionId,
      ...(!state.value.targetId && reference(targetId) ? { targetId } : {}),
      ...(id !== state.value.resumeId ? { conversationId: '' } : {}), ...(changed ? { exported: null } : {}) })
  }
  function conversation(id: string, resumeId: string, versionId: string, targetId = '') {
    if (![id, resumeId, versionId].every(reference) || !state.value.active || !owner.startsWith('user-')) return
    // Opening history in the AI workspace is not a change of the selected job or résumé.
    const current = state.value
    if (current.targetId && current.targetId !== targetId) return
    if (current.resumeId && current.resumeId !== resumeId) return
    if (current.versionId && current.versionId !== versionId) return
    if (!current.resumeId || !current.versionId) resume(resumeId, versionId, targetId)
    update({ conversationId: id })
  }
  function exported(resumeId: string, versionId: string, targetId: string, revision: string) {
    const current = state.value
    if (!current.active || !owner.startsWith('user-') || ![resumeId, versionId, targetId, revision].every(reference)) return
    if (resumeId !== current.resumeId || targetId !== current.targetId || versionId !== current.versionId) return
    update({ step: 4, exported: { resumeId, versionId, targetId, revision } })
  }
  return { state: readonly(state), storageError: readonly(storageError), bindOwner, reload, step, target, resume, conversation, exported,
    start: (value: JourneyStep = state.value.step) => update({ active: true, step: value }),
    stop: () => update({ active: false }), reset: () => update({ ...empty(), active: true }) }
}
const journey = createJourneyStore(() => typeof window === 'undefined' ? null : window.localStorage)
export const useJobJourney = () => journey

type ConversationBase = Pick<ResumeSnapshot, 'resumeId' | 'versionId' | 'revision' | 'targetId' | 'targetRevision'>
export function matchesJourneyConversation(base: ConversationBase | undefined, current: ConversationBase | undefined, targetId: string) {
  return !!base && !!current && !!targetId && base.resumeId === current.resumeId &&
    base.versionId === current.versionId && base.revision === current.revision &&
    base.targetId === targetId && current.targetId === targetId && base.targetRevision === current.targetRevision
}

export function journeyProgress(input: { completeness: { complete: boolean; missing: readonly MissingField[] } | null; targetId: string; loadedTargetId: string;
  resumeId: string; versionId: string; resumeRevision: string; resumeTargetId: string; sections: number; exported: JourneyState['exported'] }) {
  const profile = input.completeness?.complete === true && input.completeness.missing.length === 0
  const target = !!input.targetId && input.targetId === input.loadedTargetId
  const resume = target && !!input.resumeId && !!input.versionId && input.sections > 0 && input.resumeTargetId === input.targetId
  const exported = resume && !!input.resumeRevision && input.exported?.revision === input.resumeRevision &&
    input.exported.resumeId === input.resumeId && input.exported.versionId === input.versionId && input.exported.targetId === input.targetId
  return [profile, target, resume, exported] as const
}
