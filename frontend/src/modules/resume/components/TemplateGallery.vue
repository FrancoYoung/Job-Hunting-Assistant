<script setup lang="ts">
import { templates } from '../model/templates'
defineProps<{ modelValue: string; disabled?: boolean }>()
defineEmits<{ 'update:modelValue': [value: string] }>()
</script>
<template>
  <div class="templates" role="group" aria-label="简历模板">
    <button v-for="item in templates" :key="item.id" type="button" :disabled="disabled" :class="['template', { active: modelValue === item.id }]" :aria-pressed="modelValue === item.id" @click="$emit('update:modelValue', item.id)">
      <span :class="['miniature', item.id]" aria-hidden="true"><i class="head"></i><i class="sub"></i><span class="columns"><span><i v-for="n in 7" :key="n" :class="{ heading: n === 1 || n === 5 }"></i></span><span v-if="item.id === 'sidebar'"><i v-for="n in 5" :key="n"></i></span></span></span>
      <span class="template-name">{{ item.name }}<span>{{ modelValue === item.id ? '已选' : item.tag }}</span></span><small>{{ item.caption }}</small>
    </button>
  </div>
</template>
<style scoped>
.templates{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:12px}.template{min-width:0;text-align:left;border:1px solid #d9e2dc;border-radius:10px;padding:12px;background:#fff;cursor:pointer;color:#293e33}.template:hover{border-color:#648671}.template.active{border-color:#2c6b4f;box-shadow:0 0 0 1px #2c6b4f;background:#f6faf7}.template:disabled{opacity:.6;cursor:default}.miniature{display:block;width:78px;height:100px;margin:0 auto 13px;padding:12px 10px;box-sizing:border-box;background:white;box-shadow:0 2px 7px #183b2420;border:1px solid #e1e6e2}.miniature i{display:block;height:3px;background:#cdd9d1;margin:4px 0}.miniature .head{width:40%;height:5px;background:#527963}.miniature .sub{width:70%;height:2px}.columns{display:flex;gap:5px}.columns>span{flex:1}.miniature .heading{background:#809c8c;width:65%;margin-top:8px}.campus .head{margin-left:auto;margin-right:auto}.campus .sub{width:100%;background:#527963}.technical{border-left:4px solid #527963}.technical .heading{background:#527963}.business{border-top:7px solid #527963}.sidebar{background:linear-gradient(90deg,#e9efeb 34%,white 34%)}.sidebar .columns>span:first-child{flex:2}.english .head{background:#28352c;width:65%;height:3px}.english i{height:2px}.template-name{display:flex;justify-content:space-between;align-items:center;gap:4px;font-size:13px;font-weight:600}.template-name>span{font-size:10px;color:#61806b;font-weight:400}small{display:block;margin-top:6px;font-size:11px;line-height:1.6;color:#728075}@media(max-width:480px){.templates{grid-template-columns:repeat(2,minmax(0,1fr))}}
</style>
<style scoped>
.template-name{display:block;white-space:nowrap}.template-name>span{display:block;line-height:1.7;margin-top:3px}
</style>
