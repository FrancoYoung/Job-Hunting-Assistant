export interface JobTarget { targetId: string; revision: string; title: string; sourceType: "CATALOG" | "JD" | "RECRUITMENT"; coreRequirements: string[]; bonusRequirements: string[] }
export interface JobTargetDetails { target: JobTarget; company: string; responsibilities: string; rawJd: string; sourceUrl: string; retrievedAt: string | null }
