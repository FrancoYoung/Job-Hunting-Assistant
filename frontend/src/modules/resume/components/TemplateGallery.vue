<script setup lang="ts">
import { computed, ref } from 'vue'
import { templates, templateLayout, photoTemplate } from '../model/templates'
import { catalogTemplates, templateCategories, templatePreview } from '../model/templateCatalog'
import ResumePreview from './ResumePreview.vue'
const props = defineProps<{ modelValue: string; disabled?: boolean; catalog?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: string] }>()
const category = ref('all')
const shownTemplates = computed(() => catalogTemplates(category.value))
const selectedTemplate = computed(() => templates.find(item => item.id === props.modelValue))
const previews = Object.fromEntries(templates.map(item => [item.id, templatePreview(item.id)]))
</script>
<template>
  <section v-if="catalog" class="template-catalog" aria-label="选择简历模板">
    <nav class="catalog-categories" aria-label="模板分类">
      <button v-for="item in templateCategories" :key="item.id" type="button" :aria-pressed="category === item.id" :class="{ selected: category === item.id }" @click="category = item.id">{{ item.label }}</button>
    </nav>
    <div class="catalog-summary"><p>预览使用虚构示例内容，仅展示版式。</p><p role="status" aria-live="polite">当前选择：<strong>{{ selectedTemplate?.name }}</strong></p></div>
    <div class="catalog-grid" role="group" aria-label="简历模板">
      <article v-for="item in shownTemplates" :key="item.id" :class="['catalog-card', { active: modelValue === item.id }]">
        <div class="catalog-preview" aria-hidden="true" inert><ResumePreview :version="previews[item.id]!" /></div>
        <div class="catalog-details">
          <h3><button type="button" :aria-label="`选择${item.name}模板`" :aria-pressed="modelValue === item.id" :disabled="disabled" @click="emit('update:modelValue', item.id)">{{ item.name }}<span v-if="modelValue === item.id" class="selected-badge">已选择</span></button></h3>
          <p class="catalog-caption">{{ item.caption }}</p>
          <div class="catalog-footer"><span class="catalog-tag">{{ item.tag }}</span><span>{{ item.id === 'english' ? '英文版式' : '中文排版' }}</span></div>
        </div>
      </article>
    </div>
  </section>
  <div v-else class="templates" role="group" aria-label="简历模板">
    <button v-for="item in templates" :key="item.id" type="button" :disabled="disabled" :class="['template', { active: modelValue === item.id }]" :aria-pressed="modelValue === item.id" @click="$emit('update:modelValue', item.id)">
      <span :class="['miniature', templateLayout(item.id)]" aria-hidden="true"><span v-if="photoTemplate(item.id)" class="mini-photo">照片</span><i class="head"></i><i class="sub"></i><span class="columns"><span><i v-for="n in 7" :key="n" :class="{ heading: n === 1 || n === 5 }"></i></span><span v-if="templateLayout(item.id) === 'sidebar'"><i v-for="n in 5" :key="n"></i></span></span></span>
      <span class="template-name">{{ item.name }}<span>{{ modelValue === item.id ? '已选' : item.tag }}</span></span><small>{{ item.caption }}</small>
    </button>
  </div>
</template>
<style scoped>
.templates{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:12px}.template{min-width:0;text-align:left;border:1px solid #d9e2dc;border-radius:10px;padding:12px;background:#fff;cursor:pointer;color:#293e33}.template:hover{border-color:#648671}.template.active{border-color:#2c6b4f;box-shadow:0 0 0 1px #2c6b4f;background:#f6faf7}.template:disabled{opacity:.6;cursor:default}.miniature{display:block;width:78px;height:100px;margin:0 auto 13px;padding:12px 10px;box-sizing:border-box;background:white;box-shadow:0 2px 7px #183b2420;border:1px solid #e1e6e2}.miniature i{display:block;height:3px;background:#cdd9d1;margin:4px 0}.miniature .head{width:40%;height:5px;background:#527963}.miniature .sub{width:70%;height:2px}.columns{display:flex;gap:5px}.columns>span{flex:1}.miniature .heading{background:#809c8c;width:65%;margin-top:8px}.campus .head{margin-left:auto;margin-right:auto}.campus .sub{width:100%;background:#527963}.technical{border-left:4px solid #527963}.technical .heading{background:#527963}.business{border-top:7px solid #527963}.sidebar{background:linear-gradient(90deg,#e9efeb 34%,white 34%)}.sidebar .columns>span:first-child{flex:2}.english .head{background:#28352c;width:65%;height:3px}.english i{height:2px}.template-name{display:flex;justify-content:space-between;align-items:center;gap:4px;font-size:13px;font-weight:600}.template-name>span{font-size:10px;color:#61806b;font-weight:400}small{display:block;margin-top:6px;font-size:11px;line-height:1.6;color:#728075}@media(max-width:480px){.templates{grid-template-columns:repeat(2,minmax(0,1fr))}}
</style>
<style scoped>
.catalog-categories{display:flex;gap:8px;overflow-x:auto;border-bottom:1px solid #e1e8e3;padding:0 0 12px;margin-bottom:14px}
.catalog-categories button{flex-shrink:0;padding:9px 15px;border:0;border-radius:6px;background:transparent;color:#63746a;font:inherit;font-size:13px;white-space:nowrap;cursor:pointer}
.catalog-categories button.selected{background:#e6f1e9;color:#1d6b50;font-weight:600}
.catalog-summary{display:flex;justify-content:space-between;flex-wrap:wrap;gap:8px;margin-bottom:18px;color:#708075;font-size:12px}
.catalog-summary p{margin:0;line-height:1.7}.catalog-summary strong{color:#1d6b50;font-weight:600}
.catalog-grid{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:20px}
.catalog-card{position:relative;min-width:0;overflow:hidden;border:1px solid #e0e7e2;border-radius:12px;background:#fff;box-shadow:0 3px 10px #173c2510;transition:border-color .15s,box-shadow .15s}
.catalog-card:hover{border-color:#8aaa97;box-shadow:0 5px 15px #173c251a}
.catalog-card.active{border-color:#1d6b50;box-shadow:0 0 0 1px #1d6b50}
.catalog-card:has(button:focus-visible){outline:3px solid #eab44b;outline-offset:3px}
.catalog-preview{aspect-ratio:3 / 4;overflow:hidden;background:#f1f4f2;padding:10px 8px 0;pointer-events:none}
.catalog-preview :deep(.resume-paper){box-shadow:0 1px 5px #173c2515}
.catalog-details{padding:15px 14px 13px}.catalog-details h3{margin:0 0 8px;font-size:14px;line-height:1.5}
.catalog-details h3 button{display:block;width:100%;padding:0;border:0;background:transparent;text-align:left;color:#2b4435;font:inherit;font-weight:600;cursor:pointer}
.catalog-details h3 button::after{content:'';position:absolute;inset:0}
.catalog-details h3 button:disabled{cursor:wait;opacity:.6}.catalog-card:has(button:disabled){opacity:.65}
.selected-badge{float:right;padding:2px 5px;border-radius:4px;background:#e8f3eb;color:#1d6b50;font-size:10px;font-weight:500}
.catalog-caption{min-height:34px;margin:0 0 12px;font-size:11px;line-height:1.6;color:#748277}
.catalog-footer{display:flex;justify-content:space-between;align-items:center;gap:6px;color:#7c887f;font-size:10px}
.catalog-tag{padding:3px 7px;border-radius:4px;background:#f1f5f2;color:#52725d}
@media(max-width:1000px){.catalog-grid{grid-template-columns:repeat(3,minmax(0,1fr));gap:16px}}
@media(max-width:720px){.catalog-grid{grid-template-columns:repeat(2,minmax(0,1fr));gap:14px}.catalog-details{padding:12px}.catalog-categories{gap:4px}.catalog-categories button{padding:8px 12px}}
@media(max-width:420px){.catalog-details h3{font-size:13px}.selected-badge{float:none;display:inline-block;margin-left:6px}.catalog-caption{font-size:10px}.catalog-preview{padding:6px 4px 0}}
</style>
<style scoped>
.template-name{display:block;white-space:nowrap}.template-name>span{display:block;line-height:1.7;margin-top:3px}
.miniature{position:relative}.mini-photo{position:absolute;right:6px;top:7px;width:15px;height:21px;border:1px dashed #9db7a5;background:#f0f6f1;color:#5b7a65;display:grid;place-items:center;font-size:6px}
</style>
