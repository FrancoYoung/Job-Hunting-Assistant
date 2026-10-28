<script setup lang="ts">
import { ref, watch } from 'vue'
import { ApiError } from '@/shared/api/http'
import { previewMigration, confirmMigration } from '../api/client'
import type { MigrationPreview } from '../api/types'
import { useProfileDraft } from '../composables/useProfileDraft'
import ProfileDocumentPreview from './ProfileDocumentPreview.vue'
const { state, copy } = useProfileDraft()
const preview = ref<MigrationPreview | null>(null)
const strategy = ref<'MERGE' | 'REPLACE'>('MERGE')
const busy = ref(false)
const message = ref('')
const error = ref('')
watch(() => [state.document.profileId, state.document.revision, state.dirty, state.externalChanged], () => { preview.value = null })
function failure(e: unknown) {
  if (e instanceof ApiError && [401, 403, 501].includes(e.status)) return '账号同步暂不可用。请完成登录后重试；本机草稿仍保留。'
  return e instanceof Error ? e.message : '同步失败，请重试。'
}
async function inspect() {
  error.value = ''; message.value = ''; busy.value = true; preview.value = null
  try {
    const draft = copy()
    const result = await previewMigration(draft)
    if (state.dirty || state.externalChanged || state.document.profileId !== draft.profileId || state.document.revision !== draft.revision)
      throw new Error('草稿已经变化，请保存并重新预览。')
    preview.value = result; strategy.value = 'MERGE'
  }
  catch (e) { error.value = failure(e) }
  finally { busy.value = false }
}
async function sync() {
  if (!preview.value) return
  busy.value = true; error.value = ''
  try {
    const guest = preview.value.guest
    const saved = await confirmMigration({ draft: guest, expectedRevision: preview.value.account.revision, strategy: strategy.value,
      idempotencyKey: `guest:${guest.profileId}:${guest.revision}` })
    message.value = `已同步到账号 · 修订 ${saved.revision}。本机草稿保留，重复同步不会重复创建。`; preview.value = null
  } catch (e) { error.value = failure(e) }
  finally { busy.value = false }
}
</script>
<template>
  <div class="card">
    <h2>本机草稿手工同步</h2><p class="small">先保存本机草稿，再预览与已登录账号的差异并确认同步。登录前准备的服务器资料请到专用接续页面核对。</p>
    <button class="secondary-button" :disabled="busy || state.busy || state.dirty || state.externalChanged || !state.saved" @click="inspect">{{ busy ? '处理中…' : '预览账号同步' }}</button>
    <div v-if="preview" class="note">
      <p>本次同步本机修订 {{ preview.guest.revision }}，共 {{ preview.guest.experiences.length }} 条经历。</p>
      <template v-if="preview.conflict">
        <p>账号已有修订 {{ preview.account.revision }}，共 {{ preview.account.experiences.length }} 条经历，姓名：{{ preview.account.basics.name || '未填写' }}。</p>
        <details><summary>查看账号已有资料</summary><ProfileDocumentPreview :document="preview.account" label="账号已有资料" /></details>
        <label class="check"><input v-model="strategy" type="radio" value="MERGE">保留账号基本信息和偏好，只合并新增经历</label>
        <label class="check"><input v-model="strategy" type="radio" value="REPLACE">用本机资料替换账号当前资料（历史修订保留）</label>
      </template>
      <p v-else>账号尚无已保存资料，将建立新档案。</p>
      <div class="actions"><button class="primary-button" :disabled="busy || state.busy || state.dirty || state.externalChanged || state.document.profileId !== preview.guest.profileId || state.document.revision !== preview.guest.revision" @click="sync">确认同步</button><button class="secondary-button" :disabled="busy" @click="preview = null">取消</button></div>
    </div>
    <p v-if="error" class="error" role="alert">{{ error }}</p><p v-if="message" class="success" role="status">{{ message }}</p>
  </div>
</template>
