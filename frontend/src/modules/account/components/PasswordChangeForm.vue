<script setup lang="ts">
import { nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useAccountSession } from '../session'
import { validatePasswordChange } from '../validation'

const session = useAccountSession()
const form = ref<HTMLFormElement | null>(null)
const currentPassword = ref('')
const newPassword = ref('')
const confirmation = ref('')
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
  <section class="password-settings" aria-labelledby="password-settings-title">
    <header class="password-heading">
      <span class="lock-tile" aria-hidden="true"><i></i></span>
      <h2 id="password-settings-title">修改密码</h2>
    </header>
    <form ref="form" novalidate :aria-busy="session.busy.value === 'PASSWORD'" @submit.prevent="submit">
      <div class="password-fields">
        <div class="full-width">
          <label for="settings-current-password">当前密码</label>
          <input id="settings-current-password" v-model="currentPassword" type="password" autocomplete="current-password"
            required :disabled="Boolean(session.busy.value)" :aria-invalid="Boolean(errors.currentPassword)"
            :aria-describedby="errors.currentPassword ? 'current-password-error' : undefined">
          <p v-if="errors.currentPassword" id="current-password-error" class="field-error" role="alert">{{ errors.currentPassword }}</p>
        </div>
        <div>
          <label for="settings-new-password">新密码</label>
          <input id="settings-new-password" v-model="newPassword" type="password" autocomplete="new-password"
            required :disabled="Boolean(session.busy.value)" :aria-invalid="Boolean(errors.newPassword)"
            :aria-describedby="errors.newPassword ? 'new-password-help new-password-error' : 'new-password-help'">
          <p id="new-password-help" class="field-hint">12–128 个字符，支持粘贴和空格。</p>
          <p v-if="errors.newPassword" id="new-password-error" class="field-error" role="alert">{{ errors.newPassword }}</p>
        </div>
        <div>
          <label for="settings-confirm-password">确认新密码</label>
          <input id="settings-confirm-password" v-model="confirmation" type="password" autocomplete="new-password"
            required :disabled="Boolean(session.busy.value)" :aria-invalid="Boolean(errors.confirmation)"
            :aria-describedby="errors.confirmation ? 'confirm-new-password-error' : undefined">
          <p v-if="errors.confirmation" id="confirm-new-password-error" class="field-error" role="alert">{{ errors.confirmation }}</p>
        </div>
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
  padding: clamp(21px, 2vw, 30px);
  border: 1px solid #ffffffed;
  border-radius: 21px;
  background: linear-gradient(118deg, #ffffffd9, #f3f9ffcc);
  box-shadow: inset 0 1px 1px #fff, 0 6px 24px #547fba16;
  -webkit-backdrop-filter: blur(14px);
  backdrop-filter: blur(14px);
  color: #152e49;
}
.password-heading { display: flex; gap: 12px; align-items: center; margin-bottom: 22px; }
.password-heading h2 { margin: 0; font-size: 23px; line-height: 1.3; letter-spacing: -.04em; }
.lock-tile { display: grid; place-items: center; width: 36px; height: 36px; border: 1px solid #bdd7fb; border-radius: 11px; background: linear-gradient(145deg, #f9fdff, #deedff); color: #3570cf; }
.lock-tile i { position: relative; width: 15px; height: 11px; margin-top: 5px; border: 1.6px solid currentColor; border-radius: 3px; }
.lock-tile i::before { position: absolute; left: 2px; right: 2px; bottom: 100%; height: 7px; border: 1.6px solid currentColor; border-bottom: 0; border-radius: 6px 6px 0 0; content: ''; }
.lock-tile i::after { position: absolute; left: 50%; top: 2px; width: 2px; height: 4px; background: currentColor; border-radius: 2px; transform: translateX(-50%); content: ''; }
.password-fields { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px 20px; }
.full-width { grid-column: 1 / -1; }
label { display: block; margin: 0 0 7px; font-size: 14px; line-height: 1.5; font-weight: 600; }
input { width: 100%; height: 40px; padding: 7px 12px; border: 1px solid #c4d7ea; border-radius: 9px; background: #ffffffcf; color: #19364f; font: inherit; }
input:focus-visible { outline: 2px solid #5986d9; outline-offset: 1px; }
input[aria-invalid="true"] { border-color: #b45850; }
.field-hint, .field-error { margin: 6px 0 0; font-size: 12px; line-height: 1.5; }
.field-hint, .password-submit p { color: #4a627b; }
.field-error, .request-error { color: #963c35; }
.request-error { margin: 14px 0 0; padding: 10px 12px; border-radius: 9px; background: #fff1ef; font-size: 13px; line-height: 1.6; overflow-wrap: anywhere; }
.password-submit { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 12px; margin-top: 18px; border-top: 1px solid #d6e4f1; padding-top: 16px; }
.password-submit p { margin: 0; font-size: 13px; line-height: 1.6; }
.password-submit button { min-height: 40px; padding: 8px 15px; border: 1px solid #457cf8; border-radius: 10px; color: white; background: linear-gradient(#337aff, #1d53dc); box-shadow: inset 0 1px 1px #ffffff66, 0 2px 6px #4779c91f; font: 600 14px/1.5 var(--jh-sans); }
.password-submit button:hover:not(:disabled) { background: #1e52cf; }
.password-submit button:focus-visible { outline: 2px solid #3974d7; outline-offset: 3px; }
</style>
