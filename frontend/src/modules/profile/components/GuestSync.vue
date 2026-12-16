<script setup lang="ts">
import { ref, watch } from 'vue'
import { useAccountSession } from '@/modules/account'
import { useProfileDraft } from '../composables/useProfileDraft'
import { useProfileSync } from '../composables/useProfileSync'
import ProfileDocumentPreview from './ProfileDocumentPreview.vue'
const account = useAccountSession()
const draft = useProfileDraft()
const { state } = draft
const sync = useProfileSync()
const { preview, busy, message, error, save, confirm, cancel, reader, synced, loading, needsReview } = sync
const strategy = ref<'MERGE' | 'REPLACE'>('REPLACE')
defineExpose({ readAccount: reader.inspect })
watch(() => [state.document, state.document.revision, state.dirty, state.externalChanged], () => { preview.value = null; if (state.dirty) message.value = '' })
async function saveAccount() { strategy.value = 'REPLACE'; await save() }
</script>
<template>
  <div v-if="account.isAuthenticated.value" id="profile-sync" class="sync-panel">
    <div class="sync-summary"><div><strong role="status" aria-live="polite">{{ loading ? '正在读取经历库…' : busy ? '正在保存到账号…' : error ? '保存尚未完成' : preview ? '有两份资料需要核对' : synced ? '已保存到账号' : needsReview ? '本机与账号资料不同，请先核对' : '有修改待保存' }}</strong><span class="small">完成经历编辑、修改基本信息或偏好后自动保存；已确认经历可直接用于简历。</span></div><div class="account-actions"><button v-if="error" type="button" class="secondary-button" :disabled="loading || busy || state.externalChanged" @click="saveAccount">重试保存</button><details class="save-options"><summary>保存与恢复</summary><div class="save-menu"><button type="button" class="secondary-button" :disabled="loading || busy || reader.busy.value || state.busy || state.externalChanged || !!reader.preview.value" @click="saveAccount">{{ needsReview ? '核对并保存' : '立即保存' }}</button><button type="button" class="text-button" :disabled="loading || busy || reader.busy.value || state.busy || !!preview" @click="reader.inspect">{{ reader.busy.value ? '读取中…' : '从账号重新载入' }}</button></div></details></div></div>
    <div v-if="reader.preview.value" class="note"><h3>核对账号中保存的经历</h3><ProfileDocumentPreview :document="reader.preview.value" label="账号资料" /><p class="small">载入将替换当前编辑内容，并自动保存为本机副本。需要保留当前内容时，请先导出备份；账号资料不会被修改。</p><div class="actions"><button class="primary-button" :disabled="reader.busy.value || busy || state.busy" @click="reader.confirm">载入账号资料</button><button class="secondary-button" @click="draft.download">导出当前内容</button><button class="secondary-button" :disabled="reader.busy.value" @click="reader.cancel">取消</button></div></div>
    <p v-if="reader.error.value" class="error" role="alert">{{ reader.error.value }}</p><p v-if="reader.message.value" class="success" role="status">{{ reader.message.value }}</p>
    <div v-if="preview" class="note" role="region" aria-label="核对账号资料">
      <p>账号保存了 {{ preview.account.experiences.length }} 条经历，当前表单有 {{ preview.guest.experiences.length }} 条。请核对后选择保存方式。</p>
      <details><summary>查看账号已有资料</summary><ProfileDocumentPreview :document="preview.account" label="账号已有资料" /></details>
      <label class="check"><input v-model="strategy" type="radio" value="REPLACE">将当前表单保存为账号资料（替换当前资料，历史修订保留）</label>
      <label class="check"><input v-model="strategy" type="radio" value="MERGE">保留账号基本信息和偏好，只合并新增经历</label>
      <div class="actions"><button type="button" class="primary-button" :disabled="busy || state.busy || state.dirty || state.externalChanged" @click="confirm(strategy)">确认保存到账号</button><button type="button" class="secondary-button" :disabled="busy" @click="cancel">取消</button></div>
    </div>
    <p v-if="needsReview && !preview" class="small">这份本机草稿与账号内容不同。请展开“保存与恢复”核对保存，或重新载入账号资料。</p>
    <p v-if="error" class="error" role="alert">{{ error }}</p><p v-if="message && !synced" class="success" role="status">{{ message }}</p>
  </div>
</template>
<style scoped>
.sync-panel { margin-top: 12px; padding: 11px 15px; border: 1px solid var(--jh-line); border-radius: 7px; background: #f8fbfd; }
.sync-summary, .account-actions { display: flex; gap: 12px; align-items: center; justify-content: space-between; flex-wrap: wrap; }
.sync-summary strong { font-size: 13px; color: var(--jh-ink); }
.sync-summary .small { margin-left: 10px; color: var(--jh-muted); font-size: 12px; }
.save-options summary { cursor: pointer; padding: 4px 0; font-size: 12px; color: var(--jh-accent); }
.save-menu { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; padding: 10px 0; }
.text-button { border: 0; background: transparent; color: var(--jh-accent); cursor: pointer; }
</style>
