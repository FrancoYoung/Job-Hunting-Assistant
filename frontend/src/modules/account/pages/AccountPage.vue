<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { ApiError } from '@/shared/api/http'
import { useAccountSession } from '../session'
import { validateCredentials, type CredentialErrors } from '../validation'
import { resolveAccountRedirect } from '../routeAccessPolicy'
import { isWorkflowId } from '../workflowReferences'
import { getContinuationCapabilities } from '../api/client'
import type { ContinuationCapabilities } from '../api/types'
import { resumePendingContinuation } from '../continuation'
import { readPendingContinuation, usePendingContinuation } from '../pendingContinuation'
import PasswordChangeForm from '../components/PasswordChangeForm.vue'
import AvatarSettings from '../components/AvatarSettings.vue'

const session = useAccountSession()
const { status, user, error, notice, busy, isAuthenticated, guestAvailable } = session
const route = useRoute()
const router = useRouter()
const mode = ref<'login' | 'register'>('login')
const username = ref('')
const password = ref('')
const confirmPassword = ref('')
const showPassword = ref(false)
const fieldErrors = ref<CredentialErrors>({})
const formError = ref('')
const formNotice = ref('')
const formElement = ref<HTMLFormElement | null>(null)
const continuationCapabilities = ref<ContinuationCapabilities | null>(null)
const capabilityError = ref('')
const pendingContinuation = usePendingContinuation()
const { pending } = pendingContinuation
const resuming = ref(false)
const pendingError = ref('')
let pendingTimer: ReturnType<typeof setInterval> | undefined
const isRegister = computed(() => mode.value === 'register')
const validIntentId = computed(() => isWorkflowId(route.query.intentId) ? route.query.intentId : null)
const formDisabled = computed(() => Boolean(busy.value) || status.value === 'LOADING' || status.value === 'ERROR')
const submitLabel = computed(() => {
  if (busy.value === 'GUEST') return '正在准备游客空间…'
  if (busy.value === 'LOGOUT') return '正在退出…'
  if (busy.value) return isRegister.value ? '正在注册…' : '正在登录…'
  return isRegister.value ? '注册并登录' : '登录'
})

function switchMode(next: 'login' | 'register'): void {
  if (busy.value) return
  mode.value = next
  password.value = ''
  confirmPassword.value = ''
  showPassword.value = false
  fieldErrors.value = {}
  formError.value = ''
  formNotice.value = ''
}

async function focusFirstError(): Promise<void> {
  await nextTick()
  formElement.value?.querySelector<HTMLInputElement>('[aria-invalid="true"]')?.focus()
}

function applyServerErrors(cause: ApiError): void {
  if (cause.code === 'USERNAME_TAKEN') fieldErrors.value.username = '这个用户名已被使用，请换一个。'
  if (cause.code !== 'VALIDATION_FAILED' || !cause.data || typeof cause.data !== 'object') return
  const fields = (cause.data as { fieldErrors?: unknown }).fieldErrors
  if (!fields || typeof fields !== 'object') return
  for (const name of ['username', 'password'] as const) {
    const message = (fields as Record<string, unknown>)[name]
    if (typeof message === 'string') fieldErrors.value[name] = message
    else if (Array.isArray(message) && typeof message[0] === 'string') fieldErrors.value[name] = message[0]
  }
}

function readableError(cause: unknown): string {
  if (!(cause instanceof ApiError)) return '操作未完成，请稍后重试。'
  if (cause.status === 501) return '账号服务暂不可用，请稍后重试。'
  if (cause.code === 'INVALID_CREDENTIALS') return '用户名或密码不正确，请检查后重试。'
  if (cause.code === 'CSRF_INVALID') return '安全令牌已更新，请再次点击提交。'
  if (cause.code === 'RATE_LIMITED' && cause.data && typeof cause.data === 'object') {
    const seconds = (cause.data as { retryAfterSeconds?: unknown }).retryAfterSeconds
    if (typeof seconds === 'number' && seconds > 0) return `尝试过于频繁，请 ${Math.ceil(seconds)} 秒后重试。`
  }
  return cause.message
}

async function submit(): Promise<void> {
  if (formDisabled.value) return
  formError.value = ''
  formNotice.value = ''
  session.clearNotice()
  const credentials = { username: username.value, password: password.value }
  fieldErrors.value = validateCredentials(credentials, isRegister.value ? confirmPassword.value : undefined)
  if (Object.keys(fieldErrors.value).length) { await focusFirstError(); return }
  try {
    const result = await (isRegister.value ? session.register(credentials) : session.login(credentials))
    password.value = ''
    confirmPassword.value = ''
    showPassword.value = false
    if (!result.authenticated) {
      switchMode('login')
      formNotice.value = '注册已完成，请登录后继续。'
      return
    }
    formNotice.value = isRegister.value ? '注册成功，已登录。' : '登录成功。'
    await continueToRequestedPage()
  } catch (cause) {
    if (cause instanceof ApiError) applyServerErrors(cause)
    formError.value = readableError(cause)
    await focusFirstError()
  }
}

async function continueToRequestedPage(): Promise<void> {
  if (route.query.intentId !== undefined) {
    if (!isWorkflowId(route.query.intentId)) { formError.value = '接续入口标识无效，请从岗位选择重新开始。'; return }
    await router.replace({ name: 'AccountContinuationPage', query: { intentId: route.query.intentId } })
    return
  }
  // Login restores identity only. The user confirms a fresh, server-validated intent separately.
  const waiting = readPendingContinuation()
  if (waiting?.ownerUserId === user.value?.userId) return
  const destination = resolveAccountRedirect(router, route.query.redirect, session)
  if (destination) await router.replace(destination)
}

async function confirmPending(): Promise<void> {
  if (resuming.value || busy.value) return
  resuming.value = true
  pendingError.value = ''
  try {
    const result = await resumePendingContinuation()
    await router.replace(result.location)
  } catch (cause) { pendingError.value = readableError(cause) }
  finally { resuming.value = false }
}

async function signOut(): Promise<void> {
  formError.value = ''
  formNotice.value = ''
  try { await session.logout(); formNotice.value = '已退出登录。' }
  catch (cause) { formError.value = readableError(cause) }
}

onMounted(() => {
  pendingContinuation.refresh()
  pendingTimer = setInterval(() => pendingContinuation.refresh(), 15_000)
  void session.initialize()
  void getContinuationCapabilities().then((value) => {
    if (!value || [value.ready, value.profileReady, value.targetReady].some((item) => typeof item !== 'boolean')) throw new Error('Invalid capabilities')
    continuationCapabilities.value = value
  }).catch(() => { capabilityError.value = '暂时无法查询资料接续能力，请稍后重试。' })
})
onBeforeUnmount(() => { password.value = ''; confirmPassword.value = ''; clearInterval(pendingTimer) })
</script>

<template>
  <section class="account-page">
    <span class="eyebrow">{{ isAuthenticated ? '账号与安全' : '账号与登录' }}</span>
    <h1>{{ isAuthenticated ? '账号设置' : '让你的经历走向合适的岗位' }}</h1>
    <p class="muted">{{ isAuthenticated ? '管理登录密码和账号会话。' : '整理经历、选择目标岗位，登录后继续生成与优化简历。' }}</p>

    <div class="account-grid">
      <div class="module-card account-card" :aria-busy="Boolean(busy) || status === 'LOADING'">
        <div v-if="pending && status !== 'LOADING' && status !== 'ERROR'" class="pending-continuation" aria-labelledby="pending-heading">
          <h2 id="pending-heading">恢复上次的经历与岗位选择</h2>
          <p class="muted">登录失效时已在当前标签页暂存必要引用，有效期为 30 分钟。登录原账号后，需要再次核对资料归属与版本。</p>
          <p v-if="!isAuthenticated" class="muted">请登录原账号。切换账号或主动退出会清除这些暂存引用。</p>
          <div class="account-actions">
            <button v-if="isAuthenticated && pending.ownerUserId === user?.userId" type="button" class="primary-button" :disabled="resuming || Boolean(busy)" @click="confirmPending">{{ resuming ? '正在重新核对…' : '重新核对并恢复接续入口' }}</button>
            <button type="button" class="secondary-button" :disabled="resuming" @click="pendingContinuation.discard()">放弃本次接续</button>
          </div>
          <p class="field-help">此操作只恢复接续入口。生成或保存简历仍需要你单独确认。</p>
        </div>
        <p v-if="pendingError" class="error-message" role="alert">{{ pendingError }}</p>
        <div v-if="status === 'LOADING'" class="state-panel" role="status" aria-live="polite">
          <h2>正在确认登录状态…</h2><p class="muted">请稍候。</p>
        </div>
        <div v-else-if="status === 'ERROR'" class="state-panel">
          <h2>暂时无法确认登录状态</h2>
          <p class="error-message" role="alert">{{ error?.message || '请求未完成，请重试。' }}</p>
          <div class="state-actions"><button class="primary-button" type="button" @click="session.retry()">重新连接</button><RouterLink class="secondary-link" to="/jobs">继续浏览岗位</RouterLink></div>
        </div>
        <div v-else-if="isAuthenticated && user" class="state-panel">
          <span class="signed-in-badge">已登录</span><h2 class="user-name">{{ user.username }}</h2>
          <p class="muted">{{ user.role === 'ADMIN' ? '管理员账号' : '学生账号' }}</p>
          <p v-if="route.query.reason === 'forbidden'" class="error-message" role="alert">当前账号无权访问管理页面。</p>
          <p v-if="guestAvailable" class="warning-message">登录前检测到游客空间。登录成功不代表资料已迁入，请通过接续入口核对。</p>
          <p v-if="route.query.intentId !== undefined && !validIntentId || route.query.reason === 'invalid-intent'" class="error-message" role="alert">接续入口标识无效，请从岗位选择重新开始。</p>
          <div class="account-actions">
            <RouterLink v-if="validIntentId" class="primary-link" :to="{ name: 'AccountContinuationPage', query: { intentId: validIntentId } }">继续核对接续资料</RouterLink>
            <RouterLink class="primary-link" to="/profile">继续填写经历</RouterLink>
            <RouterLink to="/jobs">查看岗位匹配</RouterLink>
            <RouterLink v-if="user.role === 'ADMIN'" to="/admin/users">用户管理</RouterLink>
          </div>
          <AvatarSettings />
          <PasswordChangeForm />
          <button class="secondary-button sign-out" type="button" :disabled="Boolean(busy)" @click="signOut">{{ busy === 'LOGOUT' ? '正在退出…' : '退出登录' }}</button>
        </div>
        <template v-else>
          <p v-if="status === 'EXPIRED'" class="warning-message" role="alert">登录已过期，请重新登录。之前的操作需要由你重新确认。</p>
          <p v-if="status === 'DISABLED'" class="error-message" role="alert">{{ error?.message || '账号暂不可用，请联系管理员。' }}</p>
          <p v-if="status === 'GUEST'" class="purpose-message">当前以游客身份浏览。个人经历、简历和 AI 工具需登录后使用。</p>
          <p v-if="validIntentId" class="purpose-message">登录后核对原经历资料和目标岗位的接续。</p>
          <p v-if="route.query.redirect" class="purpose-message">登录后返回原页面继续操作。</p>
          <div class="mode-switch" aria-label="选择登录或注册">
            <button type="button" :class="{ active: !isRegister }" :aria-pressed="!isRegister" :disabled="Boolean(busy)" @click="switchMode('login')">登录</button>
            <button type="button" :class="{ active: isRegister }" :aria-pressed="isRegister" :disabled="Boolean(busy)" @click="switchMode('register')">注册</button>
          </div>
          <form ref="formElement" novalidate @submit.prevent="submit">
            <div class="form-field">
              <label for="account-username">用户名</label>
              <input id="account-username" v-model="username" name="username" autocomplete="username" autocapitalize="none" spellcheck="false" required :disabled="formDisabled" :aria-invalid="Boolean(fieldErrors.username)" aria-describedby="username-help username-error" />
              <p id="username-help" class="field-help">4–32 位英文字母、数字或下划线，不区分大小写。</p>
              <p v-if="fieldErrors.username" id="username-error" class="field-error">{{ fieldErrors.username }}</p>
            </div>
            <div class="form-field">
              <label for="account-password">密码</label>
              <div class="password-input"><input id="account-password" v-model="password" name="password" :type="showPassword ? 'text' : 'password'" :autocomplete="isRegister ? 'new-password' : 'current-password'" required :disabled="formDisabled" :aria-invalid="Boolean(fieldErrors.password)" aria-describedby="password-help password-error" /><button type="button" :disabled="formDisabled" :aria-pressed="showPassword" aria-controls="account-password" @click="showPassword = !showPassword">{{ showPassword ? '隐藏' : '显示' }}</button></div>
              <p id="password-help" class="field-help">12–128 个字符，支持粘贴，可包含空格。</p>
              <p v-if="fieldErrors.password" id="password-error" class="field-error">{{ fieldErrors.password }}</p>
            </div>
            <div v-if="isRegister" class="form-field">
              <label for="account-confirm-password">确认密码</label>
              <input id="account-confirm-password" v-model="confirmPassword" name="confirmPassword" :type="showPassword ? 'text' : 'password'" autocomplete="new-password" required :disabled="formDisabled" :aria-invalid="Boolean(fieldErrors.confirmPassword)" aria-describedby="confirm-password-error" />
              <p v-if="fieldErrors.confirmPassword" id="confirm-password-error" class="field-error">{{ fieldErrors.confirmPassword }}</p>
            </div>
            <p v-if="formError" class="error-message" role="alert">{{ formError }}</p>
            <p v-if="formNotice" class="success-message" role="status">{{ formNotice }}</p>
            <button class="primary-button submit-button" type="submit" :disabled="formDisabled">{{ submitLabel }}</button>
          </form>
          <p class="guest-link"><RouterLink to="/jobs">先浏览岗位</RouterLink><span> · </span><RouterLink to="/jobs/recruitment">查看公司职位</RouterLink></p>
          <button v-if="status === 'GUEST'" class="secondary-button guest-sign-out" type="button" :disabled="Boolean(busy)" @click="signOut">{{ busy === 'LOGOUT' ? '正在退出…' : '退出游客' }}</button>
        </template>
        <p v-if="notice" class="warning-message" role="status">{{ notice }}</p>
        <p v-if="isAuthenticated && formNotice" class="success-message" role="status">{{ formNotice }}</p>
      </div>

      <aside class="module-card journey-card" aria-label="求职准备流程">
        <h2>从经历到一份新简历</h2>
        <ol><li>填写经历并自检</li><li>查看匹配岗位</li><li>为目标岗位生成简历</li><li>通过问答进一步优化</li><li>确认修改并导出</li></ol>
        <p class="muted">可以先浏览岗位方向和公司职位；登录后填写经历、创建简历并使用 AI 优化工具。</p>
        <p v-if="continuationCapabilities && !continuationCapabilities.ready" class="warning-message">游客资料自动接续暂不可用。你仍可正常登录；登录不会自动迁移游客资料。</p>
        <p v-if="capabilityError" class="warning-message">{{ capabilityError }}</p>
      </aside>
    </div>
  </section>
</template>

<style scoped>
.account-grid { display: grid; grid-template-columns: minmax(0, 520px) minmax(220px, 1fr); gap: 24px; align-items: start; }
.account-card { padding: 32px; } .journey-card { background: #eef6f3; border-color: #dceae4; }
.pending-continuation { border-bottom: 1px solid #dceae4; padding-bottom: 22px; margin-bottom: 24px; }
.journey-card ol { padding-left: 24px; margin: 24px 0; } .journey-card li { padding: 0 0 20px 8px; line-height: 1.6; }
.mode-switch { display: flex; gap: 8px; padding: 5px; background: #f0f5f4; border-radius: 8px; margin-bottom: 26px; }
.mode-switch button { flex: 1; padding: 11px; border: 0; background: transparent; color: #536f70; border-radius: 5px; }
.mode-switch button.active { background: #fff; color: #126c65; box-shadow: 0 1px 4px #102f3510; font-weight: 650; }
.form-field { margin-bottom: 24px; } label { display: block; font-size: 14px; font-weight: 650; margin-bottom: 9px; }
input { font: inherit; display: block; width: 100%; min-width: 0; padding: 12px; border: 1px solid #b8cdce; border-radius: 6px; background: #fff; }
input:focus-visible { outline: 3px solid #16746740; border-color: #167467; outline-offset: 1px; } input[aria-invalid="true"] { border-color: #b4443c; }
.password-input { display: flex; border: 1px solid #b8cdce; border-radius: 6px; } .password-input input { border: 0; }
.password-input button { flex-shrink: 0; border: 0; background: transparent; color: #126c65; font-size: 13px; padding: 0 14px; }
.field-help { font-size: 12px; color: #536c73; margin: 7px 0 0; } .field-error { font-size: 13px; color: #a7332c; margin: 7px 0 0; }
.submit-button { width: 100%; padding: 13px; } .guest-link { text-align: center; font-size: 13px; margin: 24px 0 0; }
.guest-sign-out { display: block; margin: 18px auto 0; }
.error-message, .warning-message, .success-message, .purpose-message { padding: 11px 13px; border-radius: 6px; font-size: 13px; line-height: 1.7; overflow-wrap: anywhere; }
.error-message { color: #983831; background: #fff0ed; } .warning-message { color: #71541d; background: #fff6df; }
.success-message { color: #17654e; background: #edf8f1; } .purpose-message { color: #17654e; background: #edf8f1; margin-top: 0; }
.signed-in-badge { display: inline-block; background: #e9f6ed; color: #17654e; padding: 5px 10px; font-size: 12px; border-radius: 20px; }
.user-name { margin: 18px 0 0; font-size: 23px; overflow-wrap: anywhere; } .account-actions { display: flex; flex-wrap: wrap; gap: 18px; align-items: center; margin: 24px 0; font-size: 14px; }
.state-actions { display: flex; flex-wrap: wrap; align-items: center; gap: 14px; margin-top: 18px; }
.secondary-link { display: inline-block; padding: 10px 15px; border: 1px solid #b8cdce; border-radius: 6px; color: #24474b; background: #fff; text-decoration: none; }
.primary-link { padding: 10px 15px; background: #167467; border-radius: 6px; color: #fff; text-decoration: none; }
.secondary-button { padding: 10px 15px; border: 1px solid #b8cdce; border-radius: 6px; color: #24474b; background: #fff; }
.state-panel h2 { margin-top: 0; } .state-panel .user-name { margin-top: 18px; }
@media(max-width: 1000px) { .account-grid { grid-template-columns: 1fr; } .account-card { padding: 24px; } .journey-card li { padding-bottom: 10px; } }
</style>
