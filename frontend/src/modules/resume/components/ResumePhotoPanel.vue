<script setup lang="ts">
import { onBeforeUnmount, watch } from 'vue'
import { useAccountSession } from '@/modules/account'
import type { SavedResumeRevisionV1 } from '../api/contracts-v1'
import { photoApi } from '../api/photos'
import { PhotoController } from '../editor/photos'
const props = defineProps<{ saved: SavedResumeRevisionV1; dirty: boolean; saving: boolean }>()
const emit = defineEmits<{ loadSaved: [] }>()
const session = useAccountSession(), photos = new PhotoController(photoApi), state = photos.state
watch(() => [props.saved, props.dirty, props.saving] as const, ([saved, dirty, saving], previous) => {
  const changed = saved.resumeId !== previous?.[0]?.resumeId || saved.revision !== previous?.[0]?.revision
  photos.setContext(saved, dirty || saving); if (changed) void photos.load()
}, { immediate: true, flush: 'sync' })
watch(session.epoch, () => photos.clear(), { flush: 'sync' })
onBeforeUnmount(() => photos.clear())
async function apply() { const receipt = await photos.apply(); if (receipt && !props.dirty && !props.saving) emit('loadSaved') }
</script>
<template>
  <section class="resume-card resume-photo" aria-label="简历照片">
    <div class="resume-section-heading"><h2>简历照片</h2><button class="resume-small" :disabled="state.loading || state.applying" @click="photos.load()">{{ state.loading ? '读取中…' : '检查可选照片' }}</button></div>
    <p class="resume-hint">先选择并查看照片，再明确应用到已保存简历。应用后会保存新修订，并重新检查单页排版。</p>
    <p v-if="state.options && !state.options.ready" class="resume-note" role="status">照片服务尚未提供可用于简历的可信资产，暂不能添加照片。已有内容可继续编辑和导出。</p>
    <p v-if="state.error" class="resume-error" role="alert">{{ state.error }}</p>
    <p v-if="state.options?.ready && !state.options.items.length" class="resume-hint">当前账号暂无可选照片。</p>
    <template v-if="state.options?.ready">
      <label>选择照片<select :value="state.selected" aria-label="选择简历照片" :disabled="state.applying || !!state.receipt" @change="photos.select(($event.target as HTMLSelectElement).value)"><option value="" disabled>请选择，不会自动应用</option><option v-for="item in state.options.items" :key="item.assetId" :value="item.assetId">{{ item.label }} · {{ item.widthPx }} × {{ item.heightPx }}</option></select></label>
      <p v-if="state.previewing" class="resume-hint">正在读取本人可访问的照片…</p><img v-if="state.url" :src="state.url" alt="所选照片预览，尚未应用到简历" />
      <p v-if="dirty || saving" class="resume-note">请先保存当前编辑内容，再应用照片。</p>
      <button class="resume-primary" :disabled="state.dirty || !state.url || state.applying || !!state.receipt" @click="apply">{{ state.applying ? '正在保存照片…' : '应用照片并保存' }}</button>
    </template>
    <div v-if="state.receipt" class="resume-note"><p>照片已保存到新修订。若有后续输入，请先处理这些输入，再载入照片并更新 PDF。</p><button class="resume-secondary" @click="emit('loadSaved')">载入已保存照片并更新预览</button></div>
  </section>
</template>
<style scoped>
.resume-photo img { display: block; width: 110px; max-height: 160px; object-fit: contain; margin: 14px 0; border: 1px solid #dce6e7; }
</style>
