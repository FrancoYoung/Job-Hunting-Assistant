<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { useAccountAvatar } from '../avatar'
import { useAccountSession } from '../session'
import AccountAvatar from './AccountAvatar.vue'
const session = useAccountSession(), avatar = useAccountAvatar()
const { busy, error, hasImage } = avatar
const input = ref<HTMLInputElement | null>(null), message = ref('')
watch(session.epoch, () => { message.value = '' })
onMounted(() => { void avatar.load() })
async function choose(event: Event) {
  const field = event.target as HTMLInputElement, file = field.files?.[0]
  field.value = ''; message.value = ''
  if (file && await avatar.upload(file)) message.value = '头像已保存到账号。'
}
async function reset() { message.value = ''; if (await avatar.clear()) message.value = '已恢复默认头像。' }
</script>
<template>
  <section class="avatar-settings" aria-labelledby="avatar-settings-title">
    <h3 id="avatar-settings-title">头像</h3>
    <div class="avatar-row"><AccountAvatar :username="session.user.value?.username ?? ''" large /><div><p>未上传头像时显示用户名首字符。</p><div class="avatar-actions"><button type="button" class="primary-button" :disabled="busy || Boolean(session.busy.value)" @click="input?.click()">{{ busy ? '保存中…' : '上传头像' }}</button><button v-if="hasImage" type="button" class="reset" :disabled="busy || Boolean(session.busy.value)" @click="reset">恢复默认头像</button></div></div></div>
    <input ref="input" type="file" accept="image/png,image/jpeg" aria-label="选择头像图片" hidden @change="choose">
    <p class="hint">支持 PNG、JPG，最大 2 MB、边长不超过 4096 像素。图片将居中裁剪为正方形，保存后以圆形展示。</p>
    <p v-if="error" class="error" role="alert">{{ error }} <button type="button" class="reset" @click="avatar.load(true)">重新加载</button></p>
    <p v-if="message" class="success" role="status">{{ message }}</p>
  </section>
</template>
<style scoped>
.avatar-settings { margin-top: 24px; }h3 { font-size: 18px; }.avatar-row { display: flex; align-items: center; flex-wrap: wrap; gap: 18px; }p { font-size: 13px; color: #64777e; }.avatar-actions { display: flex; flex-wrap: wrap; gap: 10px; }.hint { margin-top: 14px; }.error { color: #983831; }.success { color: #17654e; }.reset { border: 1px solid #b8cdce; padding: 8px 12px; border-radius: 7px; color: #24565a; background: white; }
</style>
