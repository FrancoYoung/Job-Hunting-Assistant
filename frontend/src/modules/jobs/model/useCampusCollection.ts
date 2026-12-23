import { computed, ref } from 'vue'
import * as api from '../api/business'

const labels: Record<string, string> = {
  QUEUED: '排队中', RUNNING: '采集中', SUCCEEDED: '成功', PARTIAL: '部分成功', FAILED: '失败',
}
const errors: Record<string, string> = {
  JOBS_SOURCE_CONNECT_TIMEOUT: '连接企业官网超时，请稍后重试。',
  JOBS_SOURCE_TIMEOUT: '等待企业官网响应超时，请稍后重试。',
  JOBS_SOURCE_DNS: '无法解析企业官网域名，请检查服务器的 DNS 配置。',
  JOBS_SOURCE_TLS: '与企业官网建立安全连接失败，请检查 TLS 证书和网络环境。',
  JOBS_SOURCE_HTTP_429: '企业官网限制了请求频率，请稍后重试。',
  JOBS_SOURCE_INVALID_JSON: '企业官网返回的数据无法解析为 JSON。',
  JOBS_SOURCE_SCHEMA_CHANGED: '企业官网返回的数据结构与预期不符，请检查采集接口。',
  JOBS_SOURCE_UNAVAILABLE: '来源连接失败，请稍后重试。',
  JOBS_SOURCE_TOO_LARGE: '企业官网的响应超过采集大小限制。',
  JOBS_COLLECTION_INTERRUPTED: '采集任务中断，请重新采集。',
  JOBS_SOME_ITEMS_SKIPPED: '部分职位未通过校验，已跳过。',
  JOBS_COLLECTION_FAILED: '采集未完成，请检查后端运行记录。',
}
function errorText(code: string) {
  if (errors[code]) return errors[code]
  const http = /^JOBS_SOURCE_HTTP_(\d+)$/.exec(code)
  return http ? '企业官网返回 HTTP ' + http[1] + '，请检查来源接口。' : '采集异常，请检查后端运行记录。'
}
function failureCounts(result: api.CampusResult) {
  // Old records do not distinguish failed requests from skipped postings.
  const counts = []
  if (result.failedDetails) counts.push('职位详情读取失败 ' + result.failedDetails + ' 条')
  if (result.failedPages) counts.push('列表读取失败 ' + result.failedPages + ' 页')
  return counts.join(' · ')
}

function batchNotice(batch: api.CampusBatch) {
  const totals = batch.results.reduce((sum, row) => ({
    created: sum.created + row.created, updated: sum.updated + row.updated,
    received: sum.received + row.received, preserved: sum.preserved + row.preserved, skipped: sum.skipped + row.skipped,
  }), { created: 0, updated: 0, received: 0, preserved: 0, skipped: 0 })
  const changes = '新增 ' + totals.created + ' 条，更新 ' + totals.updated + ' 条。'
  if (batch.status === 'FAILED') return '采集失败，请查看下方各来源的失败原因。'
  if (batch.status === 'PARTIAL') {
    return totals.created || totals.updated
      ? '采集部分成功，已保存通过校验的职位。' + changes
      : '采集部分成功，本次未新增或更新职位。'
  }
  if (batch.status !== 'SUCCEEDED') return ''
  if (!totals.received) return '采集成功，本次未找到符合范围的职位。'
  if (!totals.created && !totals.updated) {
    return '采集成功，未新增或更新职位。保留人工记录 ' + totals.preserved + ' 条，业务跳过 ' + totals.skipped + ' 条。'
  }
  return '采集成功。' + changes
}

export function useCampusCollection(updated: () => void) {
  const sources = ref<api.CampusSource[]>([]), selected = ref<string[]>([]), runs = ref<api.Resource<api.CampusBatch>[]>([])
  const loading = ref(true), submitting = ref(false), refreshing = ref(false), error = ref('')
  const active = computed(() => runs.value.find(run => run.value.status === 'RUNNING'))
  const running = computed(() => Boolean(active.value))
  const latest = computed(() => runs.value[0]?.value)
  const notice = computed(() => {
    if (error.value || loading.value || submitting.value || !latest.value) return ''
    return running.value ? '任务已启动，本页会自动刷新采集进度。' : batchNotice(latest.value)
  })
  let timer: ReturnType<typeof setTimeout> | undefined, disposed = false
  function planPoll() {
    if (timer) clearTimeout(timer)
    if (!disposed && running.value) timer = setTimeout(refresh, 2500)
  }
  async function refresh() {
    if (disposed || refreshing.value) return
    refreshing.value = true
    const previousId = active.value?.id
    try {
      const records = await api.campusRuns()
      if (disposed) return
      runs.value = records
      error.value = ''
      const completed = previousId && records.find(run => run.id === previousId && run.value.status !== 'RUNNING')
      if (completed && completed.value.results.some(row => row.created || row.updated)) updated()
    } catch (e) { error.value = api.messageOf(e) }
    finally { refreshing.value = false; planPoll() }
  }
  async function initialize() {
    loading.value = true; error.value = ''
    try {
      sources.value = await api.campusSources()
      selected.value = sources.value.map(s => s.id)
      await refresh()
    } catch (e) { error.value = api.messageOf(e) }
    finally { loading.value = false }
  }
  async function collect() {
    if (disposed || loading.value || refreshing.value || !selected.value.length || running.value || submitting.value) return
    submitting.value = true; error.value = ''
    try {
      const run = await api.collectCampus([...selected.value])
      if (disposed) return
      runs.value = [run, ...runs.value.filter(r => r.id !== run.id)].slice(0, 30)
      planPoll()
    } catch (e) { const message = api.messageOf(e); await refresh(); error.value = message }
    finally { submitting.value = false }
  }
  function sourceName(id: string) { return sources.value.find(s => s.id === id)?.name || id }
  function dispose() { disposed = true; if (timer) clearTimeout(timer) }
  return { sources, selected, runs, loading, submitting, refreshing, error, notice, running, latest, labels,
    refresh, initialize, collect, sourceName, errorText, failureCounts, dispose }
}
