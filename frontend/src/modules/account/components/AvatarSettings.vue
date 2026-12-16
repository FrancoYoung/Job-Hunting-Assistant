<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { useAccountAvatar } from '../avatar'
import { useAccountSession } from '../session'
import AccountAvatar from './AccountAvatar.vue'

const props = defineProps<{
  basicsConfirmed?: boolean
  profileName?: string | null
  city?: string | null
  phone?: string | null
  email?: string | null
}>()

const session = useAccountSession()
const avatar = useAccountAvatar()
const { user } = session
const { busy, error, hasImage } = avatar
const disabled = computed(() => busy.value || Boolean(session.busy.value))
const input = ref<HTMLInputElement | null>(null)
const message = ref('')
const managingAvatar = ref(false)
const name = computed(() => props.profileName?.trim() || user.value?.username || '')
watch(session.epoch, () => { message.value = ''; managingAvatar.value = false })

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
  <section v-if="user" class="avatar-settings account-glass-panel" aria-label="个人账户资料">
    <div class="identity-row">
      <AccountAvatar :username="name" large />
      <div class="identity">
        <h2 class="account-name">{{ name }}</h2>
        <ul class="identity-meta" aria-label="账户信息">
          <li>{{ user.role === 'ADMIN' ? '管理员账号' : '学生账号' }}</li>
          <li v-if="name !== user.username">用户名 {{ user.username }}</li>
          <li v-if="city">{{ city }}</li>
          <li v-if="basicsConfirmed === false && (profileName || city || phone || email)">基本信息待核对</li>
        </ul>
        <ul v-if="phone || email" class="contact-info" aria-label="联系方式">
          <li v-if="phone"><span>电话</span> {{ phone }}</li>
          <li v-if="email"><span>邮箱</span> {{ email }}</li>
        </ul>
      </div>
      <div class="identity-actions">
        <RouterLink :to="{ path: '/profile', query: { section: 'basics' } }">编辑资料</RouterLink>
        <button type="button" class="manage-avatar" aria-controls="avatar-manager" :aria-expanded="managingAvatar" @click="managingAvatar = !managingAvatar">管理头像</button>
      </div>
    </div>
    <div v-show="managingAvatar" id="avatar-manager" class="avatar-manager">
      <div class="avatar-actions">
        <button class="upload-avatar" type="button" :disabled="disabled" aria-describedby="avatar-file-help" @click="input?.click()">
          {{ busy ? '保存中…' : '上传头像' }}
        </button>
        <button v-if="hasImage" class="restore-avatar" type="button" :disabled="disabled" @click="reset">恢复默认头像</button>
        <input ref="input" hidden type="file" accept="image/png,image/jpeg" aria-label="选择头像图片" :disabled="disabled" @change="choose">
      </div>
      <p id="avatar-file-help" class="file-help">支持 PNG、JPG，最大 2 MB，边长不超过 4096 像素。上传后居中裁剪。</p>
    </div>
    <p v-if="error" class="avatar-feedback failure" role="alert">
      {{ error }} <button type="button" :disabled="disabled" @click="avatar.load(true)">重新加载</button>
    </p>
    <p v-else-if="message" class="avatar-feedback success" role="status">{{ message }}</p>
  </section>
</template>

<style scoped>
.avatar-settings {
  --account-surface: rgb(241 248 255 / 82%);
  min-width: 0;
  padding: 28px 30px;
  color: #182f49;
}
.identity-row { display: grid; grid-template-columns: auto minmax(0, 1fr) auto; gap: 20px; align-items: center; }
.identity-row :deep(.account-avatar.large) {
  width: 74px;
  height: 74px;
  border: 1px solid #ffffffed;
  background: linear-gradient(140deg, #f0f8ff, #b7d8f9);
  box-shadow: 0 0 0 1px #8eaccb91, inset 0 1px 2px #fff;
  color: #254e83;
  font: 650 31px/1 var(--jh-sans);
}
.account-name { margin: 0; font: 680 27px/1.25 var(--jh-sans); overflow-wrap: anywhere; }
.identity-meta, .contact-info {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 4px 0;
  padding: 0;
  margin: 9px 0 0;
  list-style: none;
  font-size: 13px;
  line-height: 1.5;
  color: #435a72;
}
.identity-meta li, .contact-info li { min-width: 0; overflow-wrap: anywhere; }
.identity-meta li + li::before { content: '·'; margin: 0 8px; color: #778ca2; }
.contact-info { gap: 4px 20px; margin-top: 5px; }
.contact-info span { color: #52677e; }
.identity-actions { align-self: start; display: grid; gap: 8px; justify-items: end; }
.identity-actions a, .avatar-settings button { font: 550 13px/1.5 var(--jh-sans); }
.identity-actions a, .restore-avatar, .avatar-feedback button { color: var(--account-accent, #245ab1); }
.identity-actions a { padding: 2px 0; text-decoration: none; }
.manage-avatar, .restore-avatar, .avatar-feedback button { padding: 2px 0; border: 0; background: transparent; }
.manage-avatar { color: #465e78; }
.identity-actions a:hover, .manage-avatar:hover, .restore-avatar:hover:not(:disabled), .avatar-feedback button:hover:not(:disabled) { text-decoration: underline; text-underline-offset: 3px; }
.avatar-settings :is(a, button):focus-visible { outline: 2px solid #2258b1; outline-offset: 3px; }
.avatar-settings button:disabled { opacity: .6; cursor: default; }
.avatar-manager { margin-top: 20px; padding-top: 16px; border-top: 1px solid #a9c2db88; }
.avatar-actions { display: flex; align-items: center; gap: 15px; }
.upload-avatar {
  padding: 5px 13px;
  color: #234d83;
  background: linear-gradient(#ffffffd9, #e4effcbf);
  border: 1px solid #9db6ce;
  border-radius: 7px;
  box-shadow: inset 0 1px #fff;
}
.upload-avatar:hover:not(:disabled) { background: #dcecff; }
.file-help { margin: 8px 0 0; color: #52677b; font-size: 12px; line-height: 1.6; }
.avatar-feedback { margin: 12px 0 0; font-size: 13px; line-height: 1.6; overflow-wrap: anywhere; }
.avatar-feedback button { margin-left: 6px; }
.failure { color: #a33730; }
.success { color: #246147; }
</style>
