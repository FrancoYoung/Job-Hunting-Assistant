import { describe,it,expect } from 'vitest'
import { applyStroke,featherMask,cropRect,containsFace,suggestedCrop } from './photoEditor'
describe('interactive portrait editing',()=>{
  it('keeps a locked face when a region or brush crosses it and supports restoring source pixels',()=>{
    const alpha=new Uint8ClampedArray(100).fill(255),locked=new Uint8ClampedArray(100),source=new Uint8ClampedArray(400).fill(40)
    locked[55]=255
    applyStroke(alpha,source,locked,10,10,{kind:'brush',mode:'erase',x:5,y:5,radius:3})
    expect(alpha[55]).toBe(255);expect(alpha[56]).toBe(0)
    applyStroke(alpha,source,locked,10,10,{kind:'brush',mode:'restore',x:5,y:5,radius:3})
    expect(alpha[56]).toBe(255)
    applyStroke(alpha,source,locked,10,10,{kind:'region',mode:'erase',x:5,y:5,radius:3})
    expect(alpha[55]).toBe(255);expect(alpha[56]).toBe(0);expect(alpha[0]).toBe(255)
  })
  it('does not flood across a different colour or the bounded region',()=>{
    const alpha=new Uint8ClampedArray(25).fill(255),source=new Uint8ClampedArray(100),locked=new Uint8ClampedArray(25)
    for(let y=0;y<5;y++)for(let c=0;c<3;c++)source[(y*5+2)*4+c]=200
    applyStroke(alpha,source,locked,5,5,{kind:'region',mode:'erase',x:0,y:2,radius:4})
    expect(alpha[10]).toBe(0);expect(alpha[12]).toBe(255);expect(alpha[14]).toBe(255)
  })
  it('softens mask edges while keeping facial pixels fully opaque',()=>{
    const mask=new Uint8ClampedArray(9),locked=new Uint8ClampedArray(9);mask[4]=255;locked[4]=255
    const result=featherMask(mask,locked,3,3,1)
    expect(result[4]).toBe(255);expect(result[0]).toBe(28);expect(mask[0]).toBe(0)
  })
  it('constrains portrait crops and detects a face outside the selected crop',()=>{
    const crop=cropRect(600,800,'two-inch',1.2,100,100)
    expect(crop.x+crop.width).toBeLessThanOrEqual(600);expect(crop.y+crop.height).toBeLessThanOrEqual(800)
    expect(Math.abs(crop.width/crop.height-413/579)).toBeLessThan(.002)
    const face=new Uint8ClampedArray(600*800);face[0]=255
    expect(containsFace(crop,face,600)).toBe(false);face[0]=0;face[(crop.y+20)*600+crop.x+20]=255
    expect(containsFace(crop,face,600)).toBe(true)
  })
  it('suggests a tighter portrait crop that includes the face and top of the hair',()=>{
    const face=new Uint8ClampedArray(576*768),mask=new Uint8ClampedArray(face.length)
    for(let y=109;y<=345;y++)for(let x=204;x<=378;x++)face[y*576+x]=255
    for(let y=65;y<=410;y++)for(let x=190;x<=390;x++)mask[y*576+x]=255
    const fit=suggestedCrop(576,768,face,mask,'one-inch'),crop=cropRect(576,768,'one-inch',fit.zoom,fit.cropX,fit.cropY)
    expect(containsFace(crop,face,576)).toBe(true);expect(crop.y).toBeLessThan(65);expect(crop.y+crop.height).toBeLessThan(560)
  })
})
