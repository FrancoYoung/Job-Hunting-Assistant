<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { useAccountSession } from '../session'
import { validatePasswordChange } from '../validation'
const session = useAccountSession()
const currentPassword = ref(''), newPassword = ref(''), confirmation = ref(''), error = ref('')
const errors = ref<ReturnType<typeof validatePasswordChange>>({})
function clear() { currentPassword.value = ''; newPassword.value = ''; confirmation.value = ''; error.value = ''; errors.value = {} }
watch(session.epoch, clear)
onBeforeUnmount(clear)
async function submit() {
  if (session.busy.value) return
  error.value = ''
  errors.value = validatePasswordChange(currentPassword.value, newPassword.value, confirmation.value)
  if (Object.keys(errors.value).length) return
  try { await session.changePassword(currentPassword.value, newPassword.value) }
  catch (cause) { error.value = cause instanceof Error ? cause.message : '修改未完成，请重试。' }
}
</script>
<template>
  <section class="password-settings" aria-labelledby="password-settings-title">
    <h3 id="password-settings-title">修改密码</h3>
    <p class="muted">请输入当前密码验证身份。修改成功后，所有已登录会话将失效，请使用新密码重新登录。</p>
    <form novalidate @submit.prevent="submit">
      <label for="settings-current-password">当前密码</label>
      <input id="settings-current-password" v-model="currentPassword" type="password" autocomplete="current-password" :disabled="Boolean(session.busy.value)" :aria-invalid="Boolean(errors.currentPassword)" aria-describedby="current-password-error">
      <p v-if="errors.currentPassword" id="current-password-error" class="error" role="alert">{{ errors.currentPassword }}</p>
      <label for="settings-new-password">新密码</label>
      <input id="settings-new-password" v-model="newPassword" type="password" autocomplete="new-password" :disabled="Boolean(session.busy.value)" :aria-invalid="Boolean(errors.newPassword)" aria-describedby="new-password-help new-password-error">
      <p id="new-password-help" class="muted">12–128 个字符，支持粘贴，空格会保留。</p>
      <p v-if="errors.newPassword" id="new-password-error" class="error" role="alert">{{ errors.newPassword }}</p>
      <label for="settings-confirm-password">确认新密码</label>
      <input id="settings-confirm-password" v-model="confirmation" type="password" autocomplete="new-password" :disabled="Boolean(session.busy.value)" :aria-invalid="Boolean(errors.confirmation)" aria-describedby="confirm-new-password-error">
      <p v-if="errors.confirmation" id="confirm-new-password-error" class="error" role="alert">{{ errors.confirmation }}</p>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <button type="submit" class="primary-button" :disabled="Boolean(session.busy.value)">{{ session.busy.value === 'PASSWORD' ? '正在修改…' : '修改密码并重新登录' }}</button>
    </form>
  </section>
</template>
<style scoped>
.password-settings { margin-top: 28px; padding-top: 20px; border-top: 1px solid #dee8e9; }
h3 { font-size: 18px; }label { display: block; margin: 18px 0 8px; font-size: 14px; }
input { width: 100%; padding: 12px; border: 1px solid #b8cdce; border-radius: 6px; font: inherit; }
p { font-size: 13px; }.error { color: #983831; }button { margin-top: 20px; }
</style>
