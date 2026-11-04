import type { ResumeVersion } from '../api/types'
import { defaultDesign, templates } from './templates'

export const templateCategories = [
  { id: 'all', label: '全部模板', templates: templates.map(item => item.id) },
  { id: 'photo', label: '证件照模板', templates: templates.filter(item => item.id.endsWith('-photo')).map(item => item.id) },
  { id: 'general', label: '通用简历', templates: ['minimal', 'sidebar', 'minimal-photo', 'sidebar-photo'] },
  { id: 'campus', label: '应届生 · 校招', templates: ['minimal', 'campus', 'campus-photo'] },
  { id: 'technical', label: '技术 · 开发', templates: ['technical', 'technical-photo'] },
  { id: 'business', label: '商务 · 运营', templates: ['business', 'business-photo'] },
  { id: 'sidebar', label: '双栏排版', templates: ['sidebar', 'sidebar-photo'] },
  { id: 'english', label: '英文版式', templates: ['english'] },
]

export function catalogTemplates(category: string) {
  const ids = templateCategories.find(item => item.id === category)?.templates ?? templateCategories[0]!.templates
  return templates.filter(item => ids.includes(item.id))
}

/** Fictional display-only examples. Never used as creation facts or saved content. */
export function templatePreview(templateId: string): ResumeVersion {
  const english = templateId === 'english'
  const sections = english ? [
    { kind: 'EDUCATION', title: 'Software Engineering', organization: 'Example University', content: 'Bachelor of Engineering · 2022–2026\nCoursework: Data Structures, Databases, Software Engineering.' },
    { kind: 'PROJECT', title: 'Campus Information Platform', organization: 'Course project · fictional example', content: 'Implemented search and form components using Vue and TypeScript.\nWorked with team members on API integration and interface testing.\nRecorded issues and changes in Git throughout the project.' },
    { kind: 'INTERNSHIP', title: 'Frontend Development Intern', organization: 'Example Technology · fictional example', content: 'Assisted with reusable page components and routine interface checks.\nDocumented reproduction steps and helped verify fixes with the team.' },
    { kind: 'CAMPUS', title: 'Student Technology Club', organization: 'Example University', content: 'Helped organize technical workshops and maintain activity materials.\nCoordinated schedules and shared practical learning notes.' },
    { kind: 'SKILL', title: 'Technical Skills', organization: '', content: 'TypeScript · JavaScript · Vue · HTML · CSS\nGit · SQL · HTTP API integration' },
    { kind: 'LANGUAGE', title: 'Languages', organization: '', content: 'Chinese · English technical reading and documentation' },
  ] : [
    { kind: 'EDUCATION', title: '软件工程 · 本科', organization: '示例大学（虚构）', content: '2022.09—2026.06\n主修课程：数据结构、数据库原理、软件工程、计算机网络。\n通过课程实践，学习项目开发、需求分析与团队协作。' },
    { kind: 'PROJECT', title: '校园信息管理平台', organization: '课程项目（虚构示例）', content: '使用 Vue、TypeScript 完成信息列表、条件筛选和表单页面。\n负责页面组件开发与 HTTP 接口联调，处理加载、空列表及失败状态。\n与小组成员共同核对需求，通过 Git 管理开发记录并整理项目文档。' },
    { kind: 'INTERNSHIP', title: '前端开发实习', organization: '示例科技公司（虚构）', content: '协助维护业务页面，整理可复用组件与基础交互。\n根据测试反馈定位页面问题，记录复现步骤并配合验证修复。\n参与日常需求讨论，按约定完成开发文档。' },
    { kind: 'CAMPUS', title: '技术社团活动组织', organization: '示例大学（虚构）', content: '协助组织技术分享与课程交流活动，整理活动资料。\n负责小组沟通、活动安排与学习笔记维护。' },
    { kind: 'SKILL', title: '技术能力', organization: '', content: 'JavaScript / TypeScript / Vue / HTML / CSS\nGit 版本管理、SQL 基础、HTTP 接口联调与问题排查。' },
    { kind: 'LANGUAGE', title: '语言与表达', organization: '', content: '具备中文文档整理与英文技术资料阅读能力。' },
  ]
  return {
    id: 'template-preview', label: '虚构模板示例', createdAt: '2026-01-01T00:00:00Z', taskId: null,
    contact: { name: english ? 'Alex Chen' : '示例同学', phone: '1XX-XXXX-XXXX', email: 'demo@example.invalid', city: english ? 'Example City' : '示例城市' },
    design: { ...defaultDesign(), templateId },
    snapshot: { resumeId: 'preview-only', versionId: 'preview-only', revision: 'preview-only', profileRevision: '', targetId: '', targetRevision: '', language: english ? 'en' : 'zh-CN',
      sections: sections.map((section, index) => ({ ...section, sectionId: `preview-${index}`, factIds: [] })) },
  }
}
