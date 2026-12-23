<script setup lang="ts">
import { ref, watch } from 'vue'
import type { Category, Posting, Resource } from '../api/business'
const props = defineProps<{ value: Posting; mode: 'profiles' | 'recruitments' | 'jd'; categories?: Resource<Category>[]; directions?: Resource<Posting>[]; busy: boolean }>()
const emit = defineEmits<{ save: [value: Posting]; cancel: []; change: [dirty: boolean] }>()
const draft = ref<Posting>(JSON.parse(JSON.stringify(props.value)))
watch(() => props.value, value => { draft.value = JSON.parse(JSON.stringify(value)) })
watch(draft, value => emit('change', JSON.stringify(value) !== JSON.stringify(props.value)), { deep: true })
function addRequirement() { draft.value.requirements.push({ id: crypto.randomUUID(), key: '', label: '', group: 'CORE', weight: 1, requiredLevel: null, sourceQuote: '', learningAdvice: '' }) }
function submit() {
  const value: Posting = JSON.parse(JSON.stringify(draft.value))
  value.requirements.forEach(r => { if (!r.key.trim()) r.key = r.label.trim().toLowerCase().replace(/\s+/g, '_') })
  emit('save', value)
}
</script>
<template>
  <form class="editor" :class="mode === 'jd' ? 'jd-editor' : 'admin-editor'" @submit.prevent="submit"><fieldset :disabled="busy">
    <legend>{{ mode === 'jd' ? '核对岗位要求' : '岗位信息' }}</legend>
    <label>岗位名称<input v-model="draft.title" required maxlength="160"></label>
    <label v-if="mode === 'profiles'">分类<select v-model="draft.categoryId" required><option value="">请选择</option><option v-for="c in categories" :key="c.id" :value="c.id">{{ c.value.name }}</option></select></label>
    <template v-if="mode === 'recruitments'">
      <label>公司名称<input v-model="draft.company" required maxlength="200"></label>
      <label>对应岗位方向<select v-model="draft.directionId"><option value="">待确认</option><option v-for="d in directions" :key="d.id" :value="d.id">{{ d.value.title }}</option></select></label>
      <label>有效期至<input type="date" :value="draft.validUntil?.slice(0, 10)" @input="draft.validUntil = ($event.target as HTMLInputElement).value ? ($event.target as HTMLInputElement).value + 'T23:59:59Z' : null"></label>
      <label>来源名称<input v-model="draft.source" maxlength="100"></label><label>来源网址<input type="url" v-model="draft.sourceUrl" maxlength="2000"></label>
    </template>
    <label v-if="mode !== 'jd'">状态<select v-model="draft.status"><option value="DRAFT">草稿</option><option :value="mode === 'profiles' ? 'PUBLISHED' : 'ACTIVE'">发布</option><option v-if="draft.status === 'RECHECK'" value="RECHECK">待重新核验</option><option value="ARCHIVED">归档</option></select></label>
    <label>主要职责<textarea v-model="draft.responsibilities" rows="3" maxlength="8000"></textarea></label>
    <div class="conditions"><label>城市要求<input v-model="draft.conditions.city" placeholder="未说明则留空"></label><label>学历要求<input v-model="draft.conditions.education" placeholder="未说明则留空"></label><label>年级要求<input v-model="draft.conditions.grade" placeholder="未说明则留空"></label></div>
    <label v-if="mode !== 'jd'">JD 原文<textarea v-model="draft.rawJd" rows="5" maxlength="15000"></textarea></label>
    <h3>能力要求</h3><p>将不同能力分别填写，例如 MySQL 使用与索引优化；未说明程度时保留“未说明”。</p>
    <div v-for="(requirement, index) in draft.requirements" :key="requirement.id" class="requirement-edit">
      <label>能力要求<input v-model="requirement.label" required maxlength="200" placeholder="例如：MySQL 索引优化" @input="requirement.key = ''"></label>
      <label>重要性<select v-model="requirement.group"><option value="CORE">核心要求</option><option value="BONUS">加分要求</option></select></label>
      <label>程度<select v-model="requirement.requiredLevel"><option :value="null">未说明</option><option :value="1">了解</option><option :value="2">使用过</option><option :value="3">熟练</option></select></label>
      <label class="quote-field">岗位原文依据<textarea v-model="requirement.sourceQuote" :required="mode === 'jd'" rows="2"></textarea></label>
      <label v-if="mode !== 'jd'">学习建议<textarea v-model="requirement.learningAdvice" rows="2"></textarea></label>
      <button type="button" :class="mode !== 'jd' && 'admin-btn danger small'" @click="draft.requirements.splice(index, 1)">删除此项</button>
    </div>
    <button type="button" :class="mode !== 'jd' && 'admin-btn small'" @click="addRequirement">添加能力要求</button>
    <div class="actions">
      <button type="submit" :class="mode === 'jd' ? 'primary-button' : 'admin-btn primary'">{{ busy ? '保存中…' : mode === 'jd' ? '确认岗位要求' : '保存岗位' }}</button>
      <button type="button" :class="mode !== 'jd' && 'admin-btn'" @click="$emit('cancel')">取消</button>
    </div>
  </fieldset></form>
</template>
<style scoped>
label { display: grid; gap: 6px; }
input, select, textarea { box-sizing: border-box; width: 100%; }
textarea { resize: vertical; } .conditions { display: grid; grid-template-columns: repeat(3, 1fr); gap: 12px; }
.jd-editor .requirement-edit { padding: 16px; margin: 12px 0; }
.actions { display: flex; gap: 12px; margin-top: 24px; } .jd-editor button:disabled { cursor: wait; opacity: .6; }
@media (max-width: 600px) { .conditions { grid-template-columns: 1fr; } }

.jd-editor { margin: 18px 0 0; }
.jd-editor fieldset { margin: 0; padding: 5px 0 0; min-width: 0; border: 0; border-top: 1px solid var(--detail-line); border-radius: 0; }
.jd-editor legend { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); white-space: nowrap; padding: 0; }
.jd-editor label { margin: 12px 0; font-size: 14px; color: var(--detail-ink); font-weight: 550; }
.jd-editor :is(input, select, textarea) {
  padding: 9px 11px; border: 1px solid #b5cbe1; border-radius: 8px; color: var(--detail-ink);
  background: #ffffffbd; font: 14px/1.5 var(--jh-sans);
}
.jd-editor :is(input, textarea)::placeholder { color: #65788d; }
.jd-editor :is(input, select, textarea):focus-visible { border-color: var(--detail-accent); outline: 3px solid #2562b82e; }
.jd-editor .conditions label { margin: 0; }
.jd-editor h3 { margin: 22px 0 0; padding-top: 18px; border-top: 1px solid var(--detail-line); font-size: 17px; }
.jd-editor h3 + p { margin: 5px 0 12px; color: var(--detail-muted); font-size: 13px; line-height: 1.65; }
.jd-editor .requirement-edit {
  display: grid; grid-template-columns: minmax(0, 2fr) repeat(2, minmax(0, 1fr)); gap: 12px;
  border: 1px solid var(--detail-line); border-radius: 12px; background: var(--detail-wash);
}
.jd-editor .requirement-edit label { min-width: 0; margin: 0; }
.jd-editor .quote-field { grid-column: 1 / -1; }
.jd-editor button {
  padding: 8px 14px; border: 1px solid #aec6e2; border-radius: 9px; background: #ffffffbd;
  color: var(--detail-accent); font: 550 14px/1.5 var(--jh-sans);
}
.jd-editor button:hover:enabled { filter: brightness(.96); }
.jd-editor .requirement-edit button { justify-self: start; color: #8b443a; }
.jd-editor .actions { margin-top: 18px; padding-top: 16px; border-top: 1px solid var(--detail-line); }
.jd-editor .primary-button { border-color: #396bce; color: #fff; background: linear-gradient(#3979ed, #2255be); }

.admin-editor { margin: 16px 0 0; }
.admin-editor fieldset {
  display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px;
  min-width: 0; padding: 16px 0 0; margin: 0; border: 0; border-top: 1px solid var(--admin-line); border-radius: 0;
}
.admin-editor legend { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); white-space: nowrap; }
.admin-editor label { margin: 0; min-width: 0; color: var(--jh-ink); font: 550 13px/1.5 var(--jh-sans); }
.admin-editor fieldset > :is(.conditions, .requirement-edit, h3, p, .actions, button, label:first-of-type, label:has(textarea)) { grid-column: 1 / -1; }
.admin-editor .conditions { grid-template-columns: repeat(3, minmax(0, 1fr)); }
.admin-editor h3 { margin: 5px 0 0; padding-top: 18px; font-size: 16px; border-top: 1px solid var(--admin-line); }
.admin-editor h3 + p { margin: -7px 0 0; font-size: 13px; color: var(--admin-muted); }
.admin-editor .requirement-edit {
  display: grid; grid-template-columns: repeat(12, minmax(0, 1fr)); gap: 12px; margin: 0;
  padding: 14px; border: 1px solid var(--admin-line); border-radius: 14px; background: var(--admin-wash);
}
.admin-editor .requirement-edit label { grid-column: span 6; }
.admin-editor .requirement-edit label:has(select) { grid-column: span 3; }
.admin-editor .requirement-edit button { grid-column: 1 / -1; justify-self: end; }
.admin-editor fieldset > button { justify-self: start; }
.admin-editor .actions { margin: 4px 0 0; padding-top: 16px; border-top: 1px solid var(--admin-line); flex-wrap: wrap; }
@media (max-width: 650px) {
  .admin-editor :is(fieldset, .conditions, .requirement-edit) { grid-template-columns: minmax(0, 1fr); }
  .admin-editor .requirement-edit :is(label, label:has(select)) { grid-column: auto; }
}
</style>
