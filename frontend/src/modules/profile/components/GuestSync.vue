<script setup lang="ts">
import { ref, watch } from 'vue'
import { useAccountSession } from '@/modules/account'
import { previewMigration, confirmMigration, saveProfile, loadProfile } from '../api/client'
import { useProfileDraft } from '../composables/useProfileDraft'
import { createAccountProfileSave } from '../composables/useAccountProfileSave'
import { createAccountProfileLoad } from '../composables/useAccountProfileLoad'
import ProfileDocumentPreview from './ProfileDocumentPreview.vue'
const account = useAccountSession()
const draft = useProfileDraft()
const { state } = draft
const { preview, busy, message, error, save, confirm, cancel } = createAccountProfileSave(draft,
  { preview: previewMigration, save: saveProfile, merge: confirmMigration },
  () => account.isAuthenticated.value ? account.epoch.value : null)
const strategy = ref<'MERGE' | 'REPLACE'>('REPLACE')
const reader = createAccountProfileLoad(draft, loadProfile, () => account.isAuthenticated.value ? account.epoch.value : null)
defineExpose({ readAccount: reader.inspect })
watch(account.epoch, cancel)
watch(account.epoch, reader.cancel)
watch(() => [state.document, state.document.revision, state.dirty, state.externalChanged], () => { preview.value = null; if (state.dirty) message.value = '' })
async function saveAccount() { strategy.value = 'REPLACE'; await save() }
</script>
<template>
  <div v-if="account.isAuthenticated.value">
    <h2>保存经历库</h2>
    <p class="small">保存到账号后，岗位匹配与简历可使用已确认经历。换了设备？可读取账号中保存的资料。</p>
    <div class="account-actions"><button type="button" class="primary-button" :disabled="busy || reader.busy.value || state.busy || state.externalChanged || !!reader.preview.value" @click="saveAccount">{{ busy ? '保存中…' : '保存到账号' }}</button><button type="button" class="secondary-button" :disabled="busy || reader.busy.value || state.busy || !!preview" @click="reader.inspect">{{ reader.busy.value ? '读取中…' : '读取账号经历' }}</button></div>
    <div v-if="reader.preview.value" class="note"><h3>核对账号中保存的经历</h3><ProfileDocumentPreview :document="reader.preview.value" label="账号资料" /><p class="small">载入将替换当前编辑内容。操作前会保留当前本机草稿；账号资料不会被修改。</p><div class="actions"><button class="primary-button" :disabled="reader.busy.value || busy || state.busy" @click="reader.confirm">将账号资料载入草稿</button><button class="secondary-button" :disabled="reader.busy.value" @click="reader.cancel">取消</button></div></div>
    <p v-if="reader.error.value" class="error" role="alert">{{ reader.error.value }}</p><p v-if="reader.message.value" class="success" role="status">{{ reader.message.value }}</p>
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
<style scoped>.account-actions{display:flex;gap:10px;flex-wrap:wrap}</style>
