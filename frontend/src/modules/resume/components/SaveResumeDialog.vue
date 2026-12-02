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
.save-resume-dialog {
  width: min(460px, calc(100vw - 64px)); max-height: calc(100dvh - 48px); overflow: auto; padding: 26px;
  border: 1px solid var(--glass-rim, #ffffffd9); border-radius: 18px; color: var(--studio-ink);
  background: linear-gradient(125deg, #f8fcfff2, #eaf3ffed); box-shadow: inset 0 1px 1px #fff, 0 20px 65px #25476936;
  -webkit-backdrop-filter: var(--studio-blur); backdrop-filter: var(--studio-blur);
}
.save-resume-dialog::backdrop { background: rgb(28 49 76 / 32%); -webkit-backdrop-filter: blur(4px); backdrop-filter: blur(4px); }
h2 { margin: 0 0 5px; font-size: 22px; line-height: 1.4; }
p { margin: 0 0 20px; color: var(--studio-muted); font-size: 14px; line-height: 1.7; }
label { display: block; margin-bottom: 8px; font-size: 14px; font-weight: 600; }
input {
  width: 100%; padding: 10px 12px; border: 1px solid #b6cbe0; border-radius: 9px;
  background: #ffffffcf; color: var(--studio-ink); font: inherit;
}
input:focus, button:focus-visible { outline: 2px solid var(--studio-accent); outline-offset: 2px; }
input:disabled { background: #e6eff8; color: var(--studio-muted); }
.name-help { margin: 6px 0 0; text-align: right; font-size: 12px; font-variant-numeric: tabular-nums; }
.dialog-error { margin: 12px 0 0; padding: 9px 12px; border: 1px solid #e7c8c2; border-radius: 8px; background: #fff3ef; color: #923f36; overflow-wrap: anywhere; }
.dialog-actions { display: flex; justify-content: flex-end; gap: 10px; margin-top: 20px; padding-top: 16px; border-top: 1px solid var(--studio-line); }
.dialog-actions button {
  padding: 8px 16px; border: 1px solid #aac3df; border-radius: 9px;
  background: #ffffffb8; color: var(--studio-accent); font: 550 14px/1.5 var(--jh-sans); cursor: pointer;
}
.dialog-actions button:hover:enabled { background: #fff; border-color: var(--studio-accent); }
.dialog-actions .confirm-save { color: #fff; background: linear-gradient(#3979ed, #2255be); border-color: #396bce; }
.dialog-actions .confirm-save:hover:enabled { color: #fff; background: #2255be; }
.dialog-actions button:disabled { opacity: .6; cursor: default; }
@media (prefers-reduced-transparency: reduce) {
  .save-resume-dialog { background: #f5f9ff; }
  .save-resume-dialog::backdrop { -webkit-backdrop-filter: none; backdrop-filter: none; }
}
</style>
