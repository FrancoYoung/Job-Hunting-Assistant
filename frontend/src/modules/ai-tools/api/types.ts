import type { ResumeSnapshot } from "@/modules/resume"
export interface ChangeProposal { taskId: string; baseVersionId: string; baseRevision: string; candidate: ResumeSnapshot | null; changes: string[]; conflicts: string[] }
