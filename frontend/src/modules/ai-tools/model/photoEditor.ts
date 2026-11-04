import type { PhotoCrop, PhotoStroke } from '../api/photo'

export function applyStroke(alpha: Uint8ClampedArray, source: Uint8ClampedArray, locked: Uint8ClampedArray, w: number, h: number, edit: PhotoStroke) {
  const { x, y, radius } = edit
  const inside = (px: number, py: number) => px >= 0 && px < w && py >= 0 && py < h && (px-x)**2+(py-y)**2 <= radius**2
  const paint = (i: number) => { if (!locked[i]) alpha[i] = edit.mode === 'restore' ? 255 : 0 }
  if (edit.kind === 'brush') {
    for (let py = Math.max(0, y-radius); py <= Math.min(h-1, y+radius); py++)
      for (let px = Math.max(0, x-radius); px <= Math.min(w-1, x+radius); px++) if (inside(px, py)) paint(py*w+px)
    return
  }
  const seen = new Uint8Array(w*h), queue = [y*w+x], seed = (y*w+x)*4
  seen[y*w+x] = 1
  for (let j=0; j<queue.length; j++) {
    const i=queue[j]!, px=i%w, py=Math.floor(i/w)
    if (!inside(px,py) || [0,1,2].some(c => Math.abs(source[i*4+c]!-source[seed+c]!)>24)) continue
    paint(i)
    for (const [nx,ny] of [[px-1,py],[px+1,py],[px,py-1],[px,py+1]]) {
      if (!inside(nx!,ny!)) continue
      const next=ny!*w+nx!
      if (!seen[next]) { seen[next]=1; queue.push(next) }
    }
  }
}

export function featherMask(alpha: Uint8ClampedArray, locked: Uint8ClampedArray, w: number, h: number, radius: number) {
  const output = new Uint8ClampedArray(alpha), horizontal = new Float32Array(alpha.length), size=2*radius+1
  if (radius) {
    for (let y=0;y<h;y++) for (let x=0;x<w;x++) {
      let sum=0
      for(let dx=-radius;dx<=radius;dx++) sum+=alpha[y*w+Math.max(0,Math.min(w-1,x+dx))]!
      horizontal[y*w+x]=sum/size
    }
    for (let y=0;y<h;y++) for (let x=0;x<w;x++) {
      let sum=0
      for(let dy=-radius;dy<=radius;dy++) sum+=horizontal[Math.max(0,Math.min(h-1,y+dy))*w+x]!
      output[y*w+x]=Math.floor(sum/size+.5)
    }
  }
  for(let i=0;i<output.length;i++) if(locked[i]) output[i]=255
  return output
}

export function cropRect(w: number, h: number, size: string, zoom: number, x: number, y: number): PhotoCrop {
  const ratio=size==='one-inch'?295/413:413/579
  const height=Math.max(1,Math.floor(Math.min(h,w/ratio)/zoom)), width=Math.round(height*ratio)
  return {x:Math.round((w-width)*x/100),y:Math.round((h-height)*y/100),width,height}
}
export function containsFace(crop: PhotoCrop, locked: Uint8ClampedArray, w: number) {
  return locked.every((value,i)=> !value || (i%w>=crop.x && i%w<crop.x+crop.width && Math.floor(i/w)>=crop.y && Math.floor(i/w)<crop.y+crop.height))
}

export function suggestedCrop(w: number, h: number, locked: Uint8ClampedArray, mask: Uint8ClampedArray, size: string) {
  let left=w,right=0,top=h,bottom=0,headTop=h
  for(let i=0;i<locked.length;i++) {
    const y=Math.floor(i/w)
    if(locked[i]){left=Math.min(left,i%w);right=Math.max(right,i%w);top=Math.min(top,y);bottom=Math.max(bottom,y)}
    if(mask[i]!>128)headTop=Math.min(headTop,y)
  }
  const full=cropRect(w,h,size,1,50,50),faceHeight=bottom-top+1
  const zoom=Math.max(1,Math.min(2,full.height/Math.max(100,faceHeight*2)))
  const crop=cropRect(w,h,size,zoom,50,50)
  return {zoom,cropX:w===crop.width?50:Math.max(0,Math.min(100,((left+right)/2-crop.width/2)/(w-crop.width)*100)),
    cropY:h===crop.height?50:Math.max(0,Math.min(100,Math.max(0,headTop-faceHeight*.06)/(h-crop.height)*100))}
}
