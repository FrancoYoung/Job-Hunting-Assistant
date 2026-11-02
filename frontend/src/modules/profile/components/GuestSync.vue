<script setup lang="ts">
import { ref, watch } from 'vue'
import { useAccountSession } from '@/modules/account'
import { previewMigration, confirmMigration, saveProfile } from '../api/client'
import { useProfileDraft } from '../composables/useProfileDraft'
import { createAccountProfileSave } from '../composables/useAccountProfileSave'
import ProfileDocumentPreview from './ProfileDocumentPreview.vue'
const account = useAccountSession()
const draft = useProfileDraft()
const { state } = draft
const { preview, busy, message, error, save, confirm, cancel } = createAccountProfileSave(draft,
  { preview: previewMigration, save: saveProfile, merge: confirmMigration },
  () => account.isAuthenticated.value ? account.epoch.value : null)
const strategy = ref<'MERGE' | 'REPLACE'>('REPLACE')
watch(account.epoch, cancel)
watch(() => [state.document, state.document.revision, state.dirty, state.externalChanged], () => { preview.value = null; if (state.dirty) message.value = '' })
async function saveAccount() { strategy.value = 'REPLACE'; await save() }
</script>
<template>
  <div v-if="account.isAuthenticated.value">
    <h2>保存个人资料</h2>
    <p class="small">保存到账号后，岗位匹配和简历工作台才能使用这些已确认资料。保存时会先保留一份本机备份；账号已有资料时，先核对再确认。</p>
    <button type="button" class="primary-button" :disabled="busy || state.busy || state.externalChanged" @click="saveAccount">{{ busy ? '保存中…' : '保存到账号' }}</button>
    <div v-if="preview" class="note" role="region" aria-label="核对账号资料">
      <p>账号已有修订 {{ preview.account.revision }}，共 {{ preview.account.experiences.length }} 条经历。请核对本次 {{ preview.guest.experiences.length }} 条经历及保存方式。</p>
      <details><summary>查看账号已有资料</summary><ProfileDocumentPreview :document="preview.account" label="账号已有资料" /></details>
      <label class="check"><input v-model="strategy" type="radio" value="REPLACE">将当前表单保存为账号资料（替换当前资料，历史修订保留）</label>
      <label class="check"><input v-model="strategy" type="radio" value="MERGE">保留账号基本信息和偏好，只合并新增经历</label>
      <div class="actions"><button type="button" class="primary-button" :disabled="busy || state.busy || state.dirty || state.externalChanged" @click="confirm(strategy)">确认保存到账号</button><button type="button" class="secondary-button" :disabled="busy" @click="cancel">取消</button></div>
    </div>
    <p v-if="error" class="error" role="alert">{{ error }}</p><p v-if="message" class="success" role="status">{{ message }}</p>
  </div>
</template>
