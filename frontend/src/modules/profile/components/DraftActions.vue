<script setup lang="ts">
import { ref } from 'vue'
import { useProfileDraft } from '../composables/useProfileDraft'
const { state, save, reload, clear, download } = useProfileDraft()
const confirmClear = ref(false)
const confirmReload = ref(false)
</script>
<template>
  <div class="card">
    <p class="small">游客草稿保存在当前浏览器。刷新后可恢复，清除浏览器数据会丢失；共用电脑请在使用后清除。本机保存与账号同步分别操作。</p>
    <div class="actions">
      <button type="button" class="primary-button" :disabled="state.busy || state.externalChanged" @click="save">{{ state.busy ? '处理中…' : '保存本机草稿' }}</button>
      <button type="button" class="secondary-button" :disabled="state.busy" @click="state.dirty ? confirmReload = true : reload()">重新读取</button>
      <button type="button" class="secondary-button" @click="download">{{ state.recoveryNeeded ? '导出损坏草稿原始备份' : '导出 JSON 备份' }}</button>
      <button type="button" class="danger-button" :disabled="state.busy || state.externalChanged" @click="confirmClear = true">清除本机草稿</button>
      <span class="small">{{ state.dirty ? '有未保存修改' : state.saved ? '已保存' : '尚未保存' }}</span>
    </div>
    <div v-if="confirmReload" class="note" role="alert">
      重新读取将丢弃页面上尚未保存的修改。
      <div class="actions"><button class="danger-button" :disabled="state.busy" @click="reload(); confirmReload = false">确认重新读取</button><button class="secondary-button" @click="confirmReload = false">取消</button></div>
    </div>
    <div v-if="confirmClear" class="note" role="alert">
      确认清除本机草稿及页面内容？可以先导出备份，已同步的账号资料另行管理。
      <div class="actions"><button class="danger-button" :disabled="state.busy || state.externalChanged" @click="clear(); confirmClear = false">确认清除</button><button class="secondary-button" @click="confirmClear = false">取消</button></div>
    </div>
    <p v-if="state.error" class="error" role="alert">{{ state.error }}</p>
    <p v-if="state.message" class="success" role="status">{{ state.message }}</p>
  </div>
</template>
