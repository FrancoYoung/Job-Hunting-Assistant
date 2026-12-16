<script setup lang="ts">
import { nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useAccountSession } from '../session'
import { validatePasswordChange } from '../validation'

const session = useAccountSession()
const form = ref<HTMLFormElement | null>(null)
const currentPassword = ref('')
const newPassword = ref('')
const confirmation = ref('')
const showPasswords = ref(false)
const error = ref('')
const errors = ref<ReturnType<typeof validatePasswordChange>>({})

function clear() {
  currentPassword.value = ''
  newPassword.value = ''
  confirmation.value = ''
  error.value = ''
  errors.value = {}
}
watch(session.epoch, clear)
onBeforeUnmount(clear)

async function submit() {
  if (session.busy.value) return
  error.value = ''
  errors.value = validatePasswordChange(currentPassword.value, newPassword.value, confirmation.value)
  if (Object.keys(errors.value).length) {
    await nextTick()
    form.value?.querySelector<HTMLInputElement>('input[aria-invalid="true"]')?.focus()
    return
  }
  try {
    await session.changePassword(currentPassword.value, newPassword.value)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '修改未完成，请重试。'
  }
}
</script>

<template>
  <section class="password-settings account-glass-panel" aria-labelledby="password-settings-title">
    <header class="password-heading">
      <h2 id="password-settings-title">修改密码</h2>
    </header>
    <form ref="form" novalidate :aria-busy="session.busy.value === 'PASSWORD'" @submit.prevent="submit">
      <div class="password-fields">
        <div>
          <label for="settings-current-password">当前密码</label>
          <input id="settings-current-password" v-model="currentPassword" :type="showPasswords ? 'text' : 'password'" autocomplete="current-password"
            required :disabled="Boolean(session.busy.value)" :aria-invalid="Boolean(errors.currentPassword)"
            :aria-describedby="errors.currentPassword ? 'current-password-error' : undefined">
          <p v-if="errors.currentPassword" id="current-password-error" class="field-error" role="alert">{{ errors.currentPassword }}</p>
        </div>
        <div>
          <label for="settings-new-password">新密码</label>
          <input id="settings-new-password" v-model="newPassword" :type="showPasswords ? 'text' : 'password'" autocomplete="new-password"
            required :disabled="Boolean(session.busy.value)" :aria-invalid="Boolean(errors.newPassword)"
            :aria-describedby="errors.newPassword ? 'new-password-help new-password-error' : 'new-password-help'">
          <p id="new-password-help" class="field-hint">12–128 个字符，支持粘贴和空格。</p>
          <p v-if="errors.newPassword" id="new-password-error" class="field-error" role="alert">{{ errors.newPassword }}</p>
        </div>
        <div>
          <label for="settings-confirm-password">确认新密码</label>
          <input id="settings-confirm-password" v-model="confirmation" :type="showPasswords ? 'text' : 'password'" autocomplete="new-password"
            required :disabled="Boolean(session.busy.value)" :aria-invalid="Boolean(errors.confirmation)"
            :aria-describedby="errors.confirmation ? 'confirm-new-password-error' : undefined">
          <p v-if="errors.confirmation" id="confirm-new-password-error" class="field-error" role="alert">{{ errors.confirmation }}</p>
        </div>
        <label class="show-toggle"><input v-model="showPasswords" type="checkbox">显示密码</label>
      </div>
      <p v-if="error" class="request-error" role="alert">{{ error }}</p>
      <footer class="password-submit">
        <p>修改成功后，所有已登录会话都会退出。</p>
        <button type="submit" :disabled="Boolean(session.busy.value)">
          {{ session.busy.value === 'PASSWORD' ? '正在修改…' : '修改密码并重新登录' }}
        </button>
      </footer>
    </form>
  </section>
</template>

<style scoped>
.password-settings {
  min-width: 0;
  padding: 26px 30px;
  color: #182f49;
}
.password-heading { margin-bottom: 23px; padding-bottom: 16px; border-bottom: 1px solid #a9c2db88; }
.password-heading h2 { margin: 0; font: 650 19px/1.4 var(--jh-sans); }
.password-fields { display: grid; gap: 19px; max-width: 570px; }
.password-fields > div { display: grid; grid-template-columns: 94px minmax(0, 1fr); align-items: baseline; }
label { padding-right: 10px; font-size: 14px; line-height: 1.5; font-weight: 550; }
input {
  min-width: 0;
  width: 100%;
  height: 40px;
  padding: 7px 12px;
  border: 1px solid #8fa6be;
  border-radius: 7px;
  background: #ffffffba;
  box-shadow: inset 0 1px 2px #244a7010;
  color: #172d41;
  font: inherit;
}
input:focus-visible { border-color: #3163ad; outline: 2px solid #346dc2; outline-offset: 1px; background: #fbfdff; }
input[aria-invalid="true"] { border-color: #ae463c; }
.field-hint, .field-error { grid-column: 2; margin: 5px 0 0; font-size: 12px; line-height: 1.5; }
.field-hint, .password-submit p { color: #465e75; }
.field-error, .request-error { color: #9d382f; }
.request-error { margin: 16px 0 0; padding: 10px 12px; border-radius: 5px; background: #fff1ee; font-size: 13px; line-height: 1.6; overflow-wrap: anywhere; }
.password-submit { display: grid; justify-items: start; gap: 12px; margin: 20px 0 0 94px; }
.show-toggle { display: inline-flex; align-items: center; gap: 8px; margin-left: 94px; font-size: 13px; font-weight: 450; color: #445e78; cursor: pointer; }
.show-toggle input { width: 15px; height: 15px; margin: 0; accent-color: #2155ab; }
.password-submit p { margin: 0; font-size: 13px; line-height: 1.65; }
.password-submit button {
  min-height: 39px;
  padding: 8px 17px;
  border: 1px solid #2151a7;
  border-radius: 7px;
  color: white;
  background: linear-gradient(#336bc5, #2155ab);
  box-shadow: inset 0 1px #ffffff38, 0 2px 5px #274d7c14;
  font: 600 14px/1.5 var(--jh-sans);
}
.password-submit button:hover:not(:disabled) { background: #194d9d; }
.password-submit button:focus-visible { outline: 2px solid #3974c2; outline-offset: 3px; }
.password-submit button:disabled { opacity: .6; cursor: default; }
</style>
