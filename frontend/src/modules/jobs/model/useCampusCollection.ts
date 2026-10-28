import { computed, ref } from 'vue'
import * as api from '../api/business'
export function useCampusCollection(updated: () => void) {
  const sources = ref<api.CampusSource[]>([]), selected = ref<string[]>([]), runs = ref<api.Resource<api.CampusBatch>[]>([])
  const loading = ref(true), submitting = ref(false), error = ref(''), notice = ref('')
  const running = computed(() => runs.value.some(r => r.value.status === 'RUNNING'))
  const labels: Record<string, string> = { QUEUED: '排队中', RUNNING: '采集中', SUCCEEDED: '已完成', PARTIAL: '部分完成', FAILED: '失败' }
  const errors: Record<string, string> = { JOBS_SOURCE_UNAVAILABLE: '来源连接失败，请稍后重试', JOBS_SOURCE_SCHEMA_CHANGED: '官方接口结构有变化，需要维护适配器', JOBS_COLLECTION_INTERRUPTED: '后端重启或任务中断，请重新采集', JOBS_SOME_ITEMS_SKIPPED: '部分记录校验失败，已跳过', JOBS_COLLECTION_FAILED: '采集未完成，请重试并检查后端记录', JOBS_SOURCE_TOO_LARGE: '响应超过采集大小限制' }
  let timer: ReturnType<typeof setTimeout> | undefined, disposed = false
  function planPoll() { if (!disposed && running.value) timer = setTimeout(refresh, 2500) }
  async function refresh() {
    if (timer) clearTimeout(timer)
    const wasRunning = running.value
    try {
      runs.value = await api.campusRuns(); error.value = ''
      if (wasRunning && !running.value) { notice.value = '采集已结束，职位列表已刷新。请核对下方各来源的结果。'; updated() }
    } catch (e) { error.value = api.messageOf(e) }
    finally { planPoll() }
  }
  async function initialize() {
    loading.value = true; error.value = ''
    try { sources.value = await api.campusSources(); selected.value = sources.value.map(s => s.id); await refresh() }
    catch (e) { error.value = api.messageOf(e) }
    finally { loading.value = false }
  }
  async function collect() {
    if (!selected.value.length || running.value || submitting.value) return
    submitting.value = true; error.value = ''; notice.value = ''
    try {
      const run = await api.collectCampus([...selected.value])
      runs.value = [run, ...runs.value.filter(r => r.id !== run.id)].slice(0, 30)
      notice.value = '任务已启动，可以继续管理岗位；本页会自动刷新采集进度。'; planPoll()
    } catch (e) { const message = api.messageOf(e); await refresh(); error.value = message }
    finally { submitting.value = false }
  }
  function sourceName(id: string) { return sources.value.find(s => s.id === id)?.name || id }
  function errorText(code: string) { return errors[code] || (code.startsWith('JOBS_SOURCE_HTTP_') ? '官方来源拒绝或暂时无法响应，请稍后重试' : code) }
  function dispose() { disposed = true; if (timer) clearTimeout(timer) }
  return { sources, selected, runs, loading, submitting, error, notice, running, labels, refresh, initialize, collect, sourceName, errorText, dispose }
}
