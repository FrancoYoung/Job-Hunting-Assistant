import type { ProfileStatus } from '../api/business'

export function matchingBlocker(signedIn: boolean, profileStatus: ProfileStatus | null, aiConfigured: boolean): string {
  if (!signedIn) return '登录后可保存 JD 和岗位目标。匹配还需要已确认经历和可用的 AI 服务。'
  if (profileStatus === 'NOT_READY') return '个人经历服务尚未接入，暂时无法匹配。你仍可浏览岗位、人工核对 JD 并保存目标。'
  if (profileStatus === 'EMPTY') return '尚无已确认的个人经历，请先在个人经历库补充并确认事实，再进行匹配。'
  if (profileStatus !== 'READY') return '暂时无法确认个人经历是否可用，请刷新功能状态后重试。'
  if (!aiConfigured) return '岗位 AI 服务未配置，暂时无法提取经历证据进行匹配；仍可人工核对 JD 并保存目标。'
  return ''
}

export function recommendationBlocker(signedIn: boolean, profileStatus: ProfileStatus | null): string {
  if (!signedIn) return '登录后可以查看岗位推荐。'
  if (profileStatus !== 'READY' && profileStatus !== 'EMPTY') return '暂时无法确认个人经历是否可用，请刷新功能状态后重试。'
  return ''
}
