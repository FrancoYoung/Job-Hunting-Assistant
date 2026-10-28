<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useAccountSession } from '@/modules/account'
import { deleteOriginal, deletePhoto, generatePhoto, listPhotos, openPhotoSession, photoImageUrl, preparePhoto, savePhoto, uploadPhoto } from '../api/photo'
import type { PhotoAsset, PhotoOptions, PhotoVariant } from '../api/photo'

const photos = ref<PhotoAsset[]>([])
const account = useAccountSession()
const selectedId = ref('')
const current = computed(() => photos.value.find(photo => photo.id === selectedId.value))
const options = ref<PhotoOptions>({ size: 'one-inch', background: 'FFFFFF', beauty: 0, outfit: 'none', outfitScale: 100, outfitX: 0, outfitY: 0 })
const backgrounds = [{ value: 'FFFFFF', name: '白色' }, { value: '438EDB', name: '蓝色' }, { value: 'D93025', name: '红色' }]
const outfits = [{ value: 'none', name: '原服装' }, { value: 'dark-suit', name: '深色领带西装' }, { value: 'gray-suit', name: '灰色领带西装' }]
const busy = ref('')
const error = ref('')
const notice = ref('')
const engineAvailable = ref(false)
const outfitAvailable = ref(false)
const connected = ref(false)
const revision = ref(0)
const pendingDelete = ref<'original' | 'all' | null>(null)
const uploadInput = ref<HTMLInputElement>()
watch(account.epoch, () => {
  photos.value = []; selectedId.value = ''; pendingDelete.value = null; notice.value = ''; error.value = ''; connected.value = false
})
const imageUrl = (photo: PhotoAsset, kind: 'original' | 'preview' | 'saved', download = false) => photoImageUrl(photo.id, kind, revision.value, download)
const variantLabel = (variant: PhotoVariant) => `${variant.width} × ${variant.height} px · ${backgrounds.find(bg => bg.value === variant.background)?.name ?? '自定义'}底 · ${outfits.find(outfit => outfit.value === variant.outfit)?.name ?? '原服装'} · 300 DPI`
function resetOutfitFit() { options.value.outfitScale = 100; options.value.outfitX = 0; options.value.outfitY = 0 }

function update(photo: PhotoAsset) {
  const index = photos.value.findIndex(value => value.id === photo.id)
  if (index < 0) photos.value.unshift(photo)
  else photos.value[index] = photo
  selectedId.value = photo.id; revision.value = Date.now()
}
async function run(label: string, action: () => Promise<void>) {
  if (busy.value) return
  busy.value = label; error.value = ''; notice.value = ''; pendingDelete.value = null
  try { await action() }
  catch (failure) { error.value = failure instanceof Error ? failure.message : '操作失败，请重试。' }
  finally { busy.value = '' }
}
async function connect() {
  await run('正在检查服务…', async () => {
    const session = await openPhotoSession()
    connected.value = true; engineAvailable.value = session.engineAvailable
    outfitAvailable.value = session.outfitAvailable
    photos.value = await listPhotos()
    if (!current.value) selectedId.value = photos.value[0]?.id ?? ''
  })
}
async function chooseFile(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  await run('正在上传照片…', async () => {
    update(await uploadPhoto(await preparePhoto(file)))
    notice.value = '照片已上传，请选择规格后生成预览。'
  })
}
async function generate() {
  const id = current.value?.id
  if (!id) return
  const snapshot = { ...options.value }
  await run('正在抠图与生成，首次处理可能需要稍久…', async () => {
    update(await generatePhoto(id, snapshot)); notice.value = '预览已生成。确认效果后点击保存结果。'
  })
}
async function save() {
  const id = current.value?.id
  if (!id) return
  await run('正在保存结果…', async () => {
    update(await savePhoto(id)); notice.value = '结果已保存，可以下载。照片不会自动添加到简历。'
  })
}
async function confirmDelete() {
  const photo = current.value
  const kind = pendingDelete.value
  if (!photo || !kind) return
  await run('正在删除…', async () => {
    if (kind === 'original') { update(await deleteOriginal(photo.id)); notice.value = '原图已删除，生成预览与已保存结果仍可使用。' }
    else {
      await deletePhoto(photo.id)
      photos.value = photos.value.filter(value => value.id !== photo.id)
      selectedId.value = photos.value[0]?.id ?? ''; notice.value = '此组照片已删除。'
    }
  })
}
function select(photo: PhotoAsset) {
  selectedId.value = photo.id; pendingDelete.value = null; notice.value = ''; error.value = ''
  const variant = photo.preview ?? photo.saved
  if (variant) options.value = { size: variant.width === 295 ? 'one-inch' : 'two-inch', background: variant.background, beauty: variant.beauty,
    outfit: variant.outfit ?? 'none', outfitScale: variant.outfitScale ?? 100, outfitX: variant.outfitX ?? 0, outfitY: variant.outfitY ?? 0 }
}
onMounted(connect)
</script>

<template>
  <section class="photo-workspace" :aria-busy="Boolean(busy)">
    <div class="photo-heading">
      <div><span class="eyebrow">独立照片工具</span><h1>一张照片，准备好下一次机会</h1><p class="muted">上传清晰正面照，制作适合简历使用的证件照。</p></div>
      <span class="mode">本地体验版</span>
    </div>
    <div class="service-line">
      <span class="service-dot" :class="{ ready: engineAvailable }"></span>
      <span>{{ !connected ? '正在连接照片服务' : engineAvailable ? '本地图像服务已连接 · 照片在本机处理' : '图像服务未就绪，暂时无法生成' }}</span>
      <button type="button" class="text-button" :disabled="Boolean(busy)" @click="connect">重新检查</button>
    </div>
    <div v-if="error" class="message error" role="alert">{{ error }}</div>
    <div v-if="busy || notice" class="message" role="status" aria-live="polite">{{ busy || notice }}</div>

    <div class="photo-grid">
      <aside class="settings-card">
        <h2><span class="step">01</span>上传与设置</h2>
        <input ref="uploadInput" type="file" accept="image/jpeg,image/png" class="visually-hidden" aria-label="选择人像照片" :disabled="Boolean(busy) || !connected" @change="chooseFile">
        <button type="button" class="upload-zone" :disabled="Boolean(busy) || !connected" @click="uploadInput?.click()">
          <span class="upload-icon">＋</span><strong>{{ current ? '上传另一张照片' : '选择一张人像照片' }}</strong><span>JPG / PNG · 最大 8 MB</span>
        </button>
        <p class="hint">建议正面、单人、光线均匀，头顶和肩部完整可见。上传时会校正拍摄方向并移除图片元数据。</p>
        <fieldset :disabled="Boolean(busy)">
          <legend>照片规格</legend>
          <div class="size-options">
            <label :class="{ active: options.size === 'one-inch' }"><input v-model="options.size" type="radio" value="one-inch"><strong>一寸</strong><small>25 × 35 mm</small><small>295 × 413 px</small></label>
            <label :class="{ active: options.size === 'two-inch' }"><input v-model="options.size" type="radio" value="two-inch"><strong>二寸</strong><small>35 × 49 mm</small><small>413 × 579 px</small></label>
          </div>
        </fieldset>
        <fieldset :disabled="Boolean(busy)">
          <legend>背景颜色</legend>
          <div class="background-options"><label v-for="background in backgrounds" :key="background.value" :class="{ active: options.background === background.value }"><input v-model="options.background" type="radio" :value="background.value"><span class="swatch" :style="{ backgroundColor: '#' + background.value }"></span>{{ background.name }}</label></div>
        </fieldset>
        <fieldset :disabled="Boolean(busy)" class="outfit-settings">
          <legend>正式服装</legend>
          <div class="outfit-options"><label v-for="outfit in outfits" :key="outfit.value" :class="{ active: options.outfit === outfit.value }">
            <input v-model="options.outfit" type="radio" :value="outfit.value" :disabled="outfit.value !== 'none' && !outfitAvailable">{{ outfit.name }}
          </label></div>
          <p class="hint">仅替换服装，保留原脸与头发。建议使用露出颈部、双肩完整的正面照。</p>
          <p v-if="!outfitAvailable" class="hint">换装模型或素材尚未就绪，可先维持原服装。</p>
          <details v-if="options.outfit !== 'none'" class="fit-controls">
            <summary>调整领口与大小</summary>
            <label for="outfit-scale">服装大小 <span>{{ options.outfitScale }}%</span></label>
            <input id="outfit-scale" v-model.number="options.outfitScale" type="range" min="80" max="120" step="1">
            <label for="outfit-x">左右位置 <span>{{ options.outfitX }}%</span></label>
            <input id="outfit-x" v-model.number="options.outfitX" type="range" min="-8" max="8" step="1">
            <label for="outfit-y">领口高低 <span>{{ options.outfitY }}%</span></label>
            <input id="outfit-y" v-model.number="options.outfitY" type="range" min="-8" max="8" step="1">
            <button type="button" class="text-button" @click="resetOutfitFit">恢复默认位置</button>
            <p class="hint">修改后点击重新生成。无论如何调整，服装均不会覆盖脸部。</p>
          </details>
        </fieldset>
        <label class="beauty-label" for="photo-beauty">基础美颜 <span>{{ ['关闭', '轻微', '自然', '增强'][options.beauty] }}</span></label>
        <input id="photo-beauty" v-model.number="options.beauty" type="range" min="0" max="3" step="1" :disabled="Boolean(busy)">
        <p class="hint">仅做轻度肤色提亮，保留本人面部特征。</p>
        <button type="button" class="generate-button" :disabled="Boolean(busy) || !current?.originalAvailable || !engineAvailable || (options.outfit !== 'none' && !outfitAvailable)" @click="generate">{{ busy.startsWith('正在抠图') ? '正在生成…' : current?.preview ? '重新生成预览' : '生成证件照' }}</button>
        <p v-if="current && !current.originalAvailable" class="hint">原图已删除，重新生成需要再次上传。</p>
      </aside>

      <div class="preview-card">
        <div class="card-title"><h2><span class="step">02</span>预览与保存</h2><span v-if="current?.preview" class="preview-badge">{{ current.preview.outfit !== 'none' ? '保留原脸 · 正装预览' : '生成预览' }}</span></div>
        <div v-if="current" class="comparison">
          <div class="photo-panel"><span class="panel-label">上传原图</span><div class="image-frame original-frame"><img v-if="current.originalAvailable" :src="imageUrl(current, 'original')" alt="上传的人像原图"><p v-else>原图已删除</p></div></div>
          <div class="photo-panel"><span class="panel-label">证件照预览</span><div class="image-frame result-frame"><img v-if="current.preview" :src="imageUrl(current, 'preview')" alt="生成的证件照预览"><div v-else class="empty-preview"><span>✧</span><p>你的下一张证件照</p><small>选择参数，点击生成</small></div></div></div>
        </div>
        <div v-else class="empty-state"><span>▧</span><h3>从一张清晰的正面照开始</h3><p>生成后，你可以比较效果，再决定是否保存。</p></div>
        <p v-if="current?.preview" class="result-meta">{{ variantLabel(current.preview) }} · 美颜 {{ current.preview.beauty }} 级</p>
        <div class="preview-actions"><button type="button" class="primary-button" :disabled="Boolean(busy) || !current?.preview" @click="save">保存当前预览</button><a v-if="current?.preview" :href="imageUrl(current, 'preview', true)" download="id-photo-preview.png">下载预览</a></div>
        <div v-if="current" class="delete-actions"><button v-if="current.originalAvailable" type="button" class="text-button" :disabled="Boolean(busy)" @click="pendingDelete = 'original'">删除上传原图</button><button type="button" class="text-button danger" :disabled="Boolean(busy)" @click="pendingDelete = 'all'">删除整组照片</button></div>
        <div v-if="pendingDelete" class="delete-confirm" role="alert"><p>{{ pendingDelete === 'original' ? '删除原图后无法重新生成，已有预览和已保存结果会保留。' : '将删除这组原图、预览和已保存结果，此操作无法撤销。' }}</p><button type="button" class="danger-button" @click="confirmDelete">确认删除</button><button type="button" @click="pendingDelete = null">取消</button></div>
      </div>
    </div>

    <div class="saved-card">
      <div class="card-title"><h2><span class="step">03</span>当前会话的照片</h2><span class="muted">{{ photos.length }} / 20 组</span></div>
      <p v-if="!photos.length" class="muted">上传照片后会显示在这里。保存结果需要你确认，工具不会自动替换简历照片。</p>
      <div v-else class="photo-history"><article v-for="photo in photos" :key="photo.id" :class="{ selected: photo.id === selectedId }">
        <button type="button" class="history-select" :disabled="Boolean(busy)" :aria-label="`查看${photo.saved ? '已保存照片' : '待保存照片'}`" @click="select(photo)"><img v-if="photo.saved || photo.preview || photo.originalAvailable" :src="imageUrl(photo, photo.saved ? 'saved' : photo.preview ? 'preview' : 'original')" alt="照片记录缩略图"><span v-else class="deleted-thumbnail">原图已删除</span><strong>{{ photo.saved ? '已保存结果' : photo.preview ? '预览待保存' : '等待生成' }}</strong><small>{{ photo.saved ? variantLabel(photo.saved) : photo.preview ? variantLabel(photo.preview) : '未生成证件照' }}</small></button>
        <a v-if="photo.saved" :href="imageUrl(photo, 'saved', true)" download="id-photo.png">下载已保存照片 ↓</a>
      </article></div>
    </div>
    <p class="privacy-note">照片归当前登录账号所有，其他账号和管理员不能访问。请及时下载；本地文件在创建 24 小时后于下一次上传或启动时清理。旧匿名体验数据不会自动归属到新账号。正装支持原脸保护和领口微调；侧脸、遮挡或缺少颈肩的照片可能衔接不自然。发型调整尚未接入。</p>
  </section>
</template>

<style scoped>
.photo-workspace { max-width: 1200px; margin: auto; }
.photo-heading, .service-line, .card-title, .preview-actions, .delete-actions { display: flex; align-items: center; gap: 14px; }
.photo-heading { justify-content: space-between; align-items: flex-start; }
.photo-heading h1 { font-size: 28px; margin: 10px 0; }
.mode, .preview-badge { font-size: 12px; border-radius: 20px; background: #eaf3ef; color: #346758; padding: 8px 12px; white-space: nowrap; }
.service-line { font-size: 13px; margin: 22px 0; color: #56716b; flex-wrap: wrap; }
.service-dot { height: 8px; width: 8px; border-radius: 50%; background: #ca9251; }
.service-dot.ready { background: #3b9474; }
.text-button { border: 0; background: none; color: #476d62; font-size: 13px; cursor: pointer; padding: 6px; }
.message { padding: 13px 17px; border-radius: 8px; background: #eaf3ef; color: #315c4b; margin-bottom: 16px; font-size: 14px; }
.message.error { background: #fff0ed; color: #ab4037; }
.photo-grid { display: grid; grid-template-columns: 310px minmax(0,1fr); gap: 22px; }
.settings-card, .preview-card, .saved-card { background: white; border: 1px solid #e2eae6; border-radius: 14px; padding: 24px; }
.settings-card h2, .preview-card h2, .saved-card h2 { display: flex; align-items: center; gap: 10px; font-size: 16px; margin: 0; }
.step { color: #72958b; font-size: 12px; font-weight: 500; }
.upload-zone { width: 100%; margin-top: 22px; padding: 23px 12px; border: 1px dashed #abc5ba; border-radius: 10px; background: #f5faf7; display: flex; align-items: center; flex-direction: column; gap: 8px; cursor: pointer; color: #385e50; }
.upload-icon { font-size: 27px; line-height: 1; }
.upload-zone span:last-child { font-size: 12px; color: #789087; }
.hint { font-size: 12px; line-height: 1.75; color: #788881; }
.settings-card fieldset { margin: 23px 0; border: 0; padding: 0; }
.settings-card legend, .beauty-label { font-size: 13px; font-weight: 600; margin-bottom: 10px; }
.size-options, .background-options { display: flex; gap: 10px; }
.size-options label { flex: 1; border: 1px solid #e0e6e2; border-radius: 9px; padding: 12px 8px; display: flex; align-items: center; flex-direction: column; gap: 6px; cursor: pointer; }
.size-options input, .background-options input { position: absolute; width: 1px; height: 1px; opacity: 0; }
.size-options small { font-size: 11px; color: #788881; }
.size-options label.active, .background-options label.active { border-color: #4a8069; background: #f0f7f2; }
.size-options label:focus-within, .background-options label:focus-within { outline: 2px solid #356950; outline-offset: 2px; }
.background-options label { flex: 1; font-size: 12px; display: flex; align-items: center; justify-content: center; gap: 6px; border: 1px solid #e0e6e2; border-radius: 8px; padding: 10px 5px; cursor: pointer; }
.outfit-options { display: grid; gap: 8px; }
.outfit-options label { display: flex; gap: 9px; align-items: center; font-size: 12px; border: 1px solid #e0e6e2; border-radius: 8px; padding: 10px; cursor: pointer; }
.outfit-options label.active { border-color: #4a8069; background: #f0f7f2; }
.outfit-options input { accent-color: #386d53; }
.fit-controls { border-top: 1px solid #e2eae6; padding-top: 10px; }
.fit-controls summary { font-size: 12px; color: #476d62; cursor: pointer; margin-bottom: 12px; }
.fit-controls label { display: flex; justify-content: space-between; font-size: 12px; color: #647d70; margin: 12px 0 5px; }
.swatch { width: 15px; height: 15px; border: 1px solid #d2d9d4; border-radius: 50%; }
.beauty-label { display: flex; justify-content: space-between; }
.beauty-label span { font-weight: 400; color: #71867b; }
input[type=range] { width: 100%; accent-color: #386d53; }
.generate-button { width: 100%; padding: 14px; border: 0; border-radius: 8px; background: #34644d; color: white; font-weight: 600; margin-top: 12px; cursor: pointer; }
button:disabled { cursor: not-allowed; opacity: .5; }
.card-title { justify-content: space-between; }
.comparison { display: grid; grid-template-columns: 1fr 1fr; gap: 18px; margin-top: 28px; }
.panel-label { display: block; font-size: 12px; color: #738980; text-align: center; margin-bottom: 12px; }
.image-frame { height: 300px; border-radius: 10px; display: flex; align-items: center; justify-content: center; overflow: hidden; background: #f3f5f2; padding: 16px; }
.image-frame img { max-width: 100%; max-height: 100%; object-fit: contain; box-shadow: 0 5px 18px #203b2412; }
.result-frame { background: #f4f5f0; }
.image-frame p { color: #92a098; font-size: 13px; }
.empty-preview { text-align: center; color: #95a29a; }
.empty-preview>span { font-size: 44px; color: #b1bdb5; }
.empty-preview small { font-size: 12px; }
.empty-state { height: 328px; display: flex; flex-direction: column; align-items: center; justify-content: center; text-align: center; background: #f7f9f5; border-radius: 10px; margin-top: 26px; color: #819589; padding: 20px; }
.empty-state>span { font-size: 48px; font-weight: 300; color: #b1c1b5; }
.empty-state h3 { font-size: 16px; font-weight: 500; }
.empty-state p { font-size: 13px; }
.result-meta { text-align: center; font-size: 12px; color: #768d7d; margin: 18px 0; }
.preview-actions { justify-content: center; margin-top: 26px; flex-wrap: wrap; }
.preview-actions a, .photo-history a { color: #356650; text-decoration: none; font-size: 13px; }
.delete-actions { justify-content: center; margin-top: 20px; }
.danger { color: #a85e50; }
.delete-confirm { background: #fff6f0; border: 1px solid #ebd2bd; border-radius: 8px; padding: 12px 16px; margin-top: 16px; font-size: 13px; color: #875f45; }
.delete-confirm button { border: 1px solid #d9c6b6; background: white; border-radius: 5px; padding: 7px 10px; margin-right: 8px; cursor: pointer; }
.delete-confirm .danger-button { background: #9c5848; color: white; border-color: #9c5848; }
.saved-card { margin-top: 24px; }
.photo-history { display: grid; grid-template-columns: repeat(auto-fill,minmax(160px,1fr)); gap: 16px; margin-top: 22px; }
.photo-history article { border: 1px solid #e3e8e2; border-radius: 9px; padding: 12px; display: flex; flex-direction: column; gap: 12px; }
.photo-history article.selected { border-color: #86a892; background: #f7faf5; }
.history-select { background: none; border: 0; display: flex; flex-direction: column; align-items: center; gap: 10px; cursor: pointer; padding: 0; width: 100%; color: #365c45; }
.history-select img { height: 110px; width: 90px; object-fit: contain; border-radius: 4px; }
.history-select strong { font-size: 13px; }
.history-select small { font-size: 11px; color: #849185; text-align: center; line-height: 1.6; }
.deleted-thumbnail { height: 110px; display: flex; align-items: center; color: #849185; font-size: 12px; }
.photo-history a { text-align: center; font-size: 12px; }
.privacy-note { font-size: 12px; color: #829084; line-height: 1.9; margin-top: 22px; }
.visually-hidden { position: absolute; width: 1px; height: 1px; padding: 0; overflow: hidden; clip: rect(0,0,0,0); white-space: nowrap; border: 0; }
button,a,input { outline-offset: 3px; }
@media(max-width:1050px) { .photo-grid { grid-template-columns: 280px minmax(0,1fr); } .comparison { gap: 10px; } .image-frame { height: 260px; padding: 8px; } }
@media(max-width:800px) { .photo-grid { grid-template-columns: 1fr; } .photo-heading h1 { font-size: 24px; } .photo-heading { gap: 10px; } .image-frame { height: 280px; } .settings-card,.preview-card,.saved-card { padding: 20px; } }
@media(max-width:440px) { .comparison { grid-template-columns: 1fr; } .photo-heading { flex-direction: column; } }
</style>
