<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, ref } from 'vue'

const props = defineProps<{ initialName: string; busy: boolean; nameLocked?: boolean; error?: string }>()
const emit = defineEmits<{ confirm: [name: string]; cancel: [] }>()
const dialog = ref<HTMLDialogElement | null>(null), input = ref<HTMLInputElement | null>(null)
const value = ref(props.initialName)
const valid = computed(() => !!value.value.trim() && value.value.trim().length <= 100)
function cancel() { if (!props.busy) emit('cancel') }
function submit() { if (!props.busy && valid.value) emit('confirm', value.value.trim()) }
onMounted(() => { dialog.value?.showModal(); input.value?.focus(); input.value?.select() })
onBeforeUnmount(() => dialog.value?.close())
</script>

<template>
  <dialog ref="dialog" class="save-resume-dialog" aria-labelledby="save-resume-title" aria-describedby="save-resume-description" @cancel.prevent="cancel">
    <form @submit.prevent="submit">
      <h2 id="save-resume-title">保存简历</h2>
      <p id="save-resume-description">请输入这份简历的名称，方便在“我的简历”中查找。</p>
      <label for="save-resume-name">简历名称</label>
      <input id="save-resume-name" ref="input" v-model="value" autofocus required maxlength="100" :disabled="busy || nameLocked" placeholder="例如：前端开发实习简历" :aria-invalid="!valid">
      <p class="name-help">{{ value.length }} / 100 字</p>
      <p v-if="error" class="dialog-error" role="alert">{{ error }}</p>
      <div class="dialog-actions"><button type="button" :disabled="busy" @click="cancel">取消</button><button type="submit" class="confirm-save" :disabled="busy || !valid">{{ busy ? '保存中…' : '确认保存' }}</button></div>
    </form>
  </dialog>
</template>

<style scoped>
.save-resume-dialog{box-sizing:border-box;width:min(460px,calc(100vw - 32px));max-height:calc(100dvh - 40px);overflow:auto;padding:28px;border:1px solid #dce5de;border-radius:16px;background:#fff;color:#294436;box-shadow:0 20px 80px #123b3330}
.save-resume-dialog::backdrop{background:rgb(14 38 31 / 38%)}
h2{margin:0 0 12px;font-size:22px}p{font-size:14px;color:#6b7d73;line-height:1.7;margin:0 0 22px}label{display:block;margin:0 0 8px;font-size:14px;font-weight:600}
input{box-sizing:border-box;width:100%;padding:12px;border:1px solid #bdcfc4;border-radius:7px;font:inherit;color:#294436;background:#fff}input:focus{outline:2px solid #237251;outline-offset:2px}input:disabled{background:#f2f6f3}
.name-help{font-size:12px;text-align:right;margin:8px 0 0}.dialog-error{color:#9d3e38;background:#fff7f6;padding:10px 12px;border-radius:7px;margin:14px 0 0;overflow-wrap:anywhere}
.dialog-actions{display:flex;justify-content:flex-end;gap:12px;margin-top:24px}button{padding:10px 18px;border:1px solid #cad8cf;border-radius:7px;background:#fff;color:#315540;cursor:pointer;font:inherit;font-size:14px}.confirm-save{background:#285e43;border-color:#285e43;color:#fff}button:disabled{opacity:.5;cursor:default}
</style>
