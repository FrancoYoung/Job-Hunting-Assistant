import type { Experience, ExperienceModule, ProfileCheck, ProfileDocument } from '../api/types'

export const moduleLabels: Record<ExperienceModule, string> = {
  EDUCATION: '教育经历',
  SKILL: '技能',
  PROJECT: '项目经历',
  INTERNSHIP: '实习经历',
  RESEARCH: '科研经历',
  COMPETITION: '竞赛经历',
  CAMPUS: '校园经历',
  HONOR: '荣誉',
  CERTIFICATE: '证书',
  LANGUAGE: '语言能力',
  SELF_EVALUATION: '自我评价',
  CUSTOM: '自定义模块',
}
export function emptyProfile(): ProfileDocument {
  return {
    profileId: crypto.randomUUID(),
    revision: 0,
    basics: { name: '', phone: '', email: '', city: '', confirmed: false },
    experiences: [],
    preferences: {
      directions: [],
      cities: [],
      jobType: null,
      availableFrom: null,
      internshipMonths: null,
      confirmed: false,
    },
    migrationKeys: [],
  }
}
export function newExperience(module: ExperienceModule): Experience {
  return {
    factId: crypto.randomUUID(),
    module,
    customModule: '',
    title: '',
    organization: '',
    startDate: '',
    endDate: '',
    originalText: '',
    confirmed: false,
    mastery: 'UNSPECIFIED',
    source: { origin: 'MANUAL', excerpt: '' },
  }
}
export function checkProfile(doc: ProfileDocument): ProfileCheck {
  const missing: ProfileCheck['missing'] = []
  if (!doc.basics.confirmed || !doc.basics.name.trim())
    missing.push({ field: 'basics', message: '填写并确认姓名' })
  if (!doc.basics.confirmed || (!doc.basics.phone.trim() && !doc.basics.email.trim()))
    missing.push({ field: 'contact', message: '填写并确认至少一种联系方式' })
  if (!doc.experiences.some((e) => e.confirmed && e.module === 'EDUCATION'))
    missing.push({ field: 'education', message: '添加并确认教育经历' })
  if (!doc.preferences.confirmed || doc.preferences.directions.length === 0)
    missing.push({ field: 'preferences', message: '填写并确认至少一个求职方向' })
  if (
    !doc.experiences.some(
      (e) =>
        e.confirmed &&
        ['PROJECT', 'INTERNSHIP', 'RESEARCH', 'COMPETITION', 'CAMPUS', 'CUSTOM'].includes(e.module) &&
        e.originalText.trim(),
    )
  )
    missing.push({ field: 'experience', message: '添加并确认一项展示经历，课程项目也可以' })
  return { complete: missing.length === 0, missing }
}

function record(value: unknown): value is Record<string, unknown> {
  return !!value && typeof value === 'object' && !Array.isArray(value)
}
function str(value: unknown, max: number): value is string {
  return typeof value === 'string' && value.length <= max
}
function strings(value: unknown, max: number): value is string[] {
  return (
    Array.isArray(value) && value.length <= max && value.every((v) => str(v, 100) && v.trim().length > 0)
  )
}

/** Validate storage and server values before exposing them to editable forms. */
export function validateProfile(value: unknown): asserts value is ProfileDocument {
  const fail = () => {
    throw new Error('资料格式无效，请检查字段长度、日期和必填标题。')
  }
  if (
    !record(value) ||
    !str(value.profileId, 100) ||
    !value.profileId.trim() ||
    !Number.isSafeInteger(value.revision) ||
    (value.revision as number) < 0
  )
    fail()
  const doc = value as unknown as ProfileDocument
  if (
    !record(doc.basics) ||
    !str(doc.basics.name, 100) ||
    !str(doc.basics.phone, 100) ||
    !str(doc.basics.email, 200) ||
    !str(doc.basics.city, 100) ||
    typeof doc.basics.confirmed !== 'boolean'
  )
    fail()
  if (doc.basics.email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(doc.basics.email))
    throw new Error('邮箱格式无效。')
  if (!Array.isArray(doc.experiences) || doc.experiences.length > 200) fail()
  const ids = new Set<string>()
  const month = /^(?:\d{4}-(?:0[1-9]|1[0-2]))?$/
  for (const e of doc.experiences) {
    if (
      !record(e) ||
      !str(e.factId, 100) ||
      !e.factId.trim() ||
      ids.has(e.factId) ||
      !Object.hasOwn(moduleLabels, e.module) ||
      !str(e.customModule, 100) ||
      !str(e.title, 200) ||
      !e.title.trim() ||
      !str(e.organization, 200) ||
      !str(e.startDate, 7) ||
      !str(e.endDate, 7) ||
      !month.test(e.startDate) ||
      !month.test(e.endDate) ||
      !str(e.originalText, 10000) ||
      typeof e.confirmed !== 'boolean' ||
      !['MASTERED', 'NOT_MASTERED', 'UNSPECIFIED'].includes(e.mastery) ||
      !record(e.source) ||
      !['MANUAL', 'TEXT_IMPORT', 'PDF_IMPORT'].includes(e.source.origin) ||
      !str(e.source.excerpt, 10000) ||
      (e.source.importId != null && !str(e.source.importId, 100))
    )
      fail()
    if (e.module === 'CUSTOM' && !e.customModule.trim()) throw new Error('请填写自定义模块名称。')
    if (e.startDate && e.endDate && e.startDate > e.endDate) throw new Error('结束时间不能早于开始时间。')
    ids.add(e.factId)
  }
  const p = doc.preferences
  if (
    !record(p) ||
    !strings(p.directions, 20) ||
    !strings(p.cities, 20) ||
    ![null, 'INTERNSHIP', 'CAMPUS'].includes(p.jobType) ||
    typeof p.confirmed !== 'boolean'
  )
    fail()
  if (
    p.availableFrom !== null &&
    (!str(p.availableFrom, 10) ||
      !/^\d{4}-\d{2}-\d{2}$/.test(p.availableFrom) ||
      !Number.isFinite(Date.parse(p.availableFrom)) ||
      new Date(p.availableFrom).toISOString().slice(0, 10) !== p.availableFrom)
  )
    throw new Error('到岗日期无效。')
  if (
    p.internshipMonths !== null &&
    (!Number.isInteger(p.internshipMonths) || p.internshipMonths < 1 || p.internshipMonths > 36)
  )
    throw new Error('实习时长应为 1 至 36 的整数。')
  if (
    !Array.isArray(doc.migrationKeys) ||
    doc.migrationKeys.length > 100 ||
    !doc.migrationKeys.every((v) => str(v, 100))
  )
    fail()
}
