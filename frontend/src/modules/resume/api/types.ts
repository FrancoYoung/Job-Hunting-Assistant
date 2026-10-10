export interface ResumeSection { sectionId: string; title: string; content: string; factIds: string[] }
export interface ResumeSnapshot { resumeId: string; versionId: string; revision: string; language: "zh-CN" | "en"; targetId: string; targetRevision: string; profileRevision: string; sections: ResumeSection[] }
