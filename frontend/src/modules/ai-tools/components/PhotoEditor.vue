<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { preparePhotoEditor, renderPhotoEditor, savePhoto, photoImageUrl, type PhotoAsset, type PhotoEdit, type PhotoLayers, type PhotoStroke } from '../api/photo'
import { applyStroke, containsFace, cropRect, featherMask, suggestedCrop } from '../model/photoEditor'

const props=withDefaults(defineProps<{ photo: PhotoAsset; outfitAvailable?: boolean }>(), { outfitAvailable: true })
const emit=defineEmits<{ update:[photo:PhotoAsset]; busy:[value:boolean] }>()
const canvas=ref<HTMLCanvasElement>(), cropCanvas=ref<HTMLCanvasElement>(), layers=ref<PhotoLayers>()
const step=ref(2), busy=ref(false), error=ref(''), notice=ref(''), dirty=ref(false)
const tool=ref<'region-restore'|'region-erase'|'brush-erase'|'brush-restore'>('region-erase'), radius=ref(12)
const edits=ref<PhotoStroke[]>([]), undo=ref<number[]>([]), redo=ref<PhotoStroke[][]>([])
const fit=ref({outfit:(props.outfitAvailable ? 'dark-suit' : 'none') as PhotoEdit['outfit'],scale:100,x:0,y:0,rotation:0,collar:35,feather:1,background:'FFFFFF',size:'one-inch' as PhotoEdit['size'],zoom:1,cropX:50,cropY:50})
const resultKey=ref(''), resultRevision=ref(0), saved=ref(false)
let disposed=false, frame=0, raster:ImageData|undefined, mask:Uint8ClampedArray|undefined, matte:Uint8ClampedArray|undefined, locked:Uint8ClampedArray|undefined, neck:Uint8ClampedArray|undefined
let alpha:Uint8ClampedArray|undefined, fullAlpha:Uint8ClampedArray|undefined, garments:Record<string,HTMLImageElement>={}
let offscreen:HTMLCanvasElement|undefined, garmentCanvas:HTMLCanvasElement|undefined
let drag:{id:number;x:number;y:number;fitX:number;fitY:number;cropX:number;cropY:number;lastX:number;lastY:number}|null=null
const titles=['上传与分割','修正保留范围','拖拽调整正装','调整领口衔接','裁切与保存']
const crop=computed(()=>layers.value?cropRect(layers.value.width,layers.value.height,fit.value.size,fit.value.zoom,fit.value.cropX,fit.value.cropY):{x:0,y:0,width:100,height:140})
const cropValid=computed(()=>{ void fit.value; return !!layers.value&&!!locked&&crop.value.width>=100&&crop.value.height>=100&&containsFace(crop.value,locked,layers.value.width) })
const commands=computed<PhotoEdit>(()=>({size:fit.value.size,background:fit.value.background,outfit:fit.value.outfit,scale:fit.value.scale,x:fit.value.x,y:fit.value.y,rotation:fit.value.rotation,collar:fit.value.collar,feather:fit.value.feather,edits:edits.value,crop:crop.value}))
const key=computed(()=>JSON.stringify(commands.value))
const currentResult=computed(()=>!!resultKey.value&&resultKey.value===key.value)
const finalUrl=computed(()=>photoImageUrl(props.photo.id,'preview',resultRevision.value))
function schedule(){if(!frame)frame=requestAnimationFrame(()=>{frame=0;draw()})}
watch(fit,()=>{dirty.value=true;saved.value=false;schedule()},{deep:true})
watch(step,()=>{void nextTick(schedule)})
watch(busy,value=>emit('busy',value))
async function image(encoded:string){const img=new Image();img.src='data:image/png;base64,'+encoded;await img.decode();return img}
async function pixels(encoded:string,w:number,h:number){const img=await image(encoded),c=document.createElement('canvas');c.width=w;c.height=h;const ctx=c.getContext('2d')!;ctx.drawImage(img,0,0);return ctx.getImageData(0,0,w,h)}
async function prepare(){
  if(busy.value)return
  busy.value=true;error.value='';notice.value='正在自动识别头部、头发与颈部…'
  try{
    const data=await preparePhotoEditor(props.photo.id),w=data.width,h=data.height
    const garmentTasks: Promise<HTMLImageElement | null>[] = [
      data.garments?.['dark-suit']?.image ? image(data.garments['dark-suit'].image) : Promise.resolve(null),
      data.garments?.['gray-suit']?.image ? image(data.garments['gray-suit'].image) : Promise.resolve(null),
    ]
    const loaded=await Promise.all([pixels(data.source,w,h),pixels(data.mask,w,h),pixels(data.matte,w,h),pixels(data.locked,w,h),pixels(data.neck,w,h),...garmentTasks])
    if(disposed)return
    raster=loaded[0] as ImageData
    const gray=(i:number)=>Uint8ClampedArray.from({length:w*h},(_,p)=>(loaded[i] as ImageData).data[p*4]!)
    mask=gray(1);matte=gray(2);locked=gray(3);neck=gray(4);alpha=new Uint8ClampedArray(mask);fullAlpha=new Uint8ClampedArray(matte)
    garments={}
    if(loaded[5]) garments['dark-suit']=loaded[5] as HTMLImageElement
    if(loaded[6]) garments['gray-suit']=loaded[6] as HTMLImageElement
    if(!props.outfitAvailable || !garments[fit.value.outfit]) fit.value.outfit='none'
    offscreen=document.createElement('canvas');garmentCanvas=document.createElement('canvas');offscreen.width=garmentCanvas.width=w;offscreen.height=garmentCanvas.height=h
    layers.value=data;edits.value=[];undo.value=[];redo.value=[];resultKey.value='';step.value=2
    Object.assign(fit.value,suggestedCrop(w,h,locked,mask,fit.value.size))
    dirty.value=false;notice.value='绿色为保留区域。脸部已锁定；可修正头发、耳侧与颈部边界。'
    await nextTick();schedule()
  }catch(e){if(!disposed)error.value=e instanceof Error?e.message:'分割失败，请重试。'}finally{if(!disposed)busy.value=false}
}
function rebuild(){if(!mask||!matte||!locked||!raster||!layers.value)return;alpha=new Uint8ClampedArray(mask);fullAlpha=new Uint8ClampedArray(matte);for(const edit of edits.value){applyStroke(alpha,raster.data,locked,layers.value.width,layers.value.height,edit);applyStroke(fullAlpha,raster.data,locked,layers.value.width,layers.value.height,edit)};schedule()}
function undoEdit(){const start=undo.value.pop();if(start===undefined)return;redo.value.push(edits.value.splice(start));dirty.value=true;rebuild()}
function redoEdit(){const batch=redo.value.pop();if(!batch)return;undo.value.push(edits.value.length);edits.value.push(...batch);dirty.value=true;rebuild()}
function resetMask(){if(!edits.value.length)return;undo.value=[];redo.value=[];edits.value=[];dirty.value=true;rebuild()}
function point(event:PointerEvent){const box=canvas.value!.getBoundingClientRect(),data=layers.value!;return{x:Math.max(0,Math.min(data.width-1,Math.round((event.clientX-box.left)/box.width*data.width))),y:Math.max(0,Math.min(data.height-1,Math.round((event.clientY-box.top)/box.height*data.height)))}}
function paint(x:number,y:number){
  if(!raster||!layers.value||!alpha||!fullAlpha||!locked)return
  if(edits.value.length>=1500){error.value='修正已达到上限，请撤销部分操作或重新分割。';return}
  const [kind,mode]=tool.value.split('-') as [PhotoStroke['kind'],PhotoStroke['mode']]
  const edit:PhotoStroke={kind,mode,x,y,radius:kind==='region'?Math.min(120,Math.round(Math.max(layers.value.width,layers.value.height)*.14)):radius.value}
  edits.value.push(edit);applyStroke(alpha,raster.data,locked,layers.value.width,layers.value.height,edit);applyStroke(fullAlpha,raster.data,locked,layers.value.width,layers.value.height,edit)
  dirty.value=true;saved.value=false;schedule()
}
function down(event:PointerEvent){if(busy.value||!layers.value||event.button!==0)return;const p=point(event);canvas.value!.setPointerCapture(event.pointerId);drag={id:event.pointerId,...p,fitX:fit.value.x,fitY:fit.value.y,cropX:fit.value.cropX,cropY:fit.value.cropY,lastX:p.x,lastY:p.y};if(step.value===2){undo.value.push(edits.value.length);redo.value=[];paint(p.x,p.y)}}
function move(event:PointerEvent){
  if(!drag||drag.id!==event.pointerId||!layers.value)return
  const p=point(event),w=layers.value.width,h=layers.value.height
  if(step.value===2&&tool.value.startsWith('brush')){
    const dx=p.x-drag.lastX,dy=p.y-drag.lastY,n=Math.ceil(Math.hypot(dx,dy)/Math.max(2,radius.value/3))
    for(let i=1;i<=n;i++)paint(Math.round(drag.lastX+dx*i/n),Math.round(drag.lastY+dy*i/n))
    drag.lastX=p.x;drag.lastY=p.y
  }else if(step.value===3||step.value===4){fit.value.x=Math.max(-30,Math.min(30,drag.fitX+(p.x-drag.x)/w*100));fit.value.y=Math.max(-30,Math.min(30,drag.fitY+(p.y-drag.y)/h*100))}
  else if(step.value===5){fit.value.cropX=Math.max(0,Math.min(100,drag.cropX+(p.x-drag.x)/Math.max(1,w-crop.value.width)*100));fit.value.cropY=Math.max(0,Math.min(100,drag.cropY+(p.y-drag.y)/Math.max(1,h-crop.value.height)*100))}
}
function up(){drag=null}
function draw(){
  const data=layers.value,c=canvas.value
  if(!data||!c||!raster||!alpha||!locked||!neck||!offscreen||!garmentCanvas||!fullAlpha)return
  const w=data.width,h=data.height;c.width=w;c.height=h
  const ctx=c.getContext('2d')!,out=offscreen.getContext('2d')!,fabric=garmentCanvas.getContext('2d')!,pixels=new ImageData(new Uint8ClampedArray(raster.data),w,h)
  if(step.value===2){
    for(let i=0;i<alpha.length;i++){
      const selected=alpha[i]!/255
      for(let channel=0;channel<3;channel++)pixels.data[i*4+channel]=Math.round(raster.data[i*4+channel]!*(selected?.8:.4)+(channel===1?80:channel===0?15:40)*selected)
      if(locked[i]){pixels.data[i*4]=raster.data[i*4]!;pixels.data[i*4+1]=raster.data[i*4+1]!;pixels.data[i*4+2]=raster.data[i*4+2]!}
    }
    ctx.putImageData(pixels,0,0);return
  }
  ctx.fillStyle='#'+fit.value.background;ctx.fillRect(0,0,w,h)
  fabric.clearRect(0,0,w,h)
  if(fit.value.outfit!=='none'){
    const garment=data.garments[fit.value.outfit]
    fabric.save();fabric.translate(data.anchorX+w*fit.value.x/100,data.anchorY+h*fit.value.y/100);fabric.rotate(fit.value.rotation*Math.PI/180);fabric.scale(fit.value.scale/100,fit.value.scale/100)
    fabric.drawImage(garments[fit.value.outfit]!,garment.x-data.anchorX,garment.y-data.anchorY,garment.width,garment.height);fabric.restore();ctx.drawImage(garmentCanvas,0,0)
  }
  const softened=featherMask(fit.value.outfit==='none'?fullAlpha:alpha,locked,w,h,fit.value.feather)
  for(let i=0;i<softened.length;i++)pixels.data[i*4+3]=softened[i]!
  out.putImageData(pixels,0,0);ctx.drawImage(offscreen,0,0)
  if(fit.value.outfit!=='none'){
    const suit=fabric.getImageData(0,0,w,h),threshold=data.neckBottom-(data.neckBottom-data.chin)*fit.value.collar/100
    for(let i=0;i<neck.length;i++)if(!neck[i]||Math.floor(i/w)<threshold||locked[i])suit.data[i*4+3]=0
    out.putImageData(suit,0,0);ctx.drawImage(offscreen,0,0)
  }
  // Explicit final face lock, independent of all user operations.
  const result=ctx.getImageData(0,0,w,h)
  for(let i=0;i<locked.length;i++)if(locked[i])for(let channel=0;channel<4;channel++)result.data[i*4+channel]=raster.data[i*4+channel]!
  ctx.putImageData(result,0,0)
  if(step.value===5){
    if(cropCanvas.value){const target=cropCanvas.value;target.width=fit.value.size==='one-inch'?295:413;target.height=fit.value.size==='one-inch'?413:579;target.getContext('2d')!.drawImage(c,crop.value.x,crop.value.y,crop.value.width,crop.value.height,0,0,target.width,target.height)}
    const r=crop.value;ctx.fillStyle='#10251f88';ctx.beginPath();ctx.rect(0,0,w,h);ctx.rect(r.x,r.y,r.width,r.height);ctx.fill('evenodd');ctx.strokeStyle=cropValid.value?'#fff':'#e66151';ctx.lineWidth=2;ctx.strokeRect(r.x,r.y,r.width,r.height)
  }
}
async function generate(){if(busy.value||!cropValid.value)return;busy.value=true;error.value='';notice.value='正在按当前编辑重新合成并检查面部保护…';const snapshot=JSON.parse(JSON.stringify(commands.value)) as PhotoEdit
  try{const photo=await renderPhotoEditor(props.photo.id,snapshot);if(disposed)return;emit('update',photo);resultKey.value=JSON.stringify(snapshot);resultRevision.value=Date.now();saved.value=false;notice.value='最终预览已生成，请核对后保存。'}catch(e){if(!disposed)error.value=e instanceof Error?e.message:'生成失败，已有结果保留。'}finally{if(!disposed)busy.value=false}}
async function save(){if(busy.value||!currentResult.value)return;busy.value=true;error.value='';try{const photo=await savePhoto(props.photo.id);if(disposed)return;emit('update',photo);dirty.value=false;saved.value=true;notice.value='结果已保存，可在下方下载。不会自动替换简历照片。'}catch(e){if(!disposed)error.value=e instanceof Error?e.message:'保存失败，请重试。'}finally{if(!disposed)busy.value=false}}
function leave(){if(busy.value){error.value='正在处理照片，请稍后再离开。';return false}return !dirty.value||window.confirm('当前照片编辑尚未保存，离开后这些调整会丢失。确定离开？')}
function unload(event:BeforeUnloadEvent){if(dirty.value||busy.value){event.preventDefault();event.returnValue=''}}
defineExpose({canLeave:leave})
onBeforeRouteLeave(leave)
onMounted(()=>{window.addEventListener('beforeunload',unload);void prepare()})
onBeforeUnmount(()=>{disposed=true;cancelAnimationFrame(frame);window.removeEventListener('beforeunload',unload);emit('busy',false);raster=undefined;alpha=undefined;fullAlpha=undefined;mask=undefined;matte=undefined;locked=undefined;neck=undefined;garments={};layers.value=undefined})
</script>

<template>
  <section class="editor" aria-label="证件照编辑器" :aria-busy="busy">
    <ol class="steps" aria-label="制作步骤"><li v-for="(title,index) in titles" :key="title" :class="{active:step===index+1,done:step>index+1}"><button v-if="index>=1 && layers" type="button" class="step-btn" :disabled="busy" @click="step=index+1"><span>{{ index+1 }}</span>{{ title }}</button><template v-else><span>{{ index+1 }}</span>{{ title }}</template></li></ol>
    <p v-if="error" class="error" role="alert">{{ error }}</p><p v-if="notice" class="notice" role="status">{{ notice }}</p>
    <div v-if="!layers" class="loading"><p>{{ busy?'正在准备可编辑图层，首次运行可能较慢…':'分割尚未完成，原图仍保留。' }}</p><button :disabled="busy" @click="prepare">重新分割</button></div>
    <template v-else>
      <div class="editor-grid">
        <fieldset class="controls" :disabled="busy">
          <legend>{{ step }}. {{ titles[step-1] }}</legend>
          <template v-if="step===2">
            <p class="hint">绿色为保留范围；原色面部为锁定范围。区域点选按相近颜色局部增删，细节可用笔刷修正。</p>
            <label>修正方式<select v-model="tool"><option value="region-erase">点选删除区域</option><option value="region-restore">点选增加区域</option><option value="brush-erase">擦除笔刷</option><option value="brush-restore">恢复笔刷</option></select></label>
            <label v-if="tool.startsWith('brush')">笔刷半径 {{ radius }} px<input v-model.number="radius" type="range" min="3" max="40"></label>
            <div class="actions"><button :disabled="!undo.length" @click="undoEdit">撤销</button><button :disabled="!redo.length" @click="redoEdit">重做</button><button :disabled="!edits.length" @click="resetMask">恢复自动分割</button></div>
            <p class="hint">恢复会补回原图像素；若补入旧衣服或背景，可再次擦除。面部不会被擦除。</p>
          </template>
          <template v-if="step===3||step===4">
            <label>正式服装<select v-model="fit.outfit"><option v-if="outfitAvailable" value="dark-suit">深色领带西装</option><option v-if="outfitAvailable" value="gray-suit">灰色领带西装</option><option value="none">保留原服装</option></select></label>
            <template v-if="fit.outfit!=='none'">
              <p class="hint">在照片上拖拽移动衣服，缩放与旋转仅作用于正装。</p>
              <label>服装大小 {{ Math.round(fit.scale) }}%<input v-model.number="fit.scale" type="range" min="60" max="150"></label>
              <label>左右位置 {{ fit.x.toFixed(1) }}%<input v-model.number="fit.x" type="range" min="-30" max="30" step=".1"></label>
              <label>上下位置 {{ fit.y.toFixed(1) }}%<input v-model.number="fit.y" type="range" min="-30" max="30" step=".1"></label>
              <label>轻微旋转 {{ fit.rotation }}°<input v-model.number="fit.rotation" type="range" min="-10" max="10" step=".5"></label>
              <button @click="fit.scale=100;fit.x=0;fit.y=0;fit.rotation=0">重置正装位置</button>
            </template>
          </template>
          <template v-if="step===4">
            <label v-if="fit.outfit!=='none'">衣领覆盖颈部下缘 {{ fit.collar }}%<input v-model.number="fit.collar" type="range" min="0" max="100"></label>
            <label>头发与蒙版边缘柔化 {{ fit.feather }} px<input v-model.number="fit.feather" type="range" min="0" max="3"></label>
            <p class="hint">衣领只覆盖颈部区域；头发保留在正装前方。脸部始终使用原图，不做美颜或生成。</p>
          </template>
          <template v-if="step===5">
            <label>证件照尺寸<select v-model="fit.size"><option value="one-inch">一寸 · 25×35 mm · 295×413 px</option><option value="two-inch">二寸 · 35×49 mm · 413×579 px</option></select></label>
            <label>裁切缩放 {{ fit.zoom.toFixed(2) }} 倍<input v-model.number="fit.zoom" type="range" min="1" max="2" step=".01"></label>
            <label>裁切左右位置<input v-model.number="fit.cropX" type="range" min="0" max="100" step=".1"></label>
            <label>裁切上下位置<input v-model.number="fit.cropY" type="range" min="0" max="100" step=".1"></label>
            <p class="hint">拖拽移动裁切框，保留头顶与双肩。输出为 300 DPI；裁切不得切掉脸部。</p>
            <p v-if="!cropValid" class="error" role="alert">裁切框需包含完整面部，且工作区域不能小于 100×100 像素。</p>
          </template>
          <label v-if="step>=3">背景颜色<select v-model="fit.background"><option value="FFFFFF">白色</option><option value="438EDB">蓝色</option><option value="D93025">红色</option></select></label>
        </fieldset>
        <div class="stage"><canvas ref="canvas" :class="{painting:step===2}" aria-label="照片编辑画布，使用左侧工具或拖拽调整" @pointerdown="down" @pointermove="move" @pointerup="up" @pointercancel="up" @lostpointercapture="up"></canvas><p class="hint">{{ step===2?'点击增删区域，按住拖动笔刷修正':'脸部锁定 · 调整实时预览' }}</p></div>
        <div v-if="step===5" class="crop-preview"><h3>裁切预览</h3><canvas ref="cropCanvas" aria-label="证件照裁切预览"></canvas><small>以生成后的最终预览为准</small></div>
      </div>
      <div class="navigation"><button v-if="step>2" :disabled="busy" @click="step--">上一步</button><button v-if="step<5" class="primary" :disabled="busy" @click="step++">{{ titles[step] }} →</button><button v-else class="primary" :disabled="busy||!cropValid" @click="generate">生成最终预览</button></div>
      <section v-if="resultKey" class="final-result" aria-label="最终预览"><h3>最终预览</h3><p v-if="!currentResult" class="error">编辑已变更，请重新生成最终预览后再保存。</p><img :src="finalUrl" alt="服务器生成并通过面部保护检查的最终证件照"><div class="actions"><button class="primary" :disabled="busy||!currentResult||saved" @click="save">{{ saved?'结果已保存':'确认并保存结果' }}</button><a v-if="currentResult" :href="finalUrl+'&download=true'" download="id-photo.png">下载最终预览</a></div></section>
    </template>
  </section>
</template>

<style scoped>
.editor { margin-top: 16px; padding: 20px clamp(16px,1.7vw,26px); border: 1px solid #fffffff0; border-radius: 20px; background: linear-gradient(120deg,#ffffffdf,#f2f8ffcb); box-shadow: inset 0 1px 1px white, 0 5px 19px #537eb01a; }
.steps { display: flex; flex-wrap: wrap; gap: 8px 16px; list-style: none; margin: 0 0 15px; padding: 0 0 14px; border-bottom: 1px solid #d3e2f1; }
.steps li { display: flex; align-items: center; gap: 6px; color: #506882; font-size: 12px; }
.steps .step-btn { display: inline-flex; align-items: center; gap: 6px; padding: 2px 6px; border: 0; background: transparent; color: inherit; font: inherit; cursor: pointer; }
.steps .step-btn:hover:not(:disabled) { color: #1d54bd; }
.steps span { display: grid; place-items: center; width: 23px; height: 23px; border: 1px solid #d4e2f0; border-radius: 50%; background: #f4f8fc; }
.steps .active { color: #1d54bd; font-weight: 650; }
.active span { background: #225ee5; border-color: #225ee5; color: white; }
.done span { background: #e7f1ff; color: #2c5b9d; }
.editor-grid { display: flex; align-items: flex-start; gap: 16px; }
.controls { border: 0; margin: 0; padding: 0; flex: 0 1 230px; min-width: 165px; }
.controls legend { margin-bottom: 8px; font-size: 19px; font-weight: 650; }
.controls label { display: block; margin: 13px 0; color: #375370; font-size: 13px; line-height: 1.55; }
.controls select { display: block; width: 100%; margin-top: 5px; padding: 8px; border: 1px solid #c1d5ea; border-radius: 8px; color: #153c64; background: #fff; font: inherit; }
.controls input[type=range] { display: block; width: 100%; margin: 8px 0 0; accent-color: #295fd5; }
.hint, small { font-size: 12px; line-height: 1.7; color: #526a83; }
.stage { flex: 1 1 300px; min-width: 0; text-align: center; background: #eaf2fa; border: 1px solid #d3e1ef; padding: 12px; border-radius: 12px; }
.stage canvas { display: block; width: auto; max-width: 100%; max-height: 430px; height: auto; margin: auto; touch-action: none; cursor: move; box-shadow: 0 2px 10px #2f547724; }
.stage canvas.painting { cursor: crosshair; }
.stage p { margin: 8px 0 0; }
.crop-preview { flex: 0 1 143px; text-align: center; }
.crop-preview h3 { margin: 0 0 9px; font-size: 14px; }
.crop-preview canvas { width: 100%; max-width: 143px; height: auto; box-shadow: 0 2px 10px #2f547724; }
.crop-preview small { display: block; margin-top: 9px; }
.actions, .navigation { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
.navigation { justify-content: flex-end; margin-top: 16px; padding-top: 14px; border-top: 1px solid #d3e2f1; }
button, .final-result a { padding: 7px 12px; border: 1px solid #bed3e8; border-radius: 8px; background: #ffffffdb; color: #1c51b7; font: 550 13px/1.5 var(--jh-sans); text-decoration: none; }
button.primary { background: linear-gradient(#3076ff,#1c52d9); color: white; border-color: #4e83fa; }
button:hover:not(:disabled), .final-result a:hover { filter: brightness(.97); }
button:disabled { opacity: .52; cursor: default; }
.notice, .error { padding: 10px 14px; margin-block: 10px; border-radius: 9px; background: #eef6ff; color: #375979; font-size: 13px; line-height: 1.65; }
.error { color: #913e32; background: #fff3f0; }
.final-result { border-top: 1px solid #d3e2f1; margin-top: 18px; padding-top: 16px; text-align: center; }
.final-result h3 { margin: 0; font-size: 17px; }
.final-result img { display: block; max-width: 200px; max-height: 285px; margin: 16px auto; }
.final-result .actions { justify-content: center; }
.loading { padding: 26px 14px; text-align: center; color: #526a83; }
.editor :is(button, select, a, input):focus-visible { outline: 2px solid #376fcb; outline-offset: 3px; }
</style>
