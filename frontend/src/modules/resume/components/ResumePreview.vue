<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, ref } from 'vue'
import type { ResumeSection, ResumeVersion } from '../api/types'
import { kindLabel, photoTemplate, templateLayout } from '../model/templates'
const A4_HEIGHT_PX = 1123
const props = withDefaults(defineProps<{ version: ResumeVersion; showPageGuides?: boolean }>(), { showPageGuides: true })
const host = ref<HTMLElement | null>(null), paper = ref<HTMLElement | null>(null)
const scale = ref(1), paperHeight = ref(A4_HEIGHT_PX)
let observer: ResizeObserver | null = null
let rafId = 0
function measure() {
  rafId = 0
  if (host.value) {
    const nextScale = Math.min(1, host.value.clientWidth / 794)
    if (Math.abs(nextScale - scale.value) > 0.002) scale.value = nextScale
  }
  if (paper.value) {
    const nextHeight = Math.max(A4_HEIGHT_PX, paper.value.offsetHeight)
    if (Math.abs(nextHeight - paperHeight.value) > 2) paperHeight.value = nextHeight
  }
}
onMounted(() => {
  observer = new ResizeObserver(() => {
    if (!rafId) rafId = requestAnimationFrame(measure)
  })
  if (host.value) observer.observe(host.value)
  if (paper.value) observer.observe(paper.value)
  measure()
})
onBeforeUnmount(() => {
  observer?.disconnect()
  if (rafId) cancelAnimationFrame(rafId)
})
const layout = computed(() => templateLayout(props.version.design.templateId))
const sidebar = computed(() => layout.value === 'sidebar')
const withPhoto = computed(() => photoTemplate(props.version.design.templateId))
const photoStyle = computed(() => ({ width: `${props.version.design.photo?.widthMm ?? 25}mm`, height: `${props.version.design.photo?.heightMm ?? 35}mm` }))
const aside = computed(() => props.version.snapshot.sections.filter(s => ['SKILL', 'LANGUAGE', 'CERTIFICATE'].includes(s.kind ?? '')))
const main = computed(() => sidebar.value ? props.version.snapshot.sections.filter(s => !aside.value.includes(s)) : props.version.snapshot.sections)
function groupSections(list: ResumeSection[]) {
  const groups: { kind: string; label: string; items: ResumeSection[] }[] = []
  for (const section of list) {
    const kind = section.kind || 'CUSTOM'
    const last = groups[groups.length - 1]
    if (last && last.kind === kind) last.items.push(section)
    else groups.push({ kind, label: kindLabel(kind, props.version.snapshot.language), items: [section] })
  }
  return groups
}
const asideGroups = computed(() => groupSections(aside.value))
const mainGroups = computed(() => groupSections(main.value))
const pageCount = computed(() => Math.max(1, Math.ceil((paperHeight.value - 8) / A4_HEIGHT_PX)))
const pageBreaks = computed(() => Array.from({ length: Math.max(0, pageCount.value - 1) }, (_, i) => (i + 1) * A4_HEIGHT_PX))
const style = computed(() => ({ '--accent': props.version.design.color, '--body-size': `${props.version.design.fontSize}pt`, '--leading': String(props.version.design.lineHeight), '--page-margin': `${props.version.design.margin}mm` }))
const contactLine = computed(() => [props.version.contact.phone, props.version.contact.email, props.version.contact.city].filter(Boolean).join('  |  '))
</script>
<template>
  <div class="preview-wrapper">
    <div v-if="showPageGuides !== false" class="page-indicator" :class="{ overflow: pageCount > 1 }" role="status">
      <span>预计 {{ pageCount }} 页 A4</span>
      <small v-if="pageCount > 1">内容超出 1 页，可尝试缩小字号/行距或使用“一页适配”</small>
      <small v-else>恰好适合 1 页 A4 投递</small>
    </div>
    <div ref="host" class="preview-scale" :style="{ height: `${paperHeight * scale}px` }">
      <article ref="paper" :class="['resume-paper', layout, { 'with-photo': withPhoto }]" :style="{ ...style, transform: `scale(${scale})` }" :lang="version.snapshot.language === 'en' ? 'en' : 'zh-CN'" aria-label="简历实时预览">
        <header><div class="header-copy"><h1>{{ version.contact.name || (version.snapshot.language === 'en' ? 'Resume' : '个人简历') }}</h1><p v-if="!sidebar">{{ contactLine }}</p></div><div v-if="withPhoto && !sidebar" class="resume-photo" :style="photoStyle"><img v-if="version.design.photo" :src="version.design.photo.dataUrl" alt="简历证件照"><span v-else>证件照<br><small>25 × 35 mm</small></span></div></header>
        <div class="paper-columns">
          <aside v-if="sidebar">
            <div v-if="withPhoto" class="resume-photo aside-photo" :style="photoStyle"><img v-if="version.design.photo" :src="version.design.photo.dataUrl" alt="简历证件照"><span v-else>证件照<br><small>25 × 35 mm</small></span></div>
            <h2>{{ version.snapshot.language === 'en' ? 'CONTACT' : '联系方式' }}</h2>
            <p v-if="version.contact.phone">{{ version.contact.phone }}</p>
            <p v-if="version.contact.email">{{ version.contact.email }}</p>
            <p v-if="version.contact.city">{{ version.contact.city }}</p>
            <section v-for="(group, gIdx) in asideGroups" :key="group.kind + '-' + gIdx" class="section-group">
              <h2>{{ group.label }}</h2>
              <div v-for="section in group.items" :key="section.sectionId" class="section-item">
                <h3>{{ section.title }}</h3>
                <p class="content">{{ section.content }}</p>
              </div>
            </section>
          </aside>
          <div class="paper-main">
            <section v-for="(group, gIdx) in mainGroups" :key="group.kind + '-' + gIdx" class="section-group">
              <h2>{{ group.label }}</h2>
              <div v-for="section in group.items" :key="section.sectionId" class="section-item">
                <div class="item-head">
                  <h3>{{ section.title }}</h3>
                  <span v-if="section.startDate || section.endDate" class="item-dates">{{ section.startDate }}{{ section.endDate ? ` - ${section.endDate}` : '' }}</span>
                </div>
                <p v-if="section.organization" class="metadata">{{ section.organization }}</p>
                <p class="content">{{ section.content }}</p>
              </div>
            </section>
          </div>
        </div>
        <div v-if="showPageGuides !== false" v-for="(offset, idx) in pageBreaks" :key="offset" class="a4-break-line" :style="{ top: `${offset}px` }" aria-hidden="true">
          <span>第 {{ idx + 1 }} 页结束 · 第 {{ idx + 2 }} 页开始</span>
        </div>
      </article>
    </div>
  </div>
</template>
<style scoped>
.preview-wrapper{width:100%}
.page-indicator{display:flex;align-items:center;justify-content:space-between;flex-wrap:wrap;gap:6px 12px;margin-bottom:10px;padding:7px 12px;border-radius:9px;border:1px solid #cce0f4;background:#eef6ff;color:#1b4f9c;font-size:12px}
.page-indicator span{font-weight:650}
.page-indicator small{color:#466280;font-size:12px}
.page-indicator.overflow{border-color:#ebc79a;background:#fff7e8;color:#8a5315}
.page-indicator.overflow small{color:#8a5315}
.resume-paper{position:relative;box-sizing:border-box;width:100%;min-height:750px;background:white;color:#24303c;padding:var(--page-margin);font-family:'Noto Sans SC','Microsoft YaHei',Arial,sans-serif;font-size:var(--body-size);line-height:var(--leading);box-shadow:0 5px 22px #203c5812;overflow-wrap:anywhere}.resume-paper header{border-bottom:1px solid var(--accent);padding-bottom:12px;margin-bottom:18px}h1{font-size:24pt;font-weight:650;line-height:1.35;margin:0 0 8px;color:var(--accent)}header p{font-size:9pt;margin:0;color:#586572}h2{font-size:calc(var(--body-size) + 1.5pt);font-weight:650;line-height:1.45;margin:0 0 10px;padding-bottom:4px;border-bottom:1px solid #dce6f0;color:var(--accent)}.section-group{margin-bottom:18px}.section-item{margin-bottom:12px;break-inside:avoid}.section-item:last-child{margin-bottom:0}.item-head{display:flex;align-items:baseline;justify-content:space-between;gap:12px}h3{font-size:calc(var(--body-size) + .5pt);font-weight:600;line-height:1.45;margin:0 0 3px;color:#172536}.item-dates{flex-shrink:0;font-size:9pt;color:#5f6c78}.metadata{font-size:9pt;color:#5f6c78;margin:0 0 5px}.content{white-space:pre-wrap;margin:0}.campus header{text-align:center;border-bottom-width:2px}.campus .section-group,.business .section-group{padding-bottom:6px}.technical{border-left:6px solid var(--accent)}.technical .section-group{margin-bottom:14px}.business{border-top:10px solid var(--accent)}.english{font-family:Georgia,'Microsoft YaHei',serif}.english h1{font-size:23pt;color:#1d2834}.english h2{text-transform:uppercase;letter-spacing:.7px;font-size:10pt}.sidebar{background:linear-gradient(90deg,#f2f6fc 31%,white 31%)}.sidebar .paper-columns{display:grid;grid-template-columns:27% minmax(0,1fr);gap:24px}aside{font-size:9pt}aside h2{font-size:10pt}aside h3{font-size:9.5pt}aside p{margin:4px 0}aside .section-group{margin-top:18px}.paper-main{min-width:0}
.a4-break-line{position:absolute;left:0;right:0;border-top:2px dashed #e28d34;pointer-events:none;z-index:5}
.a4-break-line span{position:absolute;right:12px;top:-11px;padding:1px 8px;border-radius:10px;background:#fff4e2;border:1px solid #e7b57c;color:#935312;font-size:10px;font-weight:600}
@media(max-width:600px){.resume-paper{min-height:650px;padding:24px;font-size:10pt}.sidebar .paper-columns{gap:14px}h1{font-size:21pt}}
</style>
<style scoped>
.with-photo:not(.sidebar) header{display:flex;align-items:center;justify-content:space-between;gap:20px;min-height:35mm}.header-copy{min-width:0;flex:1}.with-photo.campus .header-copy{text-align:center}.resume-photo{flex-shrink:0;display:flex;align-items:center;justify-content:center;overflow:hidden;box-sizing:border-box;border:1px dashed #b4c8df;background:#f5f9ff;color:#5a7492;text-align:center;font-size:10pt;line-height:1.8}.resume-photo:has(img){border:0;background:transparent}.resume-photo small{font-size:7pt}.resume-photo img{display:block;width:100%;height:100%;object-fit:contain}.aside-photo{margin:0 auto 20px}.with-photo.sidebar .paper-columns{grid-template-columns:max(27%,50mm) minmax(0,1fr)}
</style>
<style scoped>
.preview-scale{width:100%;position:relative;overflow:hidden}.resume-paper{width:794px;min-height:1123px;transform-origin:top left}
@media(max-width:600px){.resume-paper{padding:var(--page-margin);font-size:var(--body-size);min-height:1123px}.sidebar .paper-columns{gap:24px}h1{font-size:24pt}}
</style>
