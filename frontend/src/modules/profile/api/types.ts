export interface Fact { factId: string; module: string; originalText: string; confirmed: boolean }
export interface ProfileSnapshot { profileId: string; revision: string; facts: Fact[] }

export type ExperienceModule = 'EDUCATION' | 'SKILL' | 'PROJECT' | 'INTERNSHIP' | 'RESEARCH' | 'COMPETITION' | 'CAMPUS' | 'HONOR' | 'CERTIFICATE' | 'LANGUAGE' | 'SELF_EVALUATION' | 'CUSTOM'
export type Mastery = 'MASTERED' | 'NOT_MASTERED' | 'UNSPECIFIED'
export interface Basics { name: string; phone: string; email: string; city: string; confirmed: boolean }
export interface Experience {
  factId: string; module: ExperienceModule; customModule: string; title: string; organization: string
  startDate: string; endDate: string; originalText: string; confirmed: boolean; mastery: Mastery
  source: { origin: 'MANUAL' | 'TEXT_IMPORT' | 'PDF_IMPORT'; excerpt: string; importId?: string | null }
}
export interface Preferences {
  directions: string[]; cities: string[]; jobType: 'INTERNSHIP' | 'CAMPUS' | null
  availableFrom: string | null; internshipMonths: number | null; confirmed: boolean
}
export interface ProfileDocument {
  profileId: string; revision: number; basics: Basics; experiences: Experience[]
  preferences: Preferences; migrationKeys: string[]
}
export interface MissingField { field: 'basics' | 'contact' | 'education' | 'preferences' | 'experience'; message: string }
export interface ProfileCheck { complete: boolean; missing: MissingField[] }
export interface ImportPreview {
  basics: Basics; experiences: Experience[]; warnings: string[]
  unassigned?: { startLine: number; endLine: number; text: string }[]
  method?: 'RULES' | 'AI' | 'RULES_FALLBACK'
}
export interface PdfOriginal { importId: string; fileName: string; size: number; pageCount: number; createdAt: string }
export interface PdfImportResult { original: PdfOriginal; text: string; preview: ImportPreview; partial: boolean; warnings: string[] }
export interface ConfirmedProfile { profileId: string; revision: string; basics: Basics; experiences: Experience[]; preferences: Preferences; completeness: ProfileCheck }
export interface MigrationPreview { account: ProfileDocument; guest: ProfileDocument; conflict: boolean }
export interface MigrationRequest {
  idempotencyKey: string; expectedRevision: number; strategy: 'MERGE' | 'REPLACE'; draft: ProfileDocument
}
export interface ServerDraftReference { draftId: string; revision: string }
export interface ContinuationReview {
  transferId: string; inspectionId: string | null; expiresAt: string | null
  guest: ProfileDocument; account: ProfileDocument; completed: boolean; result: ProfileDocument | null
  origin?: 'PROFILE' | 'ACCOUNT'
}
export type ContinuationStrategy = 'MERGE' | 'REPLACE'
export interface ProfileLoginReceipt { receipt: string; expiresAt: string }
export interface ProfileContinuationTask {
  transferId: string; inspectionId: string | null; expiresAt: string | null; completed: boolean; origin: 'PROFILE' | 'ACCOUNT'
}
