<script setup lang="ts">
import { onMounted, onUnmounted } from 'vue'
import { useCampusCollection } from '../model/useCampusCollection'
const emit = defineEmits<{ updated: [] }>()
const { sources, selected, runs, loading, submitting, refreshing, error, notice, running, latest, labels,
  refresh, initialize, collect, sourceName, errorText, failureCounts, dispose } = useCampusCollection(() => emit('updated'))
onMounted(initialize)
onUnmounted(dispose)
</script>
<template>
  <details class="tool">
    <summary>
      <svg aria-hidden="true" viewBox="0 0 24 24"><path d="M12 3v12m-5-5 5 5 5-5M4 15v4a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-4"/></svg>
      <span>官方实习与校招采集
        <small v-if="loading">正在加载来源…</small>
        <small v-else-if="error">查看请求异常</small>
        <small v-else-if="submitting">正在启动…</small>
        <small v-else-if="running">正在采集…</small>
        <small v-else-if="latest" :class="{ failed: latest.status === 'FAILED', partial: latest.status === 'PARTIAL' }">
          最近一次采集{{ labels[latest.status] || latest.status }}
        </small>
        <small v-else>{{ sources.length }} 个企业来源</small>
      </span>
    </summary>
    <p>符合发布条件的职位会直接更新到找岗位。每个来源至少间隔 1 分钟。</p>
    <details class="rules">
      <summary>查看采集规则</summary>
      <p>仅发布可验证的国内职位摘要。当前系统将官方岗位有效期设为 2027-02-10，实际截止时间以企业公告为准。</p>
      <p>人工修改或归档的职位保留。采集有页数上限，未返回的职位不会自动下架。</p>
      <p>请求超时会自动重试，最多重试两次。个别详情读取失败时，其他符合发布条件的职位仍会保存。</p>
    </details>
    <p v-if="loading" role="status">正在加载官方来源与运行记录…</p>
    <fieldset v-else-if="sources.length" :disabled="submitting || running">
      <legend>选择采集来源 <span>{{ selected.length }} / {{ sources.length }}</span></legend>
      <div v-for="source in sources" :key="source.id" class="source">
        <label>
          <input v-model="selected" type="checkbox" :value="source.id">
          <span>{{ source.name }}<small>{{ source.scope }}</small></span>
        </label>
        <a :href="source.url" target="_blank" rel="noopener noreferrer" :aria-label="source.name + '官网（新窗口）'">官网 ↗</a>
      </div>
    </fieldset>
    <div class="actions">
      <button class="admin-btn small primary" :disabled="loading || submitting || refreshing || running || !selected.length" @click="collect">
        {{ running ? '采集中…' : submitting ? '正在启动…' : '一键采集并更新' }}
      </button>
      <button class="admin-btn small" :disabled="loading || submitting || refreshing" @click="sources.length ? refresh() : initialize()">刷新运行记录</button>
    </div>
    <p v-if="error" class="admin-message error" role="alert">{{ error }}</p>
    <p v-if="notice" class="admin-message" role="status" :class="{
      warning: latest?.status === 'PARTIAL', error: latest?.status === 'FAILED', success: latest?.status === 'SUCCEEDED',
    }">{{ notice }}</p>
    <p v-if="!loading && !runs.length && !error">暂无运行记录。完成采集后，可到“招聘职位”查看。</p>
    <div v-if="runs.length" class="log">
      <details v-for="(run, index) in runs" :key="run.id" :open="index === 0">
        <summary>{{ new Date(run.value.startedAt).toLocaleString() }} · {{ labels[run.value.status] || run.value.status }}</summary>
        <ul>
          <li v-for="result in run.value.results" :key="result.source">
            <strong>{{ sourceName(result.source) }} · {{ labels[result.status] || result.status }}</strong>
            <template v-if="result.status !== 'QUEUED' && result.status !== 'RUNNING'">
              <p>扫描 {{ result.scanned }} · 符合范围 {{ result.received }} · 新增 {{ result.created }} · 更新 {{ result.updated }} · 保留人工记录 {{ result.preserved }} · 业务跳过 {{ result.skipped }}</p>
              <p v-if="result.status === 'SUCCEEDED' && !result.received">本次未找到符合范围的职位。</p>
              <p v-if="result.bounded">已达到采集上限，结果可能未覆盖全部职位。</p>
              <div v-if="result.errorCode || result.failedDetails || result.failedPages" class="admin-message"
                :class="result.status === 'FAILED' ? 'error' : 'warning'">
                <strong v-if="result.failedDetails || result.failedPages">{{ failureCounts(result) }}</strong>
                <template v-if="result.errorCode">
                  <span>{{ errorText(result.errorCode) }}</span>
                  <small>首个错误码 <code>{{ result.errorCode }}</code></small>
                </template>
              </div>
            </template>
          </li>
        </ul>
      </details>
    </div>
  </details>
</template>

<style scoped>
.tool { overflow-wrap: anywhere; font-size: 13px; }
.tool > summary small.failed { color: #a42d3a; }
.tool > summary small.partial { color: #804a0c; }
p:not(.admin-message) { margin: 0 0 8px; color: var(--admin-muted); line-height: 1.65; }
summary { cursor: pointer; }
.rules > summary, .source a { color: var(--admin-accent); }
.rules > summary { margin-bottom: 7px; }
fieldset { min-width: 0; padding: 0; margin: 14px 0 0; border: 0; }
legend { font-size: 14px; font-weight: 600; padding: 0 0 6px; }
legend span { color: var(--admin-muted); margin-left: 5px; font-size: 12px; font-weight: 400; }
.source, label, .actions { display: flex; gap: 8px; align-items: center; }
.source { justify-content: space-between; padding-block: 9px; border-top: 1px solid var(--admin-line); }
label { font-weight: 550; cursor: pointer; }
label small { display: block; color: var(--admin-muted); font-size: 12px; font-weight: 400; line-height: 1.5; }
input { flex: none; width: 16px; height: 16px; margin: 0; accent-color: var(--admin-accent); }
.source a { flex: none; font-size: 12px; text-decoration: none; }
.source a:hover { text-decoration: underline; }
.actions { flex-wrap: wrap; margin: 12px 0; }
.log { max-height: 375px; overflow: auto; margin-top: 10px; }
.log summary { padding: 10px 2px; border-top: 1px solid var(--admin-line); }
.log ul { padding: 0; margin: 0; list-style: none; }
.log li { padding: 10px 12px; margin-bottom: 7px; background: var(--admin-wash); border-radius: 10px; }
.log p { margin: 5px 0 0; font-size: 12px; }
.log .admin-message { display: grid; gap: 3px; margin: 7px 0 0; padding: 8px 10px; font-size: 13px; }
.log code { font-size: 11px; overflow-wrap: anywhere; }
</style>
