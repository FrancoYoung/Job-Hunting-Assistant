import { request } from '@/shared/api/http'
import type { ModuleStatus } from '@/shared/types/module'
export const getModuleStatus = () => request<ModuleStatus>('/api/ai-tools/status')
