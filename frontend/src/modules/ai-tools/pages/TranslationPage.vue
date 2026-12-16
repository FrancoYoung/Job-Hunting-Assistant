<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { useWorkspace } from '../composables/useWorkspace'
import { useAccountSession } from '@/modules/account'
import { getResume, type ResumeSection } from '@/modules/resume'
import { translateText, type TranslationLanguage } from '../api/translation'
const account = useAccountSession(), workspace = useWorkspace()
const source = ref(''), sourceLanguage = ref<TranslationLanguage>('zh-CN'), consent = ref(false), output = ref('')
const busy = ref(false), error = ref(''), notice = ref(''), translatedInput = ref('')
const selectedResumeId = ref(''), resumeSections = ref<ResumeSection[]>([]), loadingResume = ref(false)
async function loadResumeSections() {
  resumeSections.value = []
  if (!selectedResumeId.value) return
  loadingResume.value = true
  try {
    const view = await getResume(selectedResumeId.value)
    const current = view.versions.find(v => v.id === view.currentVersionId) ?? view.versions[view.versions.length - 1]
    resumeSections.value = current?.snapshot.sections ?? []
  } catch { error.value = '简历内容读取失败，请稍后重试。' }
  finally { loadingResume.value = false }
}
function importSection(section: ResumeSection) {
  const header = [section.title, section.organization, [section.startDate, section.endDate].filter(Boolean).join(' - ')].filter(Boolean).join(' | ')
  source.value = `${header}\n${section.content}`.slice(0, 6000)
  output.value = ''; notice.value = `已导入“${section.title}”，点击下方按钮即可翻译。`
}
function importWholeResume() {
  if (!resumeSections.value.length) return
  source.value = resumeSections.value.map(s => `${s.title}\n${s.content}`).join('\n\n').slice(0, 6000)
  output.value = ''; notice.value = '已导入整份简历正文（超过 6000 字已截断），点击下方按钮即可翻译。'
}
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
  <section class="tool-workspace translation-workspace" aria-labelledby="translation-title">
    <div class="tool-content">
      <header class="tool-heading">
        <div><h1 id="translation-title">中英互译</h1><p>选择翻译方向，粘贴需要转换的简历段落或求职信。</p></div>
      </header>
      <p v-if="workspace.info.value?.configured === false" class="notice" role="status">
        AI 服务暂不可用，暂时无法翻译。请稍后重试。
      </p>
      <div class="glass-panel translation-sheet">
        <div class="translation-language-bar">
          <label>原文语言
            <select v-model="sourceLanguage" :disabled="busy"><option value="zh-CN">简体中文</option><option value="en">English</option></select>
          </label>
          <button :disabled="busy" aria-label="交换翻译方向" title="交换翻译方向" @click="swap">⇄</button>
          <div><span>翻译为</span><strong>{{ languageName(targetLanguage) }}</strong></div>
          <label v-if="workspace.resumes.value.length" class="import-resume-picker">
            从简历导入
            <select v-model="selectedResumeId" :disabled="busy || loadingResume" @change="loadResumeSections">
              <option value="">选择一份简历…</option>
              <option v-for="item in workspace.resumes.value" :key="item.id" :value="item.id">{{ item.name }}</option>
            </select>
          </label>
        </div>
        <div v-if="resumeSections.length" class="section-chips" aria-label="导入简历段落">
          <button type="button" :disabled="busy" @click="importWholeResume">导入整份简历</button>
          <button v-for="sec in resumeSections" :key="sec.sectionId" type="button" :disabled="busy" @click="importSection(sec)">{{ sec.title }}</button>
        </div>
        <div class="translation-panels">
          <section>
            <div class="translation-panel-title"><h2>原文</h2><span>{{ source.length }} / 6000</span></div>
            <label class="sr-only" for="translation-source">待翻译原文</label>
            <textarea id="translation-source" v-model="source" maxlength="6000" :disabled="busy"
              :placeholder="sourceLanguage === 'zh-CN' ? '粘贴你的中文简历段落、项目描述或求职信…' : 'Paste your English resume, project description or cover letter…'"></textarea>
          </section>
          <section :aria-busy="busy">
            <div class="translation-panel-title">
              <h2>译文</h2>
              <span v-if="busy" role="status">正在翻译…</span>
              <div v-else>
                <button :disabled="!output || stale" @click="copy">复制</button>
                <button :disabled="!output || stale" @click="download">下载</button>
              </div>
            </div>
            <label class="sr-only" for="translation-output">翻译结果</label>
            <textarea id="translation-output" :value="output" readonly placeholder="译文会显示在这里，可复制或下载。"></textarea>
          </section>
        </div>
        <p v-if="error" class="error" role="alert">{{ error }}</p>
        <p v-if="notice" class="notice" role="status">{{ notice }}</p>
        <p v-if="stale" class="notice" role="status">原文或方向已变化，请重新翻译后使用结果。</p>
        <div class="translation-submit">
          <label class="conversation-consent"><input v-model="consent" type="checkbox" :disabled="busy">允许将本次原文发送至 AI 翻译服务</label>
          <button class="primary" :disabled="busy || !consent || !source.trim() || !workspace.info.value?.configured" @click="translate">
            {{ busy ? '正在翻译…' : targetLanguage === 'en' ? '翻译成英文' : '翻译成中文' }}
          </button>
        </div>
      </div>
      <p class="tool-note">使用前请核对专有名词、日期和数字。离开本页会清空原文和译文，可先复制或下载。</p>
    </div>
  </section>
</template>
<style scoped src="../utility-panels.css"></style>
<style scoped>
.translation-sheet { padding: clamp(16px, 1.7vw, 26px); }
.translation-language-bar, .translation-language-bar label, .translation-language-bar > div, .translation-panel-title, .translation-panel-title > div, .translation-submit, .translation-submit label { display: flex; align-items: center; }
.translation-language-bar { gap: 14px; margin-bottom: 18px; flex-wrap: wrap; }
.import-resume-picker { margin-left: auto; }
.section-chips { display: flex; flex-wrap: wrap; gap: 6px; margin: -8px 0 14px; }
.section-chips button { padding: 4px 10px; border: 1px solid #c4d8ee; border-radius: 16px; background: #eef5ff; color: #1b51c8; font-size: 12px; }
.section-chips button:hover:not(:disabled) { background: #dfeefe; }
.translation-language-bar label, .translation-language-bar > div { gap: 9px; color: var(--studio-muted); font-size: 13px; }
.translation-language-bar select, .translation-language-bar strong { min-width: 85px; padding: 7px 10px; border: 1px solid #cddded; border-radius: 9px; background: #ffffffc9; color: var(--studio-ink); font: 550 14px/18px var(--jh-sans); }
.translation-language-bar strong { text-align: center; }
.translation-language-bar button { width: 31px; min-height: 31px; padding: 0; border-radius: 50%; font-size: 18px; }
.translation-panels { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
.translation-panels > section { border: 1px solid #c9dbed; border-radius: 14px; background: #ffffffcb; }
.translation-panels > section:focus-within { border-color: #5484d7; box-shadow: 0 0 0 2px #6da6ff28; }
.translation-panel-title { justify-content: space-between; gap: 8px; min-height: 52px; padding: 10px 15px; border-bottom: 1px solid #d8e5f1; }
.translation-panel-title h2 { margin: 0; font-size: 17px; }
.translation-panel-title span { color: var(--studio-muted); font-size: 12px; font-variant-numeric: tabular-nums; }
.translation-panel-title > div { gap: 8px; }
.translation-panel-title button { min-height: 26px; padding: 1px 9px; border-radius: 7px; font-size: 12px; }
.translation-panels textarea { display: block; width: 100%; height: clamp(160px, 25vh, 300px); resize: none; border: 0; padding: 13px 15px; border-radius: 0 0 14px 14px; background: transparent; color: var(--studio-ink); font-size: 14px; line-height: 1.85; }
.translation-panels textarea::placeholder { color: #617790; }
.translation-panels textarea:focus-visible { outline: none; }
.translation-submit { justify-content: space-between; gap: 16px; margin-top: 16px; }
.translation-submit label { gap: 8px; color: #405b77; font-size: 13px; line-height: 1.6; }
.translation-submit input { width: 16px; height: 16px; margin: 0; accent-color: var(--studio-blue); }
.sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); white-space: nowrap; }
</style>
