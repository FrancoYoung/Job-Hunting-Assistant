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
    <h2 id="feature-login-title">登录后享用更多功能~</h2>
    <p id="feature-login-description">登录后可管理个人经历、创建简历并使用 AI 优化工具。</p>
    <div class="dialog-actions"><button type="button" class="cancel-button" autofocus @click="prompt.close()">取消</button><button type="button" class="primary-button" @click="login">去登录</button></div>
  </dialog>
</template>
<style scoped>
dialog { width: min(440px, calc(100vw - 40px)); padding: 28px; border: 1px solid #d4e2e1; border-radius: 14px; color: #172b36; box-shadow: 0 18px 60px rgb(16 47 53 / 18%); }
dialog::backdrop { background: rgb(16 47 53 / 38%); }
h2 { font-size: 21px; margin: 0 0 12px; }p { color: #64777e; font-size: 14px; }
.dialog-actions { display: flex; justify-content: flex-end; gap: 12px; margin-top: 24px; }
.cancel-button { padding: 10px 17px; border: 1px solid #b8cdce; background: white; color: #24565a; border-radius: 7px; }
</style>
