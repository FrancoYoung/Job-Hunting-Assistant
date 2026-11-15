<script setup lang="ts">
import { onMounted, onUnmounted } from 'vue'
import { useCampusCollection } from '../model/useCampusCollection'
const emit = defineEmits<{ updated: [] }>()
const { sources, selected, runs, loading, submitting, error, notice, running, labels, refresh, initialize, collect, sourceName, errorText, dispose } = useCampusCollection(() => emit('updated'))
onMounted(initialize)
onUnmounted(dispose)
</script>
<template>
  <section class="collection" aria-labelledby="campus-collection-title">
    <h2 id="campus-collection-title">官方实习与校招采集</h2>
    <p>选择企业后一键采集并更新到前台。仅发布可验证的国内职位摘要；当前官方岗位有效期统一到 2027-02-10，无明确截止时间的职位仍按核验周期展示。</p>
    <p>同一来源每次至少间隔 1 分钟。人工修改或归档的职位保留；采集有页数上限，未返回的职位不会被自动判定为下架。</p>
    <p v-if="loading" role="status">正在加载官方来源与运行记录…</p>
    <fieldset :disabled="loading || submitting || running"><legend>选择采集来源</legend>
      <label v-for="source in sources" :key="source.id"><input v-model="selected" type="checkbox" :value="source.id">{{ source.name }} · {{ source.scope }} <a :href="source.url" target="_blank" rel="noopener noreferrer">官网</a></label>
    </fieldset>
    <div class="actions"><button :disabled="loading || submitting || running || !selected.length" @click="collect">{{ running ? '采集中…' : submitting ? '正在启动…' : '一键采集并更新' }}</button><button :disabled="loading || submitting" @click="sources.length ? refresh() : initialize()">刷新运行记录</button></div>
    <p v-if="error" role="alert">{{ error }}</p><p v-if="notice" role="status">{{ notice }}</p>
    <p v-if="!loading && !runs.length && !error">暂无运行记录。完成采集后，可到“招聘职位”查看，也可在学生端按公司名称搜索。</p>
    <details v-for="(run, index) in runs" :key="run.id" :open="index === 0">
      <summary>{{ new Date(run.value.startedAt).toLocaleString() }} · {{ labels[run.value.status] || run.value.status }}</summary>
      <ul><li v-for="result in run.value.results" :key="result.source">
        <strong>{{ sourceName(result.source) }} · {{ labels[result.status] || result.status }}</strong>
        <p>扫描 {{ result.scanned }} · 符合来源范围 {{ result.received }} · 新增 {{ result.created }} · 更新 {{ result.updated }} · 保留人工记录 {{ result.preserved }} · 跳过 {{ result.skipped }}</p>
        <p v-if="result.bounded">本次按采集上限更新部分职位，不代表官网全部岗位。</p>
        <p v-if="result.errorCode" role="alert">{{ errorText(result.errorCode) }}（{{ result.errorCode }}）</p>
      </li></ul>
    </details>
  </section>
</template>
<style scoped>
.collection { border: 1px solid #bdcec5; background: #f4faf6; border-radius: 12px; padding: 20px; margin: 24px 0; }
h2 { margin-top: 0; } p { line-height: 1.7; } fieldset { display: grid; gap: 12px; border: 1px solid #bdcec5; border-radius: 8px; padding: 16px; }
label { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; } a { color: #22664f; } .actions { display: flex; flex-wrap: wrap; gap: 12px; margin: 16px 0; }
button { font: inherit; padding: 10px 16px; background: white; border: 1px solid #aac4b8; border-radius: 6px; cursor: pointer; } button:disabled { opacity: .55; cursor: default; }
summary { cursor: pointer; padding: 12px 0; } ul { padding-left: 22px; } li { padding: 8px 0; } [role=alert] { color: #a03333; }
</style>
