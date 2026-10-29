/** D-owned P1 contract draft. Existing ResumeSnapshot and E consumers are unchanged. */
export interface ResumeDocumentV1 {
  readonly schemaVersion: 'resume.v1'
  readonly language: 'zh-CN'
  readonly header: {
    readonly name: string
    readonly headline: string
    readonly contacts: readonly { readonly label: string; readonly value: string; readonly url: string | null }[]
  }
  readonly sections: readonly {
    readonly sectionId: string
    readonly title: string
    readonly entries: readonly {
      readonly entryId: string
      readonly title: string
      readonly subtitle: string | null
      readonly period: string | null
      readonly bullets: readonly {
        readonly text: string
        readonly factIds: readonly string[]
        readonly verification: 'CONFIRMED' | 'MANUAL_UNVERIFIED'
      }[]
    }[]
  }[]
  readonly layout: {
    readonly templateId: 'classic-cn-a4-v1'
    readonly fontSizePt: number
    readonly marginMm: number
    readonly lineHeight: number
    readonly sectionGapPt: number
  }
  readonly photo: {
    readonly assetId: string
    readonly sha256: string
    readonly mediaType: 'image/png'
    readonly widthPx: number
    readonly heightPx: number
  } | null
}

export interface ResumeInputBasisV1 {
  readonly profile: {
    readonly profileId: string
    readonly revision: string
    readonly facts: readonly {
      readonly factId: string
      readonly module: string
      readonly originalText: string
      readonly confirmed: true
    }[]
  }
  readonly target: {
    readonly targetId: string
    readonly revision: string
    readonly title: string
    readonly sourceType: 'JD' | 'CATALOG' | 'RECRUITMENT'
    readonly coreRequirements: readonly string[]
    readonly bonusRequirements: readonly string[]
  }
}

export interface SavedResumeRevisionV1 {
  readonly ownerUserId: string
  readonly resumeId: string
  readonly versionId: string
  readonly revision: string
  readonly document: ResumeDocumentV1
  /** Explicit null supports manual resumes without B/C; all bullets must then be unverified and unreferenced. */
  readonly basis: ResumeInputBasisV1 | null
}

export interface ResumeCandidateV1 {
  readonly taskId: string
  readonly ownerUserId: string
  readonly resumeId: string
  readonly baseVersionId: string
  readonly baseRevision: string
  readonly candidateDocument: ResumeDocumentV1
  readonly basis: ResumeInputBasisV1
  readonly contentSha256: string
  readonly validation: {
    readonly result: 'PASSED' | 'REJECTED' | 'UNAVAILABLE'
    readonly contentSha256: string
    readonly profileSha256: string
    readonly targetSha256: string
    readonly validatorVersion: string
    readonly checkedAt: string
  }
  readonly status: 'READY' | 'BLOCKED' | 'ABANDONED' | 'EXPIRED' | 'CONFIRMED'
  readonly conflicts: readonly string[]
  readonly expiresAt: string
}

export interface ResumeConfirmRequestV1 { readonly taskId: string }
export interface ResumeSaveReceiptV1 {
  readonly taskId: string
  readonly resumeId: string
  readonly versionId: string
  readonly revision: string
  readonly contentSha256: string
  readonly savedAt: string
}

export type ResumeContractErrorV1 = 'INVALID_CONTENT' | 'UNAUTHENTICATED' | 'RESOURCE_NOT_FOUND'
  | 'REVISION_CONFLICT' | 'CANDIDATE_STATE_CONFLICT' | 'CANDIDATE_EXPIRED'
  | 'VALIDATION_BINDING_MISMATCH' | 'FACT_VALIDATION_REJECTED' | 'DEPENDENCY_NOT_READY'
  | 'VALIDATION_UNAVAILABLE' | 'VALIDATION_TIMEOUT'
