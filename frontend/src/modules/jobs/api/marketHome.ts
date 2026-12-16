import { request } from '@/shared/api/http'

export interface MarketJob {
  id: string
  title: string
  company: string
  cities: string[]
  employmentType: string
  categoryId: string
}

export interface MarketCompany {
  name: string
  jobCount: number
  cities: string[]
  exampleTitle: string
}

export interface MarketCategory {
  id: string
  name: string
  jobCount: number
}

export interface MarketHome {
  totalJobs: number
  totalCompanies: number
  cities: string[]
  companies: MarketCompany[]
  jobs: MarketJob[]
  categories: MarketCategory[]
}

export function getMarketHome() {
  return request<MarketHome>('/api/jobs/market-home')
}
