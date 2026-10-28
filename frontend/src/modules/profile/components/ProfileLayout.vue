<script setup lang="ts">
import { nextTick, onMounted, onUnmounted, ref, shallowRef } from 'vue'
import { RouterLink, onBeforeRouteLeave } from 'vue-router'
import { useProfileDraft } from '../composables/useProfileDraft'
import { guestStorageKey } from '../domain/guest-storage'
const props = defineProps<{ title: string; description: string; pendingContent?: boolean }>()
const { state, inspectStorage } = useProfileDraft()
const leaveDialog = ref<HTMLDialogElement | null>(null)
const pendingLeave = shallowRef<((leave: boolean) => void) | null>(null)
function decideLeave(leave: boolean) {
  const resolve = pendingLeave.value; pendingLeave.value = null; leaveDialog.value?.close(); resolve?.(leave)
}
function leavingWouldLoseImport() { return props.pendingContent || state.busy }
onBeforeRouteLeave(to => {
  const leavingModule = !['/profile', '/profile/preferences', '/profile/import', '/profile/continuation'].includes(to.path)
  if (leavingWouldLoseImport() || (state.dirty && leavingModule))
    return new Promise<boolean>(resolve => {
      pendingLeave.value?.(false); pendingLeave.value = resolve
      void nextTick(() => leaveDialog.value?.showModal())
    })
  return true
})
function beforeUnload(event: BeforeUnloadEvent) {
  if (!state.dirty && !leavingWouldLoseImport()) return
  event.preventDefault(); event.returnValue = ''
}
function storageChanged(event: StorageEvent) { if (event.key === guestStorageKey || event.key === null) inspectStorage() }
onMounted(() => { inspectStorage(); window.addEventListener('storage', storageChanged); window.addEventListener('beforeunload', beforeUnload) })
onUnmounted(() => { decideLeave(false); window.removeEventListener('storage', storageChanged); window.removeEventListener('beforeunload', beforeUnload) })
</script>
<template>
  <section class="profile-workspace">
    <p class="eyebrow">个人资料 · 真实经历</p><h1>{{ title }}</h1><p class="muted">{{ description }}</p>
    <div class="profile-tabs" aria-label="个人资料页面">
      <RouterLink to="/profile" exact-active-class="selected">经历库</RouterLink>
      <RouterLink to="/profile/import" exact-active-class="selected">导入核对</RouterLink>
      <RouterLink to="/profile/preferences" exact-active-class="selected">求职偏好</RouterLink>
      <RouterLink to="/profile/continuation" exact-active-class="selected">登录资料接续</RouterLink>
    </div>
    <p v-if="state.externalChanged" class="error" role="alert">本机草稿已在其他页面更新或清除。当前页面内容仍保留，请先导出备份，再到经历库重新读取；保存旧修订不会覆盖新资料。</p>
    <slot />
    <dialog ref="leaveDialog" aria-labelledby="profile-leave-title" @cancel.prevent="decideLeave(false)">
      <h2 id="profile-leave-title">仍有未保存的内容</h2>
      <p>页面上还有未保存修改、未导入的文字或正在处理的操作。可以先留在此页保存或导出备份。</p>
      <div class="actions"><button type="button" class="secondary-button" autofocus @click="decideLeave(false)">留在此页</button><button type="button" class="danger-button" @click="decideLeave(true)">离开此页</button></div>
    </dialog>
  </section>
</template>
<style scoped>
.profile-tabs { display: flex; gap: 10px; flex-wrap: wrap; margin: 24px 0; }
dialog { max-width: min(520px, 90vw); border: 1px solid #b7cccc; border-radius: 12px; padding: 24px; color: #172b36; line-height: 1.8; }
dialog::backdrop { background: rgb(18 42 48 / 45%); }
.profile-tabs a { text-decoration: none; padding: 10px 18px; border: 1px solid #cbdcd9; border-radius: 8px; background: white; }
.profile-tabs a.selected { background: #167467; color: white; border-color: #167467; }
.profile-workspace :deep(.card) { background: white; border: 1px solid #dce6e8; border-radius: 12px; padding: 24px; margin: 20px 0; }
.profile-workspace :deep(.grid) { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 18px; }
.profile-workspace :deep(label) { display: flex; flex-direction: column; gap: 8px; font-size: 14px; }
.profile-workspace :deep(input:not([type=checkbox]):not([type=radio])), .profile-workspace :deep(select), .profile-workspace :deep(textarea) { width: 100%; font: inherit; padding: 10px 12px; border: 1px solid #a8bfc1; border-radius: 7px; color: #172b36; background: white; }
.profile-workspace :deep(textarea) { resize: vertical; line-height: 1.7; }
.profile-workspace :deep(input:focus-visible), .profile-workspace :deep(textarea:focus-visible), .profile-workspace :deep(select:focus-visible) { outline: 3px solid #eab44b; outline-offset: 2px; }
.profile-workspace :deep(.full) { grid-column: 1 / -1; }
.profile-workspace :deep(.actions) { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; margin: 18px 0 0; }
.profile-workspace :deep(.secondary-button) { border: 1px solid #b7cccc; background: white; padding: 9px 14px; border-radius: 7px; color: #174e50; }
.profile-workspace :deep(.danger-button) { border: 1px solid #dfa59c; background: #fff8f6; padding: 9px 14px; border-radius: 7px; color: #9f352d; }
.profile-workspace :deep(.check) { display: flex; flex-direction: row; align-items: center; gap: 10px; margin: 18px 0 0; line-height: 1.6; }
.profile-workspace :deep(.note) { padding: 14px 18px; border-radius: 8px; background: #eef5f4; line-height: 1.8; color: #365b5c; }
.profile-workspace :deep(.error) { padding: 14px 18px; border-radius: 8px; background: #fff0ed; color: #9f352d; }
.profile-workspace :deep(.success) { color: #126c65; }
.profile-workspace :deep(.small) { font-size: 13px; color: #596f77; line-height: 1.8; }
.profile-workspace :deep(pre) { white-space: pre-wrap; overflow-wrap: anywhere; font-family: inherit; line-height: 1.8; background: #f5f8f8; padding: 16px; border-radius: 8px; }
@media (max-width: 600px) { .profile-workspace :deep(.grid) { grid-template-columns: 1fr; } .profile-workspace :deep(.card) { padding: 18px; } }
</style>
