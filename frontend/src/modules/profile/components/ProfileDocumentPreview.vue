<script setup lang="ts">
import type { ProfileDocument } from '../api/types'
import { moduleLabels } from '../domain/profile'
defineProps<{ document: ProfileDocument; label?: string }>()
const masteryLabels = { MASTERED: '确认掌握', NOT_MASTERED: '明确不会', UNSPECIFIED: '尚未说明' } as const
const sourceLabels = { MANUAL: '手工填写', TEXT_IMPORT: '文字导入', PDF_IMPORT: 'PDF 导入' } as const
function shown(value: string | null) { return value?.trim() ? value : '未填写' }
</script>
<template>
  <section class="document-preview" :aria-label="label || '资料详情'">
    <p class="revision">档案修订 {{ document.revision }}</p>
    <section>
      <h3>基本信息与联系方式 <span class="confirmation">{{ document.basics.confirmed ? '已核对' : '待核对' }}</span></h3>
      <dl><dt>姓名</dt><dd>{{ shown(document.basics.name) }}</dd><dt>联系电话</dt><dd>{{ shown(document.basics.phone) }}</dd><dt>邮箱</dt><dd>{{ shown(document.basics.email) }}</dd><dt>所在城市</dt><dd>{{ shown(document.basics.city) }}</dd></dl>
    </section>
    <section>
      <h3>经历条目 · {{ document.experiences.length }} 条</h3>
      <p v-if="!document.experiences.length" class="empty">暂无经历条目。</p>
      <article v-for="entry in document.experiences" :key="entry.factId" class="experience-preview">
        <h4>{{ entry.module === 'CUSTOM' ? entry.customModule : moduleLabels[entry.module] }} · {{ entry.title }} <span class="confirmation">{{ entry.confirmed ? '已确认' : '待核对' }}</span></h4>
        <dl><dt>学校或组织</dt><dd>{{ shown(entry.organization) }}</dd><dt>开始月份</dt><dd>{{ shown(entry.startDate) }}</dd><dt>结束月份</dt><dd>{{ shown(entry.endDate) }}</dd><template v-if="entry.module === 'SKILL'"><dt>掌握状态</dt><dd>{{ masteryLabels[entry.mastery] }}</dd></template><dt>资料来源</dt><dd>{{ sourceLabels[entry.source.origin] }}</dd></dl>
        <h5>事实描述</h5><pre v-if="entry.originalText.trim()">{{ entry.originalText }}</pre><p v-else class="empty">未填写事实描述。</p>
        <details v-if="entry.source.excerpt.trim()"><summary>查看导入原文</summary><pre>{{ entry.source.excerpt }}</pre></details>
      </article>
    </section>
    <section>
      <h3>求职偏好 <span class="confirmation">{{ document.preferences.confirmed ? '已核对' : '待核对' }}</span></h3>
      <dl><dt>求职方向</dt><dd>{{ document.preferences.directions.length ? document.preferences.directions.join('、') : '未填写' }}</dd><dt>意向城市</dt><dd>{{ document.preferences.cities.length ? document.preferences.cities.join('、') : '未填写' }}</dd><dt>求职类型</dt><dd>{{ document.preferences.jobType === 'INTERNSHIP' ? '实习' : document.preferences.jobType === 'CAMPUS' ? '校招' : '未选择' }}</dd><dt>到岗日期</dt><dd>{{ shown(document.preferences.availableFrom) }}</dd><dt>实习时长</dt><dd>{{ document.preferences.internshipMonths === null ? '未填写' : `${document.preferences.internshipMonths} 个月` }}</dd></dl>
    </section>
  </section>
</template>
<style scoped>
.document-preview { margin-top: 16px; font-size: 14px; }
.document-preview section + section { border-top: 1px solid #dce6e8; margin-top: 22px; padding-top: 8px; }
.revision, .empty { color: #596f77; }
h3 { font-size: 16px; line-height: 1.6; }
h4 { font-size: 15px; line-height: 1.6; margin: 0 0 14px; }
h5 { font-size: 14px; margin: 16px 0 8px; }
.confirmation { display: inline-block; font-size: 12px; font-weight: 400; color: #365b5c; margin-left: 8px; }
dl { display: grid; grid-template-columns: minmax(80px, 110px) minmax(0, 1fr); gap: 10px 14px; }
dt { color: #596f77; }
dd { margin: 0; overflow-wrap: anywhere; }
.experience-preview { padding: 16px; margin: 14px 0; border: 1px solid #dce6e8; border-radius: 8px; }
summary { cursor: pointer; line-height: 1.8; }
</style>
