<script setup lang="ts">
import { onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useFeatureLoginPrompt } from '../featureLoginPrompt'
import { useAccountSession } from '../session'
const prompt = useFeatureLoginPrompt(), session = useAccountSession(), router = useRouter()
const dialog = ref<HTMLDialogElement | null>(null)
function sync() {
  if (!dialog.value) return
  if (prompt.destination.value && !dialog.value.open) dialog.value.showModal()
  else if (!prompt.destination.value && dialog.value.open) dialog.value.close()
}
watch(prompt.destination, sync, { flush: 'post' })
watch(session.isAuthenticated, value => { if (value) prompt.close() })
onMounted(sync)
onUnmounted(() => dialog.value?.close())
async function login() {
  const destination = prompt.destination.value
  if (!destination) return
  prompt.close()
  await router.push({ name: 'AccountPage', query: { redirect: destination } })
}
</script>
<template>
  <dialog ref="dialog" aria-labelledby="feature-login-title" aria-describedby="feature-login-description" @cancel.prevent="prompt.close()">
    <h2 id="feature-login-title">登录后继续</h2>
    <p id="feature-login-description">{{ prompt.destination.value?.startsWith('/community') ? '社区讨论对登录用户开放。' :
      prompt.destination.value?.startsWith('/applications') ? '投递记录与面试日程仅对你本人可见。' : '个人经历、简历和 AI 对话都保存在你的账号中。' }}登录后会返回刚才选择的页面。</p>
    <div class="dialog-actions"><button type="button" class="cancel-button" autofocus @click="prompt.close()">取消</button><button type="button" class="primary-button" @click="login">去登录</button></div>
  </dialog>
</template>
<style scoped>
dialog { width: min(440px, calc(100vw - 40px)); padding: 28px; border: 1px solid var(--jh-line); border-radius: 12px; color: var(--jh-ink); box-shadow: 0 18px 60px rgb(25 48 72 / 15%); }
dialog::backdrop { background: rgb(28 50 72 / 30%); }
h2 { font: 650 26px/1.45 var(--jh-serif); margin: 0 0 12px; }p { color: var(--jh-muted); font-size: 14px; }
.dialog-actions { display: flex; justify-content: flex-end; gap: 12px; margin-top: 24px; }
.cancel-button { padding: 10px 17px; border: 1px solid #c9d9e5; background: white; color: var(--jh-accent); border-radius: 7px; }
</style>
