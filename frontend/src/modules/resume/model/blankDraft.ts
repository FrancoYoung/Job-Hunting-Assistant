import { ref, shallowRef } from 'vue'
import type { ResumeCreate, ResumeVersion, ResumeView } from '../api/types'
import { defaultDesign, templates } from './templates'

/** This preview has no server identity and must never be sent to save/AI/PDF APIs. */
export function blankResumeVersion(templateId: string): ResumeVersion {
  return {
    id: '', label: '未保存草稿', createdAt: '', taskId: null,
    snapshot: { resumeId: '', versionId: '', revision: '', language: 'zh-CN', targetId: '', targetRevision: '', profileRevision: '', sections: [] },
    contact: { name: '', phone: '', email: '', city: '' },
    design: { ...defaultDesign(), templateId: templates.some(t => t.id === templateId) ? templateId : 'minimal' },
  }
}

/** Freeze the first intent across ambiguous failures so a retry cannot create another row. */
export function deferredResumeCreation(create: (body: ResumeCreate) => Promise<ResumeView>) {
  const pending = shallowRef<ResumeCreate | null>(null), saving = ref(false)
  let generation = 0
  return {
    pending, saving,
    reset() { generation++; pending.value = null; saving.value = false },
    async submit(body?: Omit<ResumeCreate, 'requestId'>): Promise<ResumeView | null> {
      if (saving.value) return null
      if (!pending.value) {
        if (!body?.factIds.length) throw new Error('请先补入一条已确认经历。')
        if (!body.name.trim()) throw new Error('请填写简历名称。')
        pending.value = JSON.parse(JSON.stringify({ ...body, name: body.name.trim(), requestId: crypto.randomUUID() })) as ResumeCreate
      }
      const ticket = generation
      saving.value = true
      try {
        const result = await create(JSON.parse(JSON.stringify(pending.value)) as ResumeCreate)
        if (ticket !== generation) return null
        pending.value = null
        return result
      } catch (error) {
        if (ticket !== generation) return null
        // A definitive rejection made no write; permit correcting the input. Keep all
        // ambiguous/network/server failures, including conflicts, for an exact retry.
        const { status, code } = (error ?? {}) as { status?: number; code?: string }
        if ((status && [400, 401, 403, 404, 422].includes(status)) ||
          (status === 409 && code === 'RESUME_SOURCE_CHANGED')) pending.value = null
        throw error
      } finally { if (ticket === generation) saving.value = false }
    },
  }
}
