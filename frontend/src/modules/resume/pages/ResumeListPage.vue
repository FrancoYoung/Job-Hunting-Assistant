<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useAccountSession } from '@/modules/account'
import ResumeLayout from '../components/ResumeLayout.vue'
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
  <ResumeLayout v-if="creating"><template #title>新建简历</template><template #description>选择经历与模板，一次创建完整简历。之后的编辑会自动保存。</template>
    <p v-if="error" role="alert" class="error">{{ error }}</p><p v-if="busy" role="status" class="muted">正在处理…</p>
    <ResumeCreation />
  </ResumeLayout>
  <ResumeLibrary v-else :key="account.epoch.value" :items="items" :busy="busy" :error="error" :delete-id="deleteId" @create="openCreation" @refresh="load" @copy="copy" @remove="remove" @cancel-delete="deleteId = ''" />
</template>
<style scoped src="../workspace.css"></style>
