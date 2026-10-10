import type { ResumeSnapshot } from "@/modules/resume"
export interface ChangeProposal { taskId: string; baseVersionId: string; baseRevision: string; candidate: ResumeSnapshot; changes: string[]; conflicts: string[] }
