<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import type { ResumePhoto } from '../api/types'
import { photoPixels, photoPresets, photoCrop, validPhotoSize } from '../model/photo'
const props = defineProps<{ modelValue?: ResumePhoto | null; disabled?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [photo: ResumePhoto | null]; processing: [value: boolean] }>()
const dialog = ref<HTMLDialogElement | null>(null), canvas = ref<HTMLCanvasElement | null>(null), fileInput = ref<HTMLInputElement | null>(null)
const image = shallowRef<HTMLImageElement | null>(null), loading = ref(false), error = ref(''), opened = ref(false)
const preset = ref('one-inch'), widthMm = ref(25), heightMm = ref(35), x = ref(50), y = ref(50), zoom = ref(1)
const valid = computed(() => validPhotoSize(widthMm.value, heightMm.value))
let objectUrl = '', generation = 0
function release() { if (objectUrl) URL.revokeObjectURL(objectUrl); objectUrl = ''; image.value = null }
function cancel() { generation++; opened.value = false; loading.value = false; dialog.value?.close(); release(); emit('processing', false); fileInput.value?.focus() }
function draw() {
  if (!canvas.value || !image.value || !valid.value) return
  const crop = photoCrop(image.value.naturalWidth, image.value.naturalHeight, widthMm.value, heightMm.value, x.value, y.value, zoom.value)
  canvas.value.width = crop.width; canvas.value.height = crop.height
  const context = canvas.value.getContext('2d')
  if (!context) { error.value = '浏览器暂时无法处理照片，请换一个浏览器重试。'; return }
  context.fillStyle = '#ffffff'; context.fillRect(0, 0, crop.width, crop.height)
  context.drawImage(image.value, crop.sx, crop.sy, crop.cropWidth, crop.cropHeight, 0, 0, crop.width, crop.height)
}
watch(preset, value => { const selected = photoPresets.find(item => item.id === value); if (selected) { widthMm.value = selected.widthMm; heightMm.value = selected.heightMm } })
watch([widthMm, heightMm, x, y, zoom], draw)
async function selectFile(event: Event) {
  const input = event.target as HTMLInputElement, file = input.files?.[0]; input.value = ''
  if (!file || props.disabled) return
  error.value = ''
  if (!['image/jpeg', 'image/png'].includes(file.type) || file.size > 8 * 1024 * 1024) { error.value = '请上传不超过 8 MB 的 JPEG 或 PNG 照片。'; return }
  const ticket = ++generation; release(); loading.value = true; emit('processing', true)
  objectUrl = URL.createObjectURL(file)
  const source = new Image()
  source.onload = async () => {
    if (ticket !== generation) return
    if (source.naturalWidth < 100 || source.naturalHeight < 100 || source.naturalWidth > 6000 || source.naturalHeight > 6000 || source.naturalWidth * source.naturalHeight > 24_000_000) {
      error.value = '照片宽高需在 100–6000 像素内，总像素不超过 2400 万。'; loading.value = false; release(); emit('processing', false); return
    }
    image.value = source; x.value = 50; y.value = 50; zoom.value = 1
    widthMm.value = props.modelValue?.widthMm ?? 25; heightMm.value = props.modelValue?.heightMm ?? 35
    preset.value = photoPresets.find(p => p.widthMm === widthMm.value && p.heightMm === heightMm.value)?.id ?? 'custom'
    opened.value = true; loading.value = false
    await nextTick(); if (ticket !== generation) return
    dialog.value?.showModal(); draw()
  }
  source.onerror = () => { if (ticket === generation) { error.value = '无法解码照片，请重新选择有效的 JPEG 或 PNG 文件。'; loading.value = false; release(); emit('processing', false) } }
  source.src = objectUrl
}
function apply() {
  if (!valid.value || !canvas.value || !image.value) return
  draw()
  let dataUrl = ''
  for (const quality of [.92, .85, .75, .65]) {
    dataUrl = canvas.value.toDataURL('image/jpeg', quality)
    if (Math.ceil((dataUrl.length - 23) * 3 / 4) <= 350_000) break
  }
  if (!dataUrl.startsWith('data:image/jpeg;base64,') || Math.ceil((dataUrl.length - 23) * 3 / 4) > 350_000) { error.value = '处理后照片仍过大，请选择背景更简洁的图片。'; return }
  emit('update:modelValue', { dataUrl, widthMm: widthMm.value, heightMm: heightMm.value }); cancel()
}
onBeforeUnmount(() => { generation++; release(); dialog.value?.close(); emit('processing', false) })
</script>
<template>
  <section class="photo-editor" aria-label="简历证件照">
    <h3>证件照</h3><p>选择照片规格并调整裁剪位置。照片按实际尺寸排版，随这份简历保存。</p>
    <div class="photo-current"><img v-if="modelValue" :src="modelValue.dataUrl" alt="当前简历证件照"><div><strong>{{ modelValue ? `${modelValue.widthMm} × ${modelValue.heightMm} mm` : '尚未添加照片' }}</strong><p>{{ modelValue ? '已确认裁剪，可在右侧预览中查看。' : '支持一寸、二寸或自定义尺寸。' }}</p><label class="photo-upload">{{ loading ? '正在读取照片…' : modelValue ? '替换照片' : '上传证件照' }}<input ref="fileInput" type="file" accept="image/jpeg,image/png" :disabled="disabled || loading || opened" aria-label="上传简历证件照" @change="selectFile"></label><button v-if="modelValue" type="button" class="remove-photo" :disabled="disabled || loading || opened" @click="emit('update:modelValue', null)">移除照片</button></div></div>
    <small>JPEG / PNG，最大 8 MB。确认后转换为 300 DPI JPEG。尚未上传时，PDF 中不显示占位框。</small>
    <p v-if="error && !opened" role="alert" class="photo-error">{{ error }}</p>
    <dialog ref="dialog" class="crop-dialog" aria-labelledby="photo-crop-title" @cancel.prevent="cancel">
      <h2 id="photo-crop-title">调整证件照</h2><p>让完整头部位于照片范围内，再确认使用。</p>
      <div class="crop-layout"><div class="crop-stage"><canvas ref="canvas" aria-label="证件照裁剪预览" /></div><div class="crop-controls">
        <label>照片规格<select v-model="preset"><option v-for="item in photoPresets" :key="item.id" :value="item.id">{{ item.label }}</option><option value="custom">自定义尺寸</option></select></label>
        <div v-if="preset === 'custom'" class="custom-size"><label>宽度（mm）<input v-model.number="widthMm" type="number" min="20" max="50" step="1"></label><label>高度（mm）<input v-model.number="heightMm" type="number" min="28" max="70" step="1"></label></div>
        <p class="crop-size">{{ valid ? `${photoPixels(widthMm)} × ${photoPixels(heightMm)} 像素 · 300 DPI` : '宽 20–50 mm，高 28–70 mm，请输入整数。' }}</p>
        <label>放大 {{ zoom.toFixed(2) }} 倍<input v-model.number="zoom" type="range" min="1" max="3" step="0.05"></label><label>左右位置<input v-model.number="x" type="range" min="0" max="100" step="1"></label><label>上下位置<input v-model.number="y" type="range" min="0" max="100" step="1"></label>
      </div></div><p v-if="error" class="photo-error" role="alert">{{ error }}</p><div class="crop-actions"><button type="button" @click="cancel">取消</button><button type="button" class="confirm-photo" :disabled="!valid" @click="apply">确认使用照片</button></div>
    </dialog>
  </section>
</template>
<style scoped>
.photo-editor {
  margin: 18px 0; padding: 16px; border: 1px solid var(--studio-line); border-radius: 12px;
  background: var(--studio-wash); color: var(--studio-ink);
}
.photo-editor h3 { margin: 0; font-size: 16px; }
.photo-editor p, .photo-editor small { color: var(--studio-muted); font-size: 13px; line-height: 1.65; }
.photo-editor p { margin: 6px 0; }
.photo-editor small { display: block; font-size: 12px; }
.photo-current { display: flex; align-items: center; gap: 16px; margin: 14px 0; }
.photo-current > img {
  width: 64px; height: 90px; object-fit: contain; border: 1px solid #ccdced; border-radius: 4px; background: #fff;
}
.photo-current strong { font-size: 14px; }
.photo-upload, .crop-actions button {
  display: inline-flex; align-items: center; justify-content: center; padding: 7px 12px;
  border: 1px solid #aac3df; border-radius: 8px; background: #ffffffb8; color: var(--studio-accent);
  font: 550 13px/1.5 var(--jh-sans); cursor: pointer;
}
.photo-upload { position: relative; overflow: hidden; }
.photo-upload input { position: absolute; inset: 0; width: 100%; height: 100%; margin: 0; opacity: 0; cursor: inherit; }
.photo-upload:has(input:disabled) { opacity: .65; cursor: default; }
.photo-upload:hover:not(:has(input:disabled)), .crop-actions button:hover:enabled { background: #fff; border-color: var(--studio-accent); }
.photo-upload:focus-within, .photo-editor :is(button, select, input):focus-visible { outline: 2px solid var(--studio-accent); outline-offset: 2px; }
.remove-photo { margin-left: 6px; padding: 7px; border: 0; background: transparent; color: #90463d; font-size: 13px; }
.remove-photo:hover:enabled { text-decoration: underline; text-underline-offset: 3px; }
.photo-editor .photo-error { color: #923f36; }

.crop-dialog {
  width: min(660px, calc(100vw - 64px)); max-height: calc(100dvh - 48px); overflow: auto; padding: 24px;
  border: 1px solid var(--glass-rim, #ffffffd9); border-radius: 18px; color: var(--studio-ink);
  background: linear-gradient(125deg, #f8fcfff2, #eaf3ffed); box-shadow: inset 0 1px 1px #fff, 0 20px 65px #25476936;
  -webkit-backdrop-filter: var(--studio-blur); backdrop-filter: var(--studio-blur);
}
.crop-dialog::backdrop { background: rgb(28 49 76 / 32%); -webkit-backdrop-filter: blur(4px); backdrop-filter: blur(4px); }
.crop-dialog h2 { margin: 0; font-size: 22px; line-height: 1.4; }
.crop-layout { display: grid; grid-template-columns: 220px minmax(0, 1fr); gap: 24px; margin: 18px 0; }
.crop-stage {
  display: grid; place-items: center; min-height: 250px; padding: 14px;
  border: 1px solid var(--studio-line); border-radius: 12px; background: #dfeaf7;
}
.crop-stage canvas { display: block; max-width: 100%; max-height: 320px; width: auto; height: auto; box-shadow: 0 2px 10px #17304e24; }
.crop-controls { display: grid; align-content: start; gap: 14px; }
.crop-controls label { display: grid; gap: 5px; font-size: 13px; font-weight: 550; }
.crop-controls select, .crop-controls input[type="number"] {
  width: 100%; padding: 8px 10px; border: 1px solid #b6cbe0; border-radius: 8px;
  background: #ffffffcf; color: var(--studio-ink); font: inherit;
}
.crop-controls input[type="range"] { width: 100%; margin: 4px 0; padding: 0; accent-color: var(--studio-accent); }
.custom-size { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
.crop-controls .crop-size { margin: 0; font-size: 12px; font-variant-numeric: tabular-nums; }
.crop-actions { display: flex; justify-content: flex-end; gap: 10px; padding-top: 16px; border-top: 1px solid var(--studio-line); }
.crop-actions .confirm-photo { color: #fff; background: linear-gradient(#3979ed, #2255be); border-color: #396bce; }
.crop-actions .confirm-photo:hover:enabled { color: #fff; background: #2255be; }
.crop-actions button:disabled { opacity: .6; cursor: default; }
@media (prefers-reduced-transparency: reduce) {
  .crop-dialog { background: #f5f9ff; }
  .crop-dialog::backdrop { -webkit-backdrop-filter: none; backdrop-filter: none; }
}
</style>
