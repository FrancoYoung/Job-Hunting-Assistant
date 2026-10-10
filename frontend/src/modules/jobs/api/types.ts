export interface JobTarget { targetId: string; revision: string; title: string; sourceType: "CATALOG" | "JD" | "RECRUITMENT"; coreRequirements: string[]; bonusRequirements: string[] }
