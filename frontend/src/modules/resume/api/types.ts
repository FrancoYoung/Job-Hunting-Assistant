export interface ResumeSection { sectionId: string; title: string; content: string; factIds: string[]; kind?: string; organization?: string; startDate?: string; endDate?: string }
export interface ResumeSnapshot { resumeId: string; versionId: string; revision: string; language: "zh-CN" | "en"; targetId: string; targetRevision: string; profileRevision: string; sections: ResumeSection[] }
export interface ResumePhoto { dataUrl: string; widthMm: number; heightMm: number }
export interface ResumeDesign { templateId: string; templateVersion: number; color: string; fontSize: number; lineHeight: number; margin: number; photo?: ResumePhoto | null }
export interface ResumeContact { name: string; phone: string; email: string; city: string }
export interface ResumeVersion { id: string; label: string; createdAt: string; snapshot: ResumeSnapshot; contact: ResumeContact; design: ResumeDesign; taskId: string | null }
export interface ResumeSummary { id: string; name: string; currentVersionId: string; revision: number; updatedAt: string; storageMode: string }
export interface ResumeView { id: string; name: string; currentVersionId: string; revision: number; versions: ResumeVersion[]; storageMode: string }
export interface ResumeCreate {
  name: string; targetId: string; factIds: string[]; language: 'zh-CN' | 'en'
  design: ResumeDesign; requestId: string; contact?: ResumeContact
  expectedProfileRevision?: string; expectedTargetRevision?: string
}
export interface ResumeSave { baseRevision: number; name: string; snapshot: ResumeSnapshot; contact: ResumeContact; design: ResumeDesign }
