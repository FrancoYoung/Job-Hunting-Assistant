export interface Fact { factId: string; module: string; originalText: string; confirmed: boolean }
export interface ProfileSnapshot { profileId: string; revision: string; facts: Fact[] }
