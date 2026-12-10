<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useAccountSession } from '@/modules/account'
import PhotoEditor from '../components/PhotoEditor.vue'
import { deleteOriginal, deletePhoto, listPhotos, openPhotoSession, photoImageUrl, preparePhoto, uploadPhoto, type PhotoAsset } from '../api/photo'
const photos=ref<PhotoAsset[]>([]),account=useAccountSession(),selectedId=ref('')
const current=computed(()=>photos.value.find(photo=>photo.id===selectedId.value))
const busy=ref(''),editorBusy=ref(false),error=ref(''),notice=ref(''),connected=ref(false),engineAvailable=ref(false),outfitAvailable=ref(false),revision=ref(0)
const locked=computed(()=>!!busy.value||editorBusy.value)
const serviceStatus = computed(() => {
  if (busy.value === '正在检查服务…') return '正在连接证件照处理服务…'
  if (!connected.value) return '证件照服务暂未连接'
  if (engineAvailable.value && outfitAvailable.value) return '人像抠图与正装换装服务已就绪'
  if (engineAvailable.value) return '人像抠图与换底裁切已就绪（正装素材未就绪，可使用保留原服装模式）'
  return '证件照抠图服务尚未启动（如需制作证件照，请启动本地 HivisionIDPhotos 服务，或在简历工作台直接上传并裁切已有照片）'
})
const pendingDelete=ref<'original'|'all'|null>(null),uploadInput=ref<HTMLInputElement>(),editor=ref<InstanceType<typeof PhotoEditor>>()
let generation=0
watch(account.epoch,()=>{generation++;photos.value=[];selectedId.value='';pendingDelete.value=null;notice.value='';error.value='';connected.value=false;editorBusy.value=false})
function update(photo:PhotoAsset){const index=photos.value.findIndex(value=>value.id===photo.id);if(index<0)photos.value.unshift(photo);else photos.value[index]=photo;selectedId.value=photo.id;revision.value=Date.now()}
async function run(label:string,action:(epoch:number)=>Promise<void>){if(locked.value)return;busy.value=label;error.value='';notice.value='';pendingDelete.value=null;const epoch=generation;try{await action(epoch)}catch(e){if(epoch===generation)error.value=e instanceof Error?e.message:'操作失败，请重试。'}finally{busy.value=''}}
async function connect(){await run('正在检查服务…',async epoch=>{const session=await openPhotoSession();const items=await listPhotos();if(epoch!==generation)return;connected.value=true;engineAvailable.value=session.engineAvailable;outfitAvailable.value=session.outfitAvailable;photos.value=items;if(!current.value)selectedId.value=items[0]?.id??''})}
async function chooseFile(event:Event){const input=event.target as HTMLInputElement,file=input.files?.[0];input.value='';if(!file||editor.value?.canLeave()===false)return;await run('正在上传照片…',async epoch=>{const photo=await uploadPhoto(await preparePhoto(file));if(epoch!==generation)return;update(photo);notice.value='上传完成，正在自动分割。请核对头部与颈部保留范围。'})}
function select(photo:PhotoAsset){if(photo.id===selectedId.value||editor.value?.canLeave()===false)return;selectedId.value=photo.id;pendingDelete.value=null;error.value='';notice.value=''}
async function confirmDelete(){const photo=current.value,kind=pendingDelete.value;if(!photo||!kind||editor.value?.canLeave()===false)return;await run('正在删除…',async epoch=>{if(kind==='original'){const result=await deleteOriginal(photo.id);if(epoch!==generation)return;update(result);notice.value='原图已删除，已生成预览和保存结果保留。'}else{await deletePhoto(photo.id);if(epoch!==generation)return;photos.value=photos.value.filter(value=>value.id!==photo.id);selectedId.value=photos.value[0]?.id??'';notice.value='此组照片已删除。'}})}
const imageUrl=(photo:PhotoAsset,kind:'original'|'preview'|'saved',download=false)=>photoImageUrl(photo.id,kind,revision.value,download)
onMounted(connect)
</script>
<template>
  <section class="tool-workspace photo-workspace" aria-labelledby="photo-title" :aria-busy="locked">
    <div class="tool-content">
      <header class="tool-heading">
        <div><h1 id="photo-title">简历证件照</h1><p>从一张正面人像开始，调整背景、正装和裁切尺寸。</p></div>
      </header>
      <section class="glass-panel upload-card" aria-labelledby="photo-upload-title">
        <div class="upload-main">
          <div class="portrait-art" aria-hidden="true"><i></i></div>
          <div>
            <h2 id="photo-upload-title">上传人像照片</h2>
            <p>选取光线均匀的单人正面照，露出头顶、颈部和双肩。</p>
            <small>JPG 或 PNG，最大 8 MB</small>
          </div>
          <input ref="uploadInput" type="file" accept="image/jpeg,image/png" hidden :disabled="locked || !connected || !engineAvailable" @change="chooseFile">
          <button class="primary" :disabled="locked || !connected || !engineAvailable" @click="uploadInput?.click()">{{ current ? '上传另一张照片' : '选择人像照片' }}</button>
        </div>
        <div class="service-line">
          <span class="dot" :class="{ ready: connected && engineAvailable }" aria-hidden="true"></span>
          <span role="status">{{ serviceStatus }}</span>
          <button :disabled="locked" @click="connect">重新检查</button>
        </div>
      </section>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <p v-if="busy || notice" class="notice" role="status">{{ busy || notice }}</p>
      <PhotoEditor v-if="current?.originalAvailable && engineAvailable" :key="account.epoch.value + ':' + current.id"
        ref="editor" :photo="current" :outfit-available="outfitAvailable" @update="update" @busy="editorBusy = $event" />
      <section v-else-if="current" class="glass-panel records-panel">
        <h2>{{ current.originalAvailable ? '暂时无法编辑' : '此照片的原图已删除' }}</h2>
        <p>{{ current.originalAvailable ? '照片服务就绪后可继续编辑。' : '继续分割与换装需要重新上传原图。' }}</p>
        <img v-if="current.preview || current.saved" class="saved-image" :src="imageUrl(current, current.preview ? 'preview' : 'saved')" alt="已有证件照结果">
        <a v-if="current.preview" class="tool-link" :href="imageUrl(current, 'preview', true)" download="id-photo-preview.png">下载已有预览</a>
      </section>

      <section class="glass-panel records-panel" aria-labelledby="photo-records-title">
        <div class="card-title"><h2 id="photo-records-title">照片记录</h2><span v-if="connected">{{ photos.length }} / 20 组</span></div>
        <p v-if="!connected" class="empty-records">{{ busy ? '正在读取照片记录…' : '连接照片服务后，可查看本账号的照片。' }}</p>
        <p v-else-if="!photos.length" class="empty-records">还没有照片记录。上传后可在这里继续编辑，或下载已保存的结果。</p>
        <div v-else class="photo-history">
          <article v-for="photo in photos" :key="photo.id" :class="{ selected: photo.id === selectedId }">
            <button class="history-select" :disabled="locked" :aria-pressed="photo.id === selectedId" @click="select(photo)">
              <img v-if="photo.saved || photo.preview || photo.originalAvailable" :src="imageUrl(photo, photo.saved ? 'saved' : photo.preview ? 'preview' : 'original')" alt="照片记录缩略图">
              <span>{{ photo.saved ? '已保存结果' : photo.preview ? '预览待保存' : '待编辑' }}</span>
            </button>
            <a v-if="photo.saved" :href="imageUrl(photo, 'saved', true)" download="id-photo.png">下载已保存照片 ↓</a>
          </article>
        </div>
        <div v-if="current" class="delete-actions">
          <button v-if="current.originalAvailable" :disabled="locked" @click="pendingDelete = 'original'">删除上传原图</button>
          <button class="danger" :disabled="locked" @click="pendingDelete = 'all'">删除整组照片</button>
        </div>
        <div v-if="pendingDelete" class="delete-confirm" role="alert">
          <p>{{ pendingDelete === 'original' ? '删除原图后，未保存的分割与换装编辑将丢失，已有预览和保存结果保留。' : '将删除此组原图、预览和保存结果，无法撤销。' }}</p>
          <button :disabled="locked" @click="confirmDelete">确认删除</button><button @click="pendingDelete = null">取消</button>
        </div>
      </section>
      <p class="tool-note">照片仅供当前账号使用。已保存的成片会长期保留；未保存的临时原图会在 24 小时后自动清理。离开前请先生成并保存结果。</p>
    </div>
  </section>
</template>
<style scoped src="../utility-panels.css"></style>
<style scoped>
.upload-main, .service-line, .card-title, .delete-actions { display: flex; align-items: center; gap: 12px; }
.upload-card { padding: 0 clamp(16px, 1.7vw, 26px); }
.upload-main { gap: 18px; min-height: 124px; padding: 18px 0; }
.portrait-art { position: relative; display: grid; place-items: center; flex: 0 0 61px; height: 75px; border: 1px solid white; border-radius: 12px; background: linear-gradient(130deg,#e8f4ff,#cbdffb); box-shadow: inset 0 1px white, 0 4px 9px #52759825; }
.portrait-art i { position: relative; width: 36px; height: 47px; border: 1px solid #8db1df; border-radius: 6px; overflow: hidden; background: #ffffffa8; }
.portrait-art i::before, .portrait-art i::after { content: ''; position: absolute; left: 50%; transform: translateX(-50%); }
.portrait-art i::before { top: 7px; width: 13px; height: 15px; background: #8cafe0; border-radius: 50%; }
.portrait-art i::after { bottom: -6px; width: 30px; height: 26px; background: #a6c4eb; border-radius: 48%; }
.upload-main h2, .records-panel h2 { margin: 0; font-size: 20px; letter-spacing: -.03em; line-height: 1.4; }
.upload-main p, .records-panel p { color: var(--studio-muted); font-size: 14px; }
.upload-main p { margin: 6px 0 2px; line-height: 1.6; }
.upload-main small { color: var(--studio-muted); font-size: 12px; }
.upload-main button { flex-shrink: 0; margin-left: auto; }
.service-line { min-height: 47px; border-top: 1px solid #cddded; color: var(--studio-muted); font-size: 12px; }
.service-line .dot { flex: 0 0 7px; height: 7px; border-radius: 50%; background: #c09454; }
.service-line .dot.ready { background: #34806d; }
.service-line button { margin-left: auto; min-height: 26px; border: 0; background: transparent; }
.records-panel { padding: 19px clamp(16px, 1.7vw, 26px); margin-top: 16px; }
.card-title span { color: var(--studio-muted); font-size: 13px; }
.records-panel .empty-records { margin: 13px 0 0; padding: 21px 14px; border-radius: 12px; border: 1px dashed #b8cee5; background: #f6fbff9c; text-align: center; }
.photo-history { display: grid; grid-template-columns: repeat(auto-fill,minmax(135px,1fr)); gap: 12px; margin-top: 14px; }
.photo-history article { padding: 8px; border: 1px solid #ccdeef; border-radius: 12px; text-align: center; background: #ffffffcb; }
.photo-history article.selected { border-color: #80a7e4; background: #eaf3ff; }
.photo-history .history-select { display: grid; justify-items: center; width: 100%; border: 0; background: transparent; color: var(--studio-ink); }
.history-select img { height: 94px; width: 86px; object-fit: contain; }
.photo-history a { display: inline-block; margin-top: 6px; color: var(--studio-blue); font-size: 12px; }
.saved-image { display: block; max-height: 230px; margin: 12px auto; }
.delete-actions { justify-content: end; margin-top: 15px; }
.delete-actions .danger, .delete-confirm button:first-of-type { color: #91392f; }
.delete-confirm { padding: 12px 14px; margin-top: 10px; border: 1px solid #e3c1bb; border-radius: 10px; background: #fff5f1; }
.delete-confirm p { margin: 0 0 8px; color: #853e32; }
.delete-confirm button { margin-right: 8px; }
</style>
