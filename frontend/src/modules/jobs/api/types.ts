export interface JobTarget { targetId: string; revision: string; title: string; sourceType: "CATALOG" | "JD" | "RECRUITMENT"; coreRequirements: string[]; bonusRequirements: string[] }
export interface JobTargetDetails { target: JobTarget; company: string; responsibilities: string; rawJd: string; sourceUrl: string; retrievedAt: string | null }
export interface MaterialRequirement { label: string; group: 'CORE' | 'BONUS'; weight: number; factIds: string[] }
export interface MaterialEvidence {
  targetId: string; targetRevision: string; profileRevision: string
  requirements: MaterialRequirement[]
}
