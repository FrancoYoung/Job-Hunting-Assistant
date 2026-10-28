<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { useAccountSession } from '@/modules/account'
import { readServerGuestDraft, saveServerGuestDraft, prepareProfileLogin } from '../api/client'
import { useProfileDraft } from '../composables/useProfileDraft'
import { createServerGuestDraft } from '../domain/server-continuation'
import { saveLoginReceipt } from '../domain/login-receipt'
import ProfileDocumentPreview from './ProfileDocumentPreview.vue'

const emit = defineEmits<{ busy: [value: boolean] }>()
const session = useAccountSession()
const { state: local, copy } = useProfileDraft()
const confirmed = ref(false)
const isGuest = computed(() => session.status.value === 'GUEST')
const isUser = computed(() => session.isAuthenticated.value)
const model = createServerGuestDraft({
  read: readServerGuestDraft, save: saveServerGuestDraft, prepareLogin: prepareProfileLogin,
  local: () => ({ document: copy(), dirty: local.dirty, saved: local.saved, busy: local.busy, externalChanged: local.externalChanged }),
  identity: () => ({ status: session.status.value, epoch: session.epoch.value }),
  storeReceipt: receipt => saveLoginReceipt(sessionStorage, receipt),
})
const mayRead = computed(() => isGuest.value && !local.dirty && local.saved && !local.busy && !local.externalChanged && !model.state.busy)
watch(() => [local.document.profileId, local.document.revision, local.dirty, local.externalChanged], () => { model.invalidatePreview(); confirmed.value = false })
watch(() => [session.epoch.value, session.status.value], () => { model.reset(); confirmed.value = false })
watch(() => model.state.preview, () => { confirmed.value = false })
watch(() => model.state.busy, value => emit('busy', value))
onUnmounted(() => { model.reset(); emit('busy', false) })
</script>
<template>
  <section class="card" aria-labelledby="server-guest-title">
    <h2 id="server-guest-title">登录前保存到游客空间</h2>
    <template v-if="isGuest">
      <p class="small">先保存本机草稿，再读取服务器上的资料并确认上传。上传会保存简历内容到当前游客空间；本机草稿继续保留。</p>
      <button type="button" class="secondary-button" :disabled="!mayRead" @click="model.inspect">读取服务器草稿并预览</button>
      <p v-if="local.dirty || !local.saved" class="small">请先点击“保存本机草稿”，再准备登录接续。</p>
      <div v-if="model.state.preview" class="note">
        <p>本次上传本机修订 {{ model.state.preview.local.revision }}，共 {{ model.state.preview.local.experiences.length }} 条经历。</p>
        <p v-if="model.state.preview.server.revision > 0">服务器已有修订 {{ model.state.preview.server.revision }}，共 {{ model.state.preview.server.experiences.length }} 条经历；本次上传将替换该游客草稿。</p>
        <p v-else>服务器还没有保存草稿，本次将建立新的游客资料。</p>
        <details v-if="model.state.preview.server.revision > 0"><summary>查看服务器现有资料</summary><ProfileDocumentPreview :document="model.state.preview.server" label="服务器现有游客资料" /></details>
        <label class="check"><input v-model="confirmed" type="checkbox" :disabled="model.state.busy">我已核对服务器资料，确认上传本次草稿</label>
        <div class="actions"><button type="button" class="primary-button" :disabled="!confirmed || !mayRead" @click="model.upload(confirmed)">确认保存到游客空间</button><button type="button" class="secondary-button" :disabled="model.state.busy" @click="model.invalidatePreview">取消上传</button></div>
      </div>
      <div v-if="model.state.reference" class="note">
        <p>服务器草稿 ID：<code>{{ model.state.reference.draftId }}</code>；修订：<code>{{ model.state.reference.revision }}</code>。</p>
        <p>准备登录后，接续引用仅保存在当前标签页。迁移成功时，服务器草稿和该游客上传的 PDF 原件将归当前登录账号；本机草稿保留。</p>
        <button type="button" class="secondary-button" :disabled="model.state.busy || !mayRead" @click="model.prepareLogin">准备登录接续</button>
      </div>
      <p v-if="model.state.receiptExpiresAt" class="note">登录准备完成，有效至 {{ model.state.receiptExpiresAt }}。<RouterLink :to="{ name: 'AccountPage', query: { redirect: '/profile/continuation' } }">准备完成，去登录</RouterLink></p>
    </template>
    <template v-else-if="isUser">
      <p class="small">当前已登录账号：{{ session.user.value?.username }}。登录前在本标签页准备的资料，需要先核对来源和目标账号，再确认迁移方案。</p>
      <RouterLink to="/profile/continuation">继续登录前的资料</RouterLink>
    </template>
    <p v-else class="small">当前尚未确认游客身份。请先通过<RouterLink to="/account">账号页</RouterLink>进入游客模式；本机草稿保留。</p>
    <p v-if="model.state.busy" class="small" role="status">正在处理服务器草稿，请稍候…</p>
    <p v-if="model.state.error" class="error" role="alert">{{ model.state.error }}</p>
    <p v-if="model.state.message" class="success" role="status">{{ model.state.message }}</p>
    <p class="small">此流程只迁移经历资料。完整的岗位选择与简历生成接续仍需要相应模块就绪。</p>
  </section>
</template>
<style scoped>
code { overflow-wrap: anywhere; }
</style>
