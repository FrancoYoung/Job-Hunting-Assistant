<script setup lang="ts">
import { RouterLink } from 'vue-router'
import type { Posting, Resource } from '../api/business'
import { postingDate } from '../model/recruitmentCatalog'
defineProps<{ item: Resource<Posting>; category?: string; returnTo?: string; score?: number | null }>()
</script>
<template>
  <RouterLink class="recruitment-card" :to="{ name: 'JobDetailPage', params: { id: item.id }, query: returnTo ? { returnTo } : {} }" :aria-label="`${item.value.title}，${item.value.company || '公司未说明'}，查看详情`">
    <div class="position-summary"><h2>{{ item.value.title }}</h2><p v-if="score !== undefined" class="match-score">{{ score === null ? '暂无可计算的匹配分数' : `能力匹配 ${score.toFixed(1)} 分` }}</p>
      <div class="position-tags"><span v-if="item.value.conditions.city">{{ item.value.conditions.city }}</span><span v-if="item.value.conditions.education">{{ item.value.conditions.education }}</span><span v-if="item.value.conditions.grade">{{ item.value.conditions.grade }}</span><span v-if="item.value.sourceEvidence?.employmentType">{{ item.value.sourceEvidence.employmentType }}</span><span v-for="requirement in item.value.requirements.slice(0, 2)" :key="requirement.id">{{ requirement.label }}</span></div>
    </div>
    <div class="company-summary"><strong>{{ item.value.company || '公司未说明' }}</strong><p v-if="category">{{ category }}</p><small>更新于 {{ postingDate(item.updatedAt) }}</small></div>
  </RouterLink>
</template>
<style scoped>
.recruitment-card{display:grid;grid-template-columns:minmax(0,1.45fr) minmax(160px,1fr);align-items:center;gap:28px;min-height:122px;padding:22px 24px;background:#fff;border:1px solid transparent;border-radius:12px;color:#253c34;text-decoration:none;transition:border-color .15s,box-shadow .15s}.recruitment-card:hover{border-color:#b8d6c6;box-shadow:0 3px 14px #29443608}.position-summary,.company-summary{min-width:0}.position-summary h2{font-size:16px;line-height:1.6;font-weight:600;margin:0 0 12px;overflow-wrap:anywhere}.position-tags{display:flex;flex-wrap:wrap;gap:6px}.position-tags span{max-width:100%;overflow-wrap:anywhere;border-radius:4px;background:#f5f7f6;color:#627368;padding:3px 7px;font-size:12px;line-height:1.45}.company-summary strong{display:block;font-size:16px;font-weight:500;line-height:1.7;overflow-wrap:anywhere}.company-summary p,.company-summary small{font-size:12px;color:#627368;line-height:1.6;margin:6px 0 0}.match-score{font-size:13px;color:#18734f;margin:0 0 10px}@media(max-width:650px){.recruitment-card{grid-template-columns:1fr;gap:14px;padding:20px}.company-summary{padding-top:12px;border-top:1px solid #f0f3f1}.company-summary strong{font-size:14px}}
</style>
