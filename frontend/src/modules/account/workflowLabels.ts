export const cleanupModuleLabels: Record<string, string> = { account: '账号及流程引用', profile: '经历与上传资料', jobs: '私有岗位目标', resume: '简历与导出', aitools: 'AI 对话与照片' }
export const impactLabels: Record<string, string> = {
  JOB_APPLICATIONS: '投递记录与面试日程',
  ACCOUNT_CREDENTIALS: '账号身份与登录凭据', GUEST_AND_FLOW_REFERENCES: '游客绑定和求职流程引用',
  PROFILE_DATA_AND_UPLOADS: '经历档案、上传文件及解析资料', PRIVATE_JOB_TARGETS: '个人保存的岗位目标',
  RESUMES_VERSIONS_EXPORTS: '简历、历史版本和导出文件', AI_CHATS_AND_PHOTOS: 'AI 对话、照片及生成产物',
}
export const deletionStateLabels: Record<string, string> = { PENDING: '已受理，等待处理', PREPARING: '停止并隔离业务任务', CLEANING: '清理各模块数据',
  FINALIZING: '清理账号和流程引用', RETRY_REQUIRED: '部分处理失败，待重试', BLOCKED_DEPENDENCY: '等待清理服务接入', COMPLETED: '删除已完成' }
export const stepStateLabels: Record<string, string> = { PENDING: '等待处理', RUNNING: '处理中', IN_PROGRESS: '尚在处理', COMPLETED: '已完成', RETRY_REQUIRED: '失败，待重试', BLOCKED_DEPENDENCY: '服务尚未就绪' }
export const intentStateLabels: Record<string, string> = { WAITING_LOGIN: '等待登录后认领', WAITING_PROFILE: '等待经历资料接续', WAITING_TARGET: '等待目标岗位接续', READY: '可以继续进入工作台', EXPIRED: '入口已过期' }
export const transferStateLabels: Record<string, string> = { PENDING: '等待检查', CHECKING: '正在检查资料', NEEDS_RESOLUTION: '需要核对已有资料差异', READY: '资料预检通过，等待确认接续',
  RUNNING: '正在接续资料', COMPLETED: '资料接续已完成', RETRY_REQUIRED: '接续失败，可重试', BLOCKED_DEPENDENCY: '经历服务尚未就绪', CANCELLED: '资料接续已取消' }
export const targetStateLabels: Record<string, string> = { PENDING: '等待校验岗位', RUNNING: '正在校验岗位', READY: '岗位已就绪', NEEDS_TARGET_SELECTION: '需要重新选择岗位',
  RETRY_REQUIRED: '岗位接续失败，可重试', BLOCKED_DEPENDENCY: '岗位服务尚未就绪', CANCELLED: '岗位接续已取消' }
