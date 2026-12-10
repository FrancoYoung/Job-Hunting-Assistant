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
    <div class="catalog-summary"><p>模板内为排版示例。</p><p role="status">已选 <strong>{{ selectedTemplate?.name }}</strong></p></div>
    <div class="catalog-grid" role="group" aria-label="简历模板">
      <article v-for="item in shownTemplates" :key="item.id" :class="['catalog-card', { active: modelValue === item.id }]">
        <div class="catalog-preview" aria-hidden="true" inert><ResumePreview :version="previews[item.id]!" :show-page-guides="false" /></div>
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
.templates { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 9px; }
.template {
  min-width: 0; padding: 12px 10px; text-align: left; border: 1px solid #c6d8e9; border-radius: 10px;
  background: #ffffffad; color: var(--studio-ink); font: inherit; cursor: pointer;
}
.template:hover:enabled { border-color: #92b2d5; background: #ffffffdc; }
.template.active { border-color: var(--studio-accent); background: #edf4ffdc; box-shadow: inset 0 0 0 1px var(--studio-accent); }
.template:focus-visible { outline: 2px solid var(--studio-accent); outline-offset: 2px; }
.template:disabled { opacity: .65; cursor: default; }
.miniature{display:block;width:78px;height:100px;margin:0 auto 13px;padding:12px 10px;box-sizing:border-box;background:white;box-shadow:0 2px 7px #183b6820;border:1px solid #d5e2f0}.miniature i{display:block;height:3px;background:#c9d8e8;margin:4px 0}.miniature .head{width:40%;height:5px;background:#1c51c9}.miniature .sub{width:70%;height:2px}.columns{display:flex;gap:5px}.columns>span{flex:1}.miniature .heading{background:#5d88d6;width:65%;margin-top:8px}.campus .head{margin-left:auto;margin-right:auto}.campus .sub{width:100%;background:#1c51c9}.technical{border-left:4px solid #1c51c9}.technical .heading{background:#1c51c9}.business{border-top:7px solid #1c51c9}.sidebar{background:linear-gradient(90deg,#edf3fb 34%,white 34%)}.sidebar .columns>span:first-child{flex:2}.english .head{background:#233447;width:65%;height:3px}.english i{height:2px}
.template-name { display: block; font-size: 13px; line-height: 1.5; font-weight: 650; }
.template-name > span { display: block; margin-top: 3px; color: var(--studio-muted); font-size: 11px; font-weight: 450; }
.template.active .template-name > span { color: var(--studio-accent); font-weight: 650; }
.template small { display: block; margin-top: 5px; color: var(--studio-muted); font-size: 12px; line-height: 1.55; }
</style>
<style scoped>
.catalog-categories { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; }
.catalog-categories button {
  border: 1px solid #ccdeed;
  border-radius: 20px;
  background: #f8fbff;
  color: #3f5973;
  padding: 6px 10px;
  font: inherit;
  font-size: 12px;
  white-space: nowrap;
  cursor: pointer;
}
.catalog-categories button:hover { background: #eaf3ff; }
.catalog-categories button.selected { border-color: #aac5f3; background: #e4eeff; color: #1b50b6; font-weight: 600; }
.catalog-categories button:focus-visible, .catalog-card:has(button:focus-visible) { outline: 3px solid #3975d9; outline-offset: 2px; }
.catalog-summary { display: flex; justify-content: space-between; gap: 10px; margin: 15px 0 10px; color: #556c83; font-size: 12px; }
.catalog-summary p { margin: 0; line-height: 1.55; }
.catalog-summary strong { color: #234e8e; font-weight: 600; }
.catalog-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 13px; }
.catalog-card {
  position: relative;
  min-width: 0;
  overflow: hidden;
  border: 1px solid #cfdfed;
  border-radius: 13px;
  background: #ffffffd6;
}
.catalog-card:hover { border-color: #9bb8db; }
.catalog-card.active { border-color: #5886df; box-shadow: 0 0 0 1px #5886df; }
.catalog-preview { display: grid; place-items: start center; overflow: hidden; padding: 13px 12px 0; background: linear-gradient(145deg, #e3eefb, #f2f7fd); pointer-events: none; }
.catalog-preview :deep(.preview-scale) { max-width: 155px; box-shadow: 0 0 0 1px #d7e3ef, 0 2px 8px #2e4e7118; }
.catalog-details { padding: 12px; }
.catalog-details h3 { margin: 0 0 5px; font-size: 14px; line-height: 1.5; }
.catalog-details h3 button { display: flex; align-items: center; justify-content: space-between; gap: 3px; width: 100%; padding: 0; border: 0; background: transparent; color: #1d3955; text-align: left; font: inherit; font-weight: 650; cursor: pointer; }
.catalog-details h3 button::after { content: ''; position: absolute; inset: 0; }
.catalog-details h3 button:disabled { cursor: default; }
.catalog-card:has(button:disabled) { opacity: .65; }
.selected-badge { flex: none; padding: 2px 6px; border-radius: 8px; background: #e3edff; color: #204fb4; font-size: 10px; }
.catalog-caption { min-height: 32px; margin: 0 0 8px; color: #4a627b; font-size: 12px; line-height: 1.55; }
.catalog-footer { display: flex; justify-content: space-between; align-items: center; gap: 6px; color: #536b84; font-size: 11px; }
.catalog-tag { padding: 3px 7px; border-radius: 6px; background: #edf4fc; color: #355577; }
</style>
<style scoped>
.miniature{position:relative}.mini-photo{position:absolute;right:6px;top:7px;width:15px;height:21px;border:1px dashed #9db7a5;background:#f0f6f1;color:#5b7a65;display:grid;place-items:center;font-size:6px}
</style>
