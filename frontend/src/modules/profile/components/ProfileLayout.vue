<script setup lang="ts">
import { nextTick, onMounted, onUnmounted, ref, shallowRef, watch } from 'vue'
import { useAccountSession } from '@/modules/account'
import GuestSync from './GuestSync.vue'
import { useProfileSync } from '../composables/useProfileSync'
import { RouterLink, onBeforeRouteLeave, useRoute } from 'vue-router'
import { useProfileDraft } from '../composables/useProfileDraft'
import { guestStorageKey } from '../domain/guest-storage'
import '@/styles/hero-scenery.css'
const props = defineProps<{ title: string; description: string; pendingContent?: boolean }>()
const { state, inspectStorage } = useProfileDraft()
const route = useRoute()
const account = useAccountSession(), sync = useProfileSync()
let saveTimer: ReturnType<typeof setTimeout> | undefined
watch(account.epoch, () => { void sync.initialize() }, { immediate: true })
watch(() => [state.dirty, JSON.stringify(state.document), sync.ready.value, sync.busy.value], () => {
  clearTimeout(saveTimer)
  if (sync.ready.value && state.dirty && !state.busy && !state.externalChanged && !sync.error.value && !sync.preview.value && !sync.reader.preview.value)
    saveTimer = setTimeout(() => { void sync.save() }, 900)
})
function location(path: string) { return { path, query: typeof route.query.targetId === 'string' ? { targetId: route.query.targetId } : {} } }
const leaveDialog = ref<HTMLDialogElement | null>(null)
const pendingLeave = shallowRef<((leave: boolean) => void) | null>(null)
function decideLeave(leave: boolean) {
  const resolve = pendingLeave.value; pendingLeave.value = null; leaveDialog.value?.close(); resolve?.(leave)
}
function needsDraftBackup() { return state.dirty && !sync.synced.value }
onBeforeRouteLeave(async to => {
  const leavingModule = !['/profile', '/profile/preferences', '/profile/import', '/profile/continuation'].includes(to.path)
  if (!props.pendingContent && needsDraftBackup() && !sync.reader.preview.value && !sync.preview.value) {
    clearTimeout(saveTimer)
    await sync.flush()
  }
  if (!props.pendingContent && (!leavingModule || !needsDraftBackup())) return true
  return new Promise<boolean>(resolve => {
    pendingLeave.value?.(false); pendingLeave.value = resolve
    void nextTick(() => leaveDialog.value?.showModal())
  })
})
function beforeUnload(event: BeforeUnloadEvent) {
  if (!props.pendingContent && !needsDraftBackup()) return
  event.preventDefault(); event.returnValue = ''
}
function storageChanged(event: StorageEvent) { if (event.key === guestStorageKey || event.key === null) inspectStorage() }
onMounted(() => { inspectStorage(); window.addEventListener('storage', storageChanged); window.addEventListener('beforeunload', beforeUnload) })
onUnmounted(() => { clearTimeout(saveTimer); decideLeave(false); window.removeEventListener('storage', storageChanged); window.removeEventListener('beforeunload', beforeUnload) })
</script>
<template>
  <section class="profile-workspace experience-workspace">
    <div class="profile-cover">
      <div class="hero-scenery" aria-hidden="true"></div>
      <nav class="profile-tabs" aria-label="个人资料页面">
        <RouterLink :to="location('/profile')" exact-active-class="selected">经历库</RouterLink>
        <RouterLink :to="location('/profile/preferences')" exact-active-class="selected">求职偏好</RouterLink>
        <RouterLink :to="location('/profile/import')" exact-active-class="selected">导入简历</RouterLink>
      </nav>
      <header class="profile-heading" :class="{ 'compact-heading': !$slots.overview }">
        <div class="heading-copy"><h1>{{ title }}</h1><p>{{ description }}</p></div>
        <div v-if="$slots.actions" class="heading-actions"><slot name="actions" /></div>
        <div v-if="$slots.overview" class="heading-overview"><slot name="overview" /></div>
      </header>
    </div>
    <div class="profile-body">
      <p v-if="state.externalChanged" class="error" role="alert">本机草稿已在其他页面更新或清除。当前页面内容仍保留，请先导出备份，再到经历库重新读取；保存旧修订不会覆盖新资料。</p>
      <GuestSync />
      <slot />
    </div>
    <dialog ref="leaveDialog" aria-labelledby="profile-leave-title" @cancel.prevent="decideLeave(false)">
      <h2 id="profile-leave-title">仍有未保存的内容</h2>
      <p>离开可能丢失尚未保存的修改或正在导入的内容。你可以留在此页继续处理。</p>
      <div class="actions"><button type="button" class="secondary-button" autofocus @click="decideLeave(false)">留在此页</button><button type="button" class="danger-button" @click="decideLeave(true)">离开此页</button></div>
    </dialog>
  </section>
</template>
<style scoped>
.profile-workspace {
  padding-bottom: clamp(48px, 7vw, 96px);
  color: var(--jh-ink, #1d3249);
  font-family: "PingFang SC", "Microsoft YaHei", system-ui, sans-serif;
}
.profile-tabs { display: flex; gap: 26px; border-bottom: 1px solid var(--jh-line); }
.profile-tabs a {
  padding: 13px 1px 12px; border-bottom: 2px solid transparent; color: var(--jh-muted);
  font-size: 13px; line-height: 1.45; text-decoration: none;
}
.profile-tabs a.selected { color: var(--jh-accent); border-color: #73a8d1; font-weight: 600; }
.profile-heading {
  display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 20px;
  min-height: 164px; padding: 32px 0; border-bottom: 1px solid var(--jh-line);
}
.profile-heading h1 { margin: 0; font: 650 clamp(40px, 4vw, 58px)/1.25 var(--jh-serif); letter-spacing: .035em; }
.profile-heading h1 span { margin-left: -.08em; color: #7fb5db; }
.profile-heading p { margin: 10px 0 0; color: var(--jh-muted); font-size: 15px; line-height: 1.75; }
.heading-actions { display: flex; align-items: center; gap: 10px; }
.profile-workspace :deep(a) { color: var(--jh-accent); }
.profile-workspace :deep(.card) { padding: 23px; margin: 20px 0; background: white; border: 1px solid var(--jh-line); border-radius: 10px; }
.profile-workspace :deep(.grid) { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 18px; }
.profile-workspace :deep(label) { display: flex; flex-direction: column; gap: 7px; font-size: 14px; }
.profile-workspace :deep(input:not([type=checkbox]):not([type=radio])),
.profile-workspace :deep(select), .profile-workspace :deep(textarea) {
  min-width: 0; width: 100%; font: inherit; padding: 10px 12px; border: 1px solid #c7d6e1;
  border-radius: 6px; color: var(--jh-ink); background: white;
}
.profile-workspace :deep(textarea) { resize: vertical; line-height: 1.7; }
.profile-workspace :deep(:is(a, button, summary, input, select, textarea):focus-visible) { outline: 2px solid #4582ad; outline-offset: 3px; }
.profile-workspace :deep(input:is([type=checkbox], [type=radio])) { accent-color: var(--jh-accent); }
.profile-workspace :deep(.full) { grid-column: 1 / -1; }
.profile-workspace :deep(.actions) { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; margin: 18px 0 0; }
.profile-workspace :deep(.primary-button), .profile-workspace :deep(.secondary-button), .profile-workspace :deep(.danger-button) {
  display: inline-flex; align-items: center; justify-content: center; gap: 7px; min-height: 39px; padding: 8px 15px;
  border: 1px solid #c3d4e2; border-radius: 6px; background: #fff; color: var(--jh-accent);
  font-family: inherit; font-size: 13px; line-height: 1.5; font-weight: 550;
  text-decoration: none; transition: background-color .16s ease, border-color .16s ease;
}
.profile-workspace :deep(.primary-button) { background: #345f83; color: white; border-color: #345f83; }
.profile-workspace :deep(.primary-button:not(:disabled):hover) { background: #244e70; }
.profile-workspace :deep(.secondary-button:not(:disabled):hover) { border-color: #9cbbd2; background: #f3f8fd; }
.profile-workspace :deep(.danger-button) { color: #953e39; border-color: #dbb8b2; background: #fffbfa; }
.profile-workspace :deep(button:disabled) { cursor: default; }
.profile-workspace :deep(.check) { display: flex; flex-direction: row; align-items: center; gap: 10px; margin: 18px 0 0; line-height: 1.6; }
.profile-workspace :deep(.note), .profile-workspace :deep(.error) { padding: 13px 17px; border-radius: 8px; line-height: 1.8; }
.profile-workspace :deep(.note) { background: var(--jh-wash); color: #345972; }
.profile-workspace :deep(.error) { color: #953e39; background: #fff3f0; }
.profile-workspace :deep(.success) { color: var(--jh-accent); }
.profile-workspace :deep(.small) { font-size: 13px; color: var(--jh-muted); line-height: 1.75; }
.profile-workspace :deep(pre) { white-space: pre-wrap; overflow-wrap: anywhere; font: inherit; line-height: 1.8; background: #f4f8fb; padding: 16px; border-radius: 8px; }
dialog { max-width: min(520px, 90vw); border: 1px solid var(--jh-line); border-radius: 12px; padding: 24px; color: var(--jh-ink); line-height: 1.8; }
dialog::backdrop { background: rgb(23 45 68 / 36%); }
@media (min-width: 801px) and (max-height: 800px) {
  .profile-heading { min-height: 128px; padding-block: 20px; }
  .profile-heading h1 { font-size: 46px; }
}
@media (prefers-reduced-motion: reduce) {
  .profile-workspace :deep(button), .profile-workspace :deep(a) { transition: none; }
}
</style>
<style scoped>
.experience-workspace {
  --jh-ink: #142d47;
  --jh-muted: #52677e;
  --jh-accent: #1b51c8;
  --jh-line: #ccdeef;
  --jh-wash: #eaf3ff;
  --experience-frame: min(calc(100% - 48px), 1320px);
  --glass-edge: 1px solid rgba(255, 255, 255, .93);
  --glass-fill: linear-gradient(120deg, #ffffffd6, #f2f8ffba);
  --glass-shadow: inset 0 1px 1px #fff, 0 7px 24px #507fa518;
  min-height: calc(100vh - 60px);
  overflow-x: clip;
  background: linear-gradient(145deg, #e1eeff 6%, #f2f7fe 54%, #edf4fd);
}
.experience-workspace .profile-cover {
  position: relative; isolation: isolate; padding: 20px 0 32px;
  border-bottom: var(--glass-edge);
}
.experience-workspace .profile-heading, .experience-workspace .profile-body {
  width: var(--experience-frame); margin-inline: auto;
}
.experience-workspace .profile-tabs {
  position: relative; width: fit-content; margin-left: max(24px, calc((100% - var(--experience-frame)) / 2));
  padding: 3px; gap: 2px; border: var(--glass-edge); border-radius: 22px;
  background: #e1edfb9c; box-shadow: inset 0 1px 3px #6a8fb11a;
}
.experience-workspace .profile-tabs a { padding: 5px 17px; border: 0; border-radius: inherit; color: #415a72; }
.experience-workspace .profile-tabs a:hover { background: #ffffff85; }
.experience-workspace .profile-tabs a.selected { color: #1c50bc; background: #fffffff2; box-shadow: 0 1px 5px #577a9b29; }
.experience-workspace .profile-heading {
  display: grid; grid-template-columns: minmax(0, 1.2fr) minmax(300px, 1fr);
  grid-template-areas: "copy overview" "actions overview"; align-content: center; align-items: center;
  gap: 17px clamp(20px, 4vw, 60px); min-height: 0; padding: 17px 0 0; border: 0;
}
.experience-workspace .profile-heading.compact-heading {
  grid-template-columns: minmax(0, 1fr);
  grid-template-areas: "copy" "actions";
  padding: 16px 0 4px;
}
@media (max-width: 960px) {
  .experience-workspace { --experience-frame: calc(100% - 32px); }
  .experience-workspace .profile-tabs { margin-left: 16px; }
  .experience-workspace .profile-heading { grid-template-columns: minmax(0, 1fr); grid-template-areas: "copy" "actions" "overview"; }
}
.experience-workspace .heading-copy { grid-area: copy; }
.experience-workspace .heading-actions { grid-area: actions; }
.experience-workspace .heading-overview { grid-area: overview; }
.experience-workspace .profile-heading h1 { font: 750 clamp(42px, 3.7vw, 58px)/1.13 var(--jh-sans); letter-spacing: -.05em; }
.experience-workspace .profile-heading p { margin: 9px 0 0; color: #3c5671; }
.experience-workspace .heading-actions :deep(:is(button,a)) { min-height: 41px; padding-inline: 19px; border-radius: 11px; font-size: 14px; }
.experience-workspace :deep(.primary-button) {
  background: linear-gradient(#2e73fc, #1a50df); color: #fff; border-color: #376cf0;
  box-shadow: inset 0 1px 1px #ffffff70, 0 3px 9px #3766cc24;
}
.experience-workspace :deep(.primary-button:not(:disabled):hover) { background: #174ccf; }
.experience-workspace :deep(.secondary-button) { border-color: #bed3e8; background: #f8fcffde; color: #285579; }
.experience-workspace .heading-actions :deep(.secondary-button) { border: var(--glass-edge); background: #ffffffa6; box-shadow: var(--glass-shadow); }
.experience-workspace .profile-body { padding-top: 16px; }
.experience-workspace :deep(.sync-panel) { margin-top: 0; padding: 10px 16px; border: var(--glass-edge); border-radius: 12px; background: #f7fbffc4; }
</style>
