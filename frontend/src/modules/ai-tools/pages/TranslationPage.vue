<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { useWorkspace } from '../composables/useWorkspace'
import { useAccountSession } from '@/modules/account'
import { translateText, type TranslationLanguage } from '../api/translation'
const account = useAccountSession(), workspace = useWorkspace()
const source = ref(''), sourceLanguage = ref<TranslationLanguage>('zh-CN'), consent = ref(false), output = ref('')
const busy = ref(false), error = ref(''), notice = ref(''), translatedInput = ref('')
const targetLanguage = computed<TranslationLanguage>(() => sourceLanguage.value === 'zh-CN' ? 'en' : 'zh-CN')
const languageName = (language: TranslationLanguage) => language === 'zh-CN' ? '简体中文' : 'English'
const stale = computed(() => !!output.value && translatedInput.value !== JSON.stringify([source.value, sourceLanguage.value]))
let serial = 0, alive = true
async function translate() {
  if (busy.value || !source.value.trim() || !consent.value || workspace.info.value?.configured !== true) return
  const run = ++serial, epoch = account.epoch.value, input = { text: source.value, sourceLanguage: sourceLanguage.value, targetLanguage: targetLanguage.value, externalProcessingConsent: true }
  busy.value = true; error.value = ''; notice.value = ''; output.value = ''
  try {
    const result = await translateText(input)
    if (!alive || run !== serial || epoch !== account.epoch.value) return
    if (result.sourceLanguage !== input.sourceLanguage || result.targetLanguage !== input.targetLanguage || !result.translatedText?.trim()) throw new Error('翻译结果不完整，请重试。')
    output.value = result.translatedText; translatedInput.value = JSON.stringify([input.text, input.sourceLanguage])
  } catch (e) { if (alive && run === serial && epoch === account.epoch.value) error.value = e instanceof Error ? e.message : '翻译失败，原文已保留。' }
  finally { if (alive && run === serial) busy.value = false }
}
function swap() {
  if (busy.value) return
  const previous = source.value, translated = output.value && !stale.value && output.value.length <= 6000 ? output.value : ''
  sourceLanguage.value = targetLanguage.value
  source.value = translated || previous
  output.value = ''; notice.value = ''; error.value = ''
}
async function copy() {
  notice.value = ''; error.value = ''
  try { await navigator.clipboard.writeText(output.value); notice.value = '已复制译文。' }
  catch { error.value = '暂时无法复制，请在译文框中手动选择并复制。' }
}
function download() {
  const url = URL.createObjectURL(new Blob([output.value], { type: 'text/plain;charset=utf-8' }))
  const a = document.createElement('a'); a.href = url; a.download = `translation-${targetLanguage.value}.txt`; a.click(); setTimeout(() => URL.revokeObjectURL(url), 1000)
}
watch(account.epoch, () => { serial++; source.value = ''; output.value = ''; translatedInput.value = ''; consent.value = false; busy.value = false; error.value = ''; notice.value = '' })
onBeforeRouteLeave(() => !source.value && !output.value && !busy.value || window.confirm('离开后本页原文与译文将清空，请先复制或下载。确定离开？'))
function beforeUnload(event: BeforeUnloadEvent) { if (source.value || output.value || busy.value) { event.preventDefault(); event.returnValue = '' } }
onMounted(() => window.addEventListener('beforeunload', beforeUnload))
onUnmounted(() => { alive = false; serial++; window.removeEventListener('beforeunload', beforeUnload) })
</script>
<template>
  <section class="translation-workspace">
    <header class="tool-page-heading"><div><p class="tool-eyebrow">写作工具</p><h1>中英互译</h1><p>让经历跨越语言，保持每个事实准确表达。</p></div><span class="tool-tag">中文 ⇄ English</span></header>
    <p v-if="workspace.info.value?.configured === false" class="chat-service-note" role="status">AI 服务暂不可用，暂时无法翻译。请稍后重试。</p>
    <div class="translation-language-bar"><label>原文语言<select v-model="sourceLanguage" :disabled="busy"><option value="zh-CN">简体中文</option><option value="en">English</option></select></label><button :disabled="busy" aria-label="交换翻译方向" @click="swap">⇄</button><div><span>翻译为</span><strong>{{ languageName(targetLanguage) }}</strong></div></div>
    <div class="translation-panels"><section><div class="translation-panel-title"><h2>原文</h2><span>{{ source.length }} / 6000</span></div><label class="sr-only" for="translation-source">待翻译原文</label><textarea id="translation-source" v-model="source" rows="15" maxlength="6000" :disabled="busy" :placeholder="sourceLanguage === 'zh-CN' ? '粘贴你的中文简历段落、项目描述或求职信…' : 'Paste your English resume, project description or cover letter…'"></textarea></section><section :aria-busy="busy"><div class="translation-panel-title"><h2>译文</h2><span v-if="busy" role="status">正在翻译…</span><div v-else><button :disabled="!output || stale" @click="copy">复制</button><button :disabled="!output || stale" @click="download">下载</button></div></div><label class="sr-only" for="translation-output">翻译结果</label><textarea id="translation-output" :value="output" readonly rows="15" placeholder="译文会显示在这里，可复制或下载。"></textarea></section></div>
    <p v-if="error" class="chat-error" role="alert">{{ error }}</p><p v-if="notice" class="translation-notice" role="status">{{ notice }}</p><p v-if="stale" class="chat-service-note" role="status">原文或方向已变化，请重新翻译后使用结果。</p>
    <div class="translation-submit"><label class="conversation-consent"><input v-model="consent" type="checkbox" :disabled="busy">允许将本次原文发送至 DeepSeek 翻译</label><button class="tool-primary" :disabled="busy || !consent || !source.trim() || !workspace.info.value?.configured" @click="translate">{{ busy ? '正在翻译…' : `翻译为${languageName(targetLanguage)}` }}</button></div>
    <p class="translation-help">此工具只生成译文，不修改或保存简历。请核对专有名词、日期和数字后使用；需要优化整份简历，可回到对应简历的会话中提出翻译需求。</p>
  </section>
</template>
<style scoped src="../workspace.css"></style>
