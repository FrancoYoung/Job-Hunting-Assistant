<script setup lang="ts">
import { blankEntry, blankSection, move, type EditableDocument } from '../editor/document'
defineProps<{ model: EditableDocument }>()
</script>
<template>
  <div class="resume-form">
    <section class="resume-card">
      <h2>基本信息</h2>
      <div class="resume-fields two">
        <label>姓名<input v-model="model.header.name" aria-label="姓名" maxlength="80" autocomplete="name" required /></label>
        <label>求职方向 / 个人定位<input v-model="model.header.headline" aria-label="求职方向 / 个人定位" maxlength="160" required /></label>
      </div>
      <div class="resume-section-heading"><h3>联系方式</h3><button type="button" class="resume-small" :disabled="model.header.contacts.length >= 6" @click="model.header.contacts.push({ label: '', value: '', url: null })">添加联系方式</button></div>
      <div v-for="(contact, ci) in model.header.contacts" :key="ci" class="resume-contact-row">
        <label>名称<input v-model="contact.label" :aria-label="`联系方式名称 ${ci + 1}`" maxlength="40" placeholder="例如：邮箱" /></label>
        <label>内容<input v-model="contact.value" :aria-label="`联系方式内容 ${ci + 1}`" maxlength="320" /></label>
        <label>链接（可选）<input v-model="contact.url" :aria-label="`联系方式链接 ${ci + 1}`" maxlength="2048" placeholder="https:// 或 mailto:" /></label>
        <button type="button" class="resume-small danger" :aria-label="`删除联系方式 ${ci + 1}`" @click="model.header.contacts.splice(ci, 1)">删除</button>
      </div>
      <p v-if="!model.header.contacts.length" class="resume-hint">按需添加邮箱、电话或作品链接，最多 6 项。</p>
    </section>
    <section v-for="(section, si) in model.sections" :key="section.sectionId" class="resume-card">
      <div class="resume-section-heading">
        <h2>内容模块 {{ si + 1 }}</h2>
        <div class="resume-inline-actions">
          <button type="button" class="resume-small" :disabled="si === 0" :aria-label="`上移模块 ${si + 1}`" @click="move(model.sections, si, -1)">↑</button>
          <button type="button" class="resume-small" :disabled="si === model.sections.length - 1" :aria-label="`下移模块 ${si + 1}`" @click="move(model.sections, si, 1)">↓</button>
          <button type="button" class="resume-small danger" :disabled="model.sections.length <= 1" :aria-label="`删除模块 ${si + 1}`" @click="model.sections.splice(si, 1)">删除模块</button>
        </div>
      </div>
      <label>模块标题<input v-model="section.title" :aria-label="`模块标题 ${si + 1}`" maxlength="80" placeholder="例如：教育背景、项目经历" required /></label>
      <article v-for="(entry, ei) in section.entries" :key="entry.entryId" class="resume-entry">
        <div class="resume-section-heading">
          <h3>条目 {{ ei + 1 }}</h3>
          <div class="resume-inline-actions">
            <button type="button" class="resume-small" :disabled="ei === 0" :aria-label="`上移条目 ${si + 1}-${ei + 1}`" @click="move(section.entries, ei, -1)">↑</button>
            <button type="button" class="resume-small" :disabled="ei === section.entries.length - 1" :aria-label="`下移条目 ${si + 1}-${ei + 1}`" @click="move(section.entries, ei, 1)">↓</button>
            <button type="button" class="resume-small danger" :disabled="section.entries.length <= 1" :aria-label="`删除条目 ${si + 1}-${ei + 1}`" @click="section.entries.splice(ei, 1)">删除条目</button>
          </div>
        </div>
        <label>条目名称<input v-model="entry.title" :aria-label="`条目名称 ${si + 1}-${ei + 1}`" maxlength="160" placeholder="学校、项目或组织名称" required /></label>
        <div class="resume-fields two">
          <label>说明（可选）<input v-model="entry.subtitle" :aria-label="`条目说明 ${si + 1}-${ei + 1}`" maxlength="160" placeholder="专业、职责或项目类型" /></label>
          <label>时间（可选）<input v-model="entry.period" :aria-label="`条目时间 ${si + 1}-${ei + 1}`" maxlength="80" placeholder="例如：2025.09 - 至今" /></label>
        </div>
        <div v-for="(bullet, bi) in entry.bullets" :key="bi" class="resume-bullet">
          <label>描述 {{ bi + 1 }}<textarea v-model="bullet.text" :aria-label="`描述 ${si + 1}-${ei + 1}-${bi + 1}`" rows="3" maxlength="1200" required @input="bullet.verification = 'MANUAL_UNVERIFIED'; bullet.factIds = []" /><span v-if="bullet.verification === 'MANUAL_UNVERIFIED'" class="resume-hint">手工内容 · 尚未确认事实</span></label>
          <button type="button" class="resume-small danger" :disabled="entry.bullets.length <= 1" :aria-label="`删除描述 ${si + 1}-${ei + 1}-${bi + 1}`" @click="entry.bullets.splice(bi, 1)">删除</button>
        </div>
        <button type="button" class="resume-small" :disabled="entry.bullets.length >= 20" :aria-label="`添加描述 ${si + 1}-${ei + 1}`" @click="entry.bullets.push({ text: '', factIds: [], verification: 'MANUAL_UNVERIFIED' })">＋ 添加描述</button>
      </article>
      <button type="button" class="resume-secondary" :disabled="section.entries.length >= 30" :aria-label="`添加条目到模块 ${si + 1}`" @click="section.entries.push(blankEntry())">＋ 添加条目</button>
    </section>
    <button type="button" class="resume-secondary resume-add-section" :disabled="model.sections.length >= 12" @click="model.sections.push(blankSection())">＋ 添加内容模块</button>
    <section class="resume-card">
      <h2>单页排版</h2>
      <p class="resume-hint">简洁 A4 模板。超量会提示精简，不会自动删除正文或无限缩小字号。</p>
      <div class="resume-fields two">
        <label>正文字号（pt）<input v-model.number="model.layout.fontSizePt" aria-label="正文字号" type="number" min="10.5" max="11.5" step="0.1" /></label>
        <label>页边距（mm）<input v-model.number="model.layout.marginMm" aria-label="页边距" type="number" min="16" max="20" step="0.5" /></label>
        <label>行距倍数<input v-model.number="model.layout.lineHeight" aria-label="行距倍数" type="number" min="1.12" max="1.22" step="0.01" /></label>
        <label>模块间距（pt）<input v-model.number="model.layout.sectionGapPt" aria-label="模块间距" type="number" min="6" max="10" step="0.5" /></label>
      </div>
      <p class="resume-hint">保存正文后可检查可用照片。移除照片后，请保存并更新预览以重新检查单页排版。</p>
      <button v-if="model.photo" type="button" class="resume-small danger" @click="model.photo = null">移除当前照片</button>
    </section>
  </div>
</template>
