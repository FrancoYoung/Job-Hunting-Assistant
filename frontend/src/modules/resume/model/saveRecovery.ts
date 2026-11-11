import type { ResumeSave, ResumeVersion, ResumeView } from '../api/types'

/** Compare user content, excluding server-generated revisions and version timestamps. */
export function resumeContent(name: string, version: Pick<ResumeVersion, 'snapshot' | 'contact' | 'design'>) {
  const s = version.snapshot, d = version.design
  return JSON.stringify({ name: name.trim(), language: s.language, targetId: s.targetId, profileRevision: s.profileRevision,
    sections: s.sections.map(row => ({ sectionId: row.sectionId, title: row.title, content: row.content, factIds: row.factIds,
      kind: row.kind ?? '', organization: row.organization ?? '', startDate: row.startDate ?? '', endDate: row.endDate ?? '' })),
    contact: { name: version.contact.name, phone: version.contact.phone, email: version.contact.email, city: version.contact.city },
    design: { templateId: d.templateId, templateVersion: d.templateVersion, color: d.color, fontSize: d.fontSize, lineHeight: d.lineHeight, margin: d.margin, photo: d.photo ?? null } })
}

/** A lost PUT response is reconciled by reading; never retry over a newer server revision. */
export async function saveWithRecovery(id: string, body: ResumeSave,
  save: (id: string, body: ResumeSave) => Promise<ResumeView>, read: (id: string) => Promise<ResumeView>) {
  try { return await save(id, body) }
  catch (error) {
    const status = (error as { status?: number } | null)?.status
    if (status && status !== 409 && status < 500) throw error
    try {
      const remote = await read(id), version = remote.versions.find(v => v.id === remote.currentVersionId)
      if (remote.id === id && remote.revision > body.baseRevision && version?.id === body.snapshot.versionId && resumeContent(remote.name, version) === resumeContent(body.name, body)) return remote
    } catch { /* Preserve the original failure and local edits. */ }
    throw error
  }
}
