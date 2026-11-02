<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, ref } from 'vue'
import type { ResumeVersion } from '../api/types'
import { kindLabel } from '../model/templates'
const props = defineProps<{ version: ResumeVersion }>()
const host = ref<HTMLElement | null>(null), paper = ref<HTMLElement | null>(null)
const scale = ref(1), paperHeight = ref(1123)
let observer: ResizeObserver | null = null
onMounted(() => {
  observer = new ResizeObserver(() => {
    if (host.value) scale.value = Math.min(1, host.value.clientWidth / 794)
    if (paper.value) paperHeight.value = paper.value.offsetHeight
  })
  if (host.value) observer.observe(host.value)
  if (paper.value) observer.observe(paper.value)
})
onBeforeUnmount(() => observer?.disconnect())
const sidebar = computed(() => props.version.design.templateId === 'sidebar')
const aside = computed(() => props.version.snapshot.sections.filter(s => ['SKILL', 'LANGUAGE', 'CERTIFICATE'].includes(s.kind ?? '')))
const main = computed(() => sidebar.value ? props.version.snapshot.sections.filter(s => !aside.value.includes(s)) : props.version.snapshot.sections)
const style = computed(() => ({ '--accent': props.version.design.color, '--body-size': `${props.version.design.fontSize}pt`, '--leading': String(props.version.design.lineHeight), '--page-margin': `${props.version.design.margin}mm` }))
const contactLine = computed(() => [props.version.contact.phone, props.version.contact.email, props.version.contact.city].filter(Boolean).join('  |  '))
</script>
<template>
  <div ref="host" class="preview-scale" :style="{ height: `${paperHeight * scale}px` }"><article ref="paper" :class="['resume-paper', version.design.templateId]" :style="{ ...style, transform: `scale(${scale})` }" :lang="version.snapshot.language === 'en' ? 'en' : 'zh-CN'" aria-label="简历实时预览">
    <header><h1>{{ version.contact.name || (version.snapshot.language === 'en' ? 'Resume' : '个人简历') }}</h1><p v-if="!sidebar">{{ contactLine }}</p></header>
    <div class="paper-columns">
      <aside v-if="sidebar"><h2>{{ version.snapshot.language === 'en' ? 'CONTACT' : '联系方式' }}</h2><p>{{ version.contact.phone }}</p><p>{{ version.contact.email }}</p><p>{{ version.contact.city }}</p><section v-for="section in aside" :key="section.sectionId"><h2>{{ kindLabel(section.kind, version.snapshot.language) }} / {{ section.title }}</h2><p class="content">{{ section.content }}</p></section></aside>
      <div class="paper-main"><section v-for="section in main" :key="section.sectionId"><h2>{{ kindLabel(section.kind, version.snapshot.language) }} / {{ section.title }}</h2><p v-if="section.organization || section.startDate || section.endDate" class="metadata"><span>{{ section.organization }}</span><span>{{ section.startDate }}{{ section.endDate ? ` - ${section.endDate}` : '' }}</span></p><p class="content">{{ section.content }}</p></section></div>
    </div>
  </article></div>
</template>
<style scoped>
.resume-paper{box-sizing:border-box;width:100%;min-height:750px;background:white;color:#28302d;padding:var(--page-margin);font-family:'Noto Sans SC','Microsoft YaHei',Arial,sans-serif;font-size:var(--body-size);line-height:var(--leading);box-shadow:0 5px 22px #203c2b10;overflow-wrap:anywhere}.resume-paper header{border-bottom:1px solid var(--accent);padding-bottom:12px;margin-bottom:22px}h1{font-size:24pt;font-weight:600;line-height:1.4;margin:0 0 10px;color:var(--accent)}header p{font-size:9pt;margin:0;color:#5f6962}h2{font-size:calc(var(--body-size) + 1pt);font-weight:600;line-height:1.5;margin:0 0 8px;color:var(--accent)}section{margin-bottom:22px;break-inside:avoid}.metadata{font-size:9pt;color:#6b746e;display:flex;gap:12px;justify-content:space-between;margin:0 0 8px}.content{white-space:pre-wrap;margin:0}.campus header{text-align:center;border-bottom-width:2px}.campus section,.business section{border-bottom:1px solid #dce5de;padding-bottom:15px}.technical{border-left:6px solid var(--accent)}.technical section{margin-bottom:16px}.business{border-top:10px solid var(--accent)}.english{font-family:Georgia,'Microsoft YaHei',serif}.english h1{font-size:23pt;color:#28302d}.english h2{text-transform:uppercase;letter-spacing:.7px;font-size:10pt}.sidebar{background:linear-gradient(90deg,#f0f5f3 31%,white 31%)}.sidebar .paper-columns{display:grid;grid-template-columns:27% minmax(0,1fr);gap:24px}aside{font-size:9pt}aside h2{font-size:10pt}aside p{margin:4px 0}aside section{margin-top:24px}.paper-main{min-width:0}@media(max-width:600px){.resume-paper{min-height:650px;padding:24px;font-size:10pt}.sidebar .paper-columns{gap:14px}h1{font-size:21pt}.metadata{display:block}}
</style>
<style scoped>
.preview-scale{width:100%;position:relative;overflow:hidden}.resume-paper{width:794px;min-height:1123px;transform-origin:top left}
@media(max-width:600px){.resume-paper{padding:var(--page-margin);font-size:var(--body-size);min-height:1123px}.sidebar .paper-columns{gap:24px}h1{font-size:24pt}.metadata{display:flex}}
</style>
