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
.photo-editor{margin:22px 0;padding:18px;border:1px solid #dce6e0;border-radius:10px;background:#f8faf8}.photo-editor h3{font-size:16px;margin:0 0 8px}.photo-editor p{font-size:12px;line-height:1.8;color:#647b6b;margin:8px 0}.photo-current{display:flex;align-items:center;gap:18px;margin:16px 0}.photo-current>img{width:64px;height:90px;object-fit:contain;background:#fff}.photo-current strong{font-size:13px}.photo-upload{display:inline-flex!important;align-items:center!important;position:relative;overflow:hidden;cursor:pointer;border:1px solid #b7cbbf;border-radius:6px;padding:8px 12px;font-size:12px!important;background:#fff;color:#285b40}.photo-upload input{position:absolute;inset:0;opacity:0;cursor:pointer;width:100%;height:100%;padding:0!important}.photo-upload:focus-within{outline:2px solid #27704b;outline-offset:2px}.remove-photo{border:0;background:transparent;font-size:12px;color:#89604e;padding:8px}.photo-editor small{font-size:11px;line-height:1.8;color:#708477}.photo-editor .photo-error{color:#a33333}.crop-dialog{width:min(660px,calc(100vw - 32px));box-sizing:border-box;max-height:90vh;overflow:auto;border:1px solid #c4d7ca;border-radius:14px;padding:26px;color:#294436}.crop-dialog::backdrop{background:rgb(15 38 27 / 48%)}.crop-dialog h2{margin:0 0 12px;font-size:22px}.crop-layout{display:grid;grid-template-columns:220px minmax(0,1fr);gap:24px;margin:22px 0}.crop-stage{display:flex;align-items:center;justify-content:center;min-height:250px;background:#e8eeea;padding:14px;border-radius:9px}.crop-stage canvas{display:block;max-width:100%;max-height:320px;width:auto;height:auto;box-shadow:0 2px 10px #173c2520}.crop-controls{display:flex;flex-direction:column;gap:16px}.crop-controls label{display:flex;flex-direction:column;gap:8px;font-size:13px}.crop-controls select,.crop-controls input[type=number]{box-sizing:border-box;width:100%;font:inherit;padding:9px;border:1px solid #c3d3c8;border-radius:6px;color:#294436;background:#fff}.crop-controls input[type=range]{width:100%;padding:0}.custom-size{display:grid;grid-template-columns:1fr 1fr;gap:12px}.crop-controls .crop-size{margin:0;font-size:11px}.crop-actions{display:flex;justify-content:flex-end;gap:10px;padding-top:16px;border-top:1px solid #e4ece6}.crop-actions button{padding:10px 16px;border:1px solid #bfd1c5;border-radius:7px;background:#fff;color:#285b40;cursor:pointer}.crop-actions .confirm-photo{background:#1d6b50;color:#fff;border-color:#1d6b50}.crop-actions button:disabled{opacity:.5;cursor:default}@media(max-width:600px){.crop-dialog{padding:20px}.crop-layout{grid-template-columns:1fr;gap:18px}.crop-stage{min-height:180px}.crop-stage canvas{max-height:220px}.photo-current{gap:12px}}
</style>
