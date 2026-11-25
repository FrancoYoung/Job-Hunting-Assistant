<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useAccountAvatar } from '../avatar'
import { useAccountSession } from '../session'
import AccountAvatar from './AccountAvatar.vue'

const session = useAccountSession()
const avatar = useAccountAvatar()
const { user } = session
const { busy, error, hasImage } = avatar
const disabled = computed(() => busy.value || Boolean(session.busy.value))
const input = ref<HTMLInputElement | null>(null)
const message = ref('')
watch(session.epoch, () => { message.value = '' })

async function choose(event: Event) {
  const field = event.target as HTMLInputElement
  const file = field.files?.[0]
  field.value = ''
  if (!file || disabled.value) return
  message.value = ''
  if (await avatar.upload(file)) message.value = '头像已保存到账号。'
}

async function reset() {
  message.value = ''
  if (await avatar.clear()) message.value = '已恢复默认头像。'
}
</script>

<template>
  <section v-if="user" class="avatar-settings" aria-label="账号资料与头像">
    <div class="identity-row">
      <AccountAvatar :username="user.username" large />
      <div class="identity">
        <p class="account-role">{{ user.role === 'ADMIN' ? '管理员账号' : '学生账号' }}</p>
        <h2 class="account-name">{{ user.username }}</h2>
        <div class="avatar-actions">
          <button class="upload-avatar" type="button" :disabled="disabled" aria-describedby="avatar-file-help" @click="input?.click()">
            {{ busy ? '保存中…' : '上传头像' }}
          </button>
          <button v-if="hasImage" class="restore-avatar" type="button" :disabled="disabled" @click="reset">恢复默认头像</button>
        </div>
      </div>
    </div>
    <input ref="input" hidden type="file" accept="image/png,image/jpeg" aria-label="选择头像图片" :disabled="disabled" @change="choose">
    <p id="avatar-file-help" class="file-help">PNG、JPG，最大 2 MB，边长不超过 4096 像素。头像将居中裁剪。</p>
    <p v-if="error" class="avatar-feedback failure" role="alert">
      {{ error }} <button type="button" :disabled="disabled" @click="avatar.load(true)">重新加载</button>
    </p>
    <p v-else-if="message" class="avatar-feedback success" role="status">{{ message }}</p>
  </section>
</template>

<style scoped>
.avatar-settings {
  min-width: 0;
  padding: 20px 23px 15px;
  border: 1px solid #ffffffeb;
  border-radius: 22px;
  background: linear-gradient(115deg, #ffffffcc, #eef7ff94);
  box-shadow: inset 0 1px 1px #fff, 0 5px 20px #547fa51a;
  -webkit-backdrop-filter: blur(15px);
  backdrop-filter: blur(15px);
}
.identity-row { display: flex; gap: 18px; align-items: center; }
.identity-row :deep(.account-avatar.large) {
  width: 74px;
  height: 74px;
  border: 2px solid white;
  background: linear-gradient(145deg, #f9fdff, #d3e8ff 58%, #b4d3fe);
  box-shadow: 0 0 0 1px #b7d2ef, 0 4px 12px #4e7ba61a;
  color: #20549a;
  font: 600 32px/1 var(--jh-sans);
}
.identity { min-width: 0; }
.account-role { color: #48647e; margin: 0 0 2px; font-size: 13px; line-height: 1.4; }
.account-name { margin: 0; color: #142e49; font-size: clamp(20px, 1.7vw, 26px); line-height: 1.25; font-weight: 650; overflow-wrap: anywhere; }
.avatar-actions { display: flex; flex-wrap: wrap; align-items: center; gap: 6px 12px; margin-top: 9px; }
.avatar-settings button { font: 550 13px/1.4 var(--jh-sans); }
.upload-avatar {
  padding: 6px 14px;
  border: 1px solid #5482ef;
  border-radius: 9px;
  background: linear-gradient(#367af8, #2258da);
  box-shadow: inset 0 1px 0 #ffffff4d;
  color: white;
}
.upload-avatar:hover:not(:disabled) { background: #1d53cc; }
.restore-avatar, .avatar-feedback button { padding: 5px 2px; border: 0; background: transparent; color: #1c50bd; }
.restore-avatar:hover:not(:disabled), .avatar-feedback button:hover:not(:disabled) { text-decoration: underline; text-underline-offset: 3px; }
.avatar-settings button:focus-visible { outline: 3px solid #4277d4; outline-offset: 2px; }
.avatar-settings button:disabled { cursor: default; opacity: .65; }
.file-help { margin: 15px 0 0; padding-top: 11px; border-top: 1px solid #c4d8ea; color: #49627b; font-size: 12px; line-height: 1.6; }
.avatar-feedback { margin: 9px 0 0; font-size: 13px; line-height: 1.55; overflow-wrap: anywhere; }
.avatar-feedback button { margin-left: 5px; }
.failure { color: #98362f; }
.success { color: #265c70; }
</style>
