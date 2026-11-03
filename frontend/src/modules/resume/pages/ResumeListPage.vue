<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAccountSession } from '@/modules/account'
import ResumeLayout from '../components/ResumeLayout.vue'
import ResumeLibrary from '../components/ResumeLibrary.vue'
import TemplateGallery from '../components/TemplateGallery.vue'
import { listResumes, copyResume, deleteResume } from '../api/client'
import type { ResumeSummary } from '../api/types'
import { defaultDesign } from '../model/templates'
import { resumeCreationNavigation } from '../model/creationNavigation'
const route = useRoute(), router = useRouter(), account = useAccountSession()
const { creating, open: openCreation, close: closeCreation } = resumeCreationNavigation(router)
const items = ref<ResumeSummary[]>([])
const busy = ref(false), error = ref(''), deleteId = ref(''), design = ref(defaultDesign())
const copies = new Map<string, string>()
async function run(action: () => Promise<void>) { busy.value = true; error.value = ''; try { await action() } catch (e) { error.value = e instanceof Error ? e.message : '操作失败，请重试。' } finally { busy.value = false } }
async function load() { await run(async () => { items.value = await listResumes() }) }
async function enterWorkbench() {
  await router.push({ path: '/resumes/editor', query: {
    draft: '1', template: design.value.templateId,
    ...(typeof route.query.targetId === 'string' ? { targetId: route.query.targetId } : {}),
  } })
}
async function copy(item: ResumeSummary) { await run(async () => { if (!copies.has(item.id)) copies.set(item.id, crypto.randomUUID()); const value = await copyResume(item.id, item.revision, copies.get(item.id)!); copies.delete(item.id); await router.push({ path: '/resumes/editor', query: { id: value.id } }) }) }
async function remove(item: ResumeSummary) { if (deleteId.value !== item.id) { deleteId.value = item.id; return } await run(async () => { await deleteResume(item.id, item.revision); items.value = await listResumes(); deleteId.value = '' }) }
watch(account.epoch, () => { items.value = []; copies.clear(); if (creating.value) void closeCreation(); error.value = '' })
onMounted(() => { if (!creating.value) void load() })
watch(creating, value => { if (!value) void load() })
</script>
<template>
  <ResumeLayout v-if="creating"><template #title>新建简历</template>
    <p v-if="error" role="alert" class="error">{{ error }}</p><p v-if="busy" role="status" class="muted">正在处理…</p>
    <section class="creation-stack">
      <section class="card creation-gallery"><h2>选择你的简历样式</h2><p class="muted space-bottom">选择适合目标岗位的模板，之后可随时切换。</p><TemplateGallery v-model="design.templateId" :disabled="busy" catalog /></section>
      <div class="creation-submit"><p class="muted">先选择模板进入工作台，再补入经历。空白草稿不会保存到账号。</p><button class="primary" :disabled="busy" @click="enterWorkbench">使用此模板，进入工作台 →</button></div>
    </section>
  </ResumeLayout>
  <ResumeLibrary v-else :key="account.epoch.value" :items="items" :busy="busy" :error="error" :delete-id="deleteId" @create="openCreation" @refresh="load" @copy="copy" @remove="remove" @cancel-delete="deleteId = ''" />
</template>
<style scoped src="../workspace.css"></style>
<style scoped>
.creation-stack{display:flex;flex-direction:column;gap:24px}.creation-gallery{min-width:0}
.creation-submit{position:sticky;bottom:0;z-index:5;display:flex;align-items:center;justify-content:space-between;gap:20px;padding:18px 22px;border:1px solid #dce5de;border-radius:12px;background:#fff;box-shadow:0 -3px 12px #203c2b08}
.creation-submit p{margin:0}.creation-submit .primary{flex-shrink:0}
@media(max-width:600px){.creation-submit{flex-direction:column;align-items:stretch;gap:12px}.creation-submit .primary{width:100%}}
</style>
