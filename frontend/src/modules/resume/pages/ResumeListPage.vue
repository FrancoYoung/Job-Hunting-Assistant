<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useAccountSession } from '@/modules/account'
import '@/styles/hero-scenery.css'
import ResumeLibrary from '../components/ResumeLibrary.vue'
import ResumeCreation from '../components/ResumeCreation.vue'
import { listResumes, copyResume, deleteResume } from '../api/client'
import type { ResumeSummary } from '../api/types'
import { resumeCreationNavigation } from '../model/creationNavigation'
const router = useRouter(), account = useAccountSession()
const { creating, open: openCreation, close: closeCreation } = resumeCreationNavigation(router)
const items = ref<ResumeSummary[]>([])
const busy = ref(false), error = ref(''), deleteId = ref('')
const copies = new Map<string, string>()
async function run(action: () => Promise<void>) { busy.value = true; error.value = ''; try { await action() } catch (e) { error.value = e instanceof Error ? e.message : '操作失败，请重试。' } finally { busy.value = false } }
async function load() { await run(async () => { items.value = await listResumes() }) }
async function copy(item: ResumeSummary) { await run(async () => { if (!copies.has(item.id)) copies.set(item.id, crypto.randomUUID()); const value = await copyResume(item.id, item.revision, copies.get(item.id)!); copies.delete(item.id); await router.push({ path: '/resumes/editor', query: { id: value.id } }) }) }
async function remove(item: ResumeSummary) { if (deleteId.value !== item.id) { deleteId.value = item.id; return } await run(async () => { await deleteResume(item.id, item.revision); items.value = await listResumes(); deleteId.value = '' }) }
watch(account.epoch, () => { items.value = []; copies.clear(); if (creating.value) void closeCreation(); error.value = '' })
onMounted(() => { if (!creating.value) void load() })
watch(creating, value => { if (!value) void load() })
</script>
<template>
  <section v-if="creating" class="creation-page" aria-labelledby="creation-title">
    <header class="creation-cover">
      <div class="hero-scenery" aria-hidden="true"></div>
      <div class="creation-frame">
        <h1 id="creation-title">新建简历</h1>
        <p>从经历库中选择本次投递要展示的内容，再挑选一款简历模板。</p>
      </div>
    </header>
    <div class="creation-frame creation-body">
      <p v-if="error" role="alert" class="error">{{ error }}</p>
      <p v-if="busy" role="status" class="muted">正在处理…</p>
      <ResumeCreation />
    </div>
  </section>
  <ResumeLibrary v-else :key="account.epoch.value" :items="items" :busy="busy" :error="error" :delete-id="deleteId" @create="openCreation" @refresh="load" @copy="copy" @remove="remove" @cancel-delete="deleteId = ''" />
</template>
<style scoped>
.creation-page {
  min-height: calc(100vh - 110px);
  padding-bottom: 32px;
  background: linear-gradient(138deg, #e1edfc, #f2f7ff 60%, #eaf2fc);
  color: #172f4a;
  font-family: var(--jh-sans);
}
.creation-frame { width: min(92%, 1360px); margin-inline: auto; }
.creation-cover { position: relative; isolation: isolate; padding: 22px 0 30px; border-bottom: 1px solid white; }
.creation-cover h1 { margin: 0; font-size: clamp(40px, 3.4vw, 52px); letter-spacing: -.05em; line-height: 1.2; }
.creation-cover p { margin: 10px 0 0; color: #415b76; font-size: 15px; line-height: 1.7; }
.creation-body { padding-top: 20px; }
.creation-body > p { margin: 0 0 16px; font-size: 14px; color: #455f7a; }
.creation-body > .error { color: #933e39; }
</style>
