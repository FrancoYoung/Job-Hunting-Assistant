import { computed, ref, watch } from 'vue'
import { getMaterialEvidence, getTargetDetails, type JobTargetDetails, type MaterialEvidence } from '@/modules/jobs'
import { usableExperience } from '@/modules/profile'
import { getResumeFacts, type ResumeFacts } from '../api/client'
import { factLength, materialCoverage, maxContentLength, maxFacts, planMaterials, sectionBody } from './materials'

export function useResumeMaterials() {
  const facts = ref<ResumeFacts | null>(null), target = ref<JobTargetDetails | null>(null)
  const loadingFacts = ref(false), loadingTarget = ref(false), matching = ref(false)
  const factsError = ref(''), targetError = ref(''), matchError = ref(''), stale = ref(false)
  const requestedTarget = ref(''), evidence = ref<MaterialEvidence | null>(null)
  const selected = ref<string[]>([]), manual = ref(false)
  const usable = computed(() => facts.value?.experiences.filter(usableExperience)
    .map(fact => ({ ...fact, sectionContent: sectionBody(facts.value, fact) })) ?? [])
  const selection = computed(() => new Map(selected.value.map((id, index) => [id, index])))
  const length = computed(() => usable.value.reduce((sum, f) => sum + (selection.value.has(f.factId) ? factLength(f) : 0), 0))
  const valid = computed(() => selected.value.length > 0 && selected.value.length <= maxFacts && length.value <= maxContentLength)
  const plan = computed(() => planMaterials(usable.value, evidence.value?.requirements ?? []))
  const coverage = computed(() => materialCoverage(evidence.value?.requirements ?? [], selected.value))
  const ordered = computed(() => [...usable.value].sort((a, b) =>
    (selection.value.get(a.factId) ?? Infinity) - (selection.value.get(b.factId) ?? Infinity)))
  const loading = computed(() => loadingFacts.value || loadingTarget.value || matching.value)
  let factsRun = 0, targetRun = 0, matchRun = 0

  function choose(ids: string[], custom = true) {
    selected.value = [...ids]
    manual.value = custom
  }
  function move(index: number, delta: number) {
    const to = index + delta
    if (index < 0 || to < 0 || to >= selected.value.length) return
    const ids = [...selected.value]
    ids.splice(to, 0, ...ids.splice(index, 1))
    choose(ids)
  }
  function reset() {
    factsRun++; targetRun++; matchRun++
    facts.value = null; target.value = null; evidence.value = null; requestedTarget.value = ''
    factsError.value = ''; targetError.value = ''; matchError.value = ''; stale.value = false
    loadingFacts.value = false; loadingTarget.value = false; matching.value = false
    choose([], false)
  }
  async function readFacts() {
    const run = ++factsRun
    loadingFacts.value = true; factsError.value = ''
    try {
      const value = await getResumeFacts()
      if (run !== factsRun) return
      facts.value = value
      const available = new Set(usable.value.map(f => f.factId))
      if (manual.value) selected.value = selected.value.filter(id => available.has(id))
    } catch (e) {
      if (run === factsRun) factsError.value = e instanceof Error ? e.message : '读取经历失败。'
    } finally { if (run === factsRun) loadingFacts.value = false }
  }
  function pick(job: JobTargetDetails | null) {
    targetRun++
    requestedTarget.value = job?.target.targetId ?? ''
    loadingTarget.value = false; targetError.value = ''; target.value = job
  }
  async function readTarget(id: string) {
    if (!id) { pick(null); return }
    const run = ++targetRun
    requestedTarget.value = id; loadingTarget.value = true; targetError.value = ''
    try {
      const value = await getTargetDetails(id)
      if (run === targetRun) pick(value)
    } catch {
      if (run !== targetRun) return
      target.value = null; loadingTarget.value = false
      targetError.value = '暂时无法读取目标岗位，请重试或重新选择。'
    }
  }
  function refresh(id = requestedTarget.value) {
    stale.value = false
    void readFacts()
    void readTarget(id)
  }
  async function suggest() {
    const run = ++matchRun
    evidence.value = null; matchError.value = ''; matching.value = false
    if (!manual.value) choose([], false)
    if (!facts.value || loadingFacts.value || loadingTarget.value || targetError.value || factsError.value) return
    if (!target.value) { if (!manual.value) choose(plan.value.general, false); return }
    if (!usable.value.length) return
    const { targetId, revision } = target.value.target, profileRevision = facts.value.revision
    matching.value = true
    try {
      const result = await getMaterialEvidence(targetId, profileRevision)
      if (run !== matchRun) return
      if (result.profileRevision !== profileRevision || result.targetId !== targetId || result.targetRevision !== revision) {
        stale.value = true
        return
      }
      evidence.value = result
      if (!manual.value) choose(plan.value.suggested, false)
    } catch (e) {
      if (run !== matchRun) return
      if ((e as { status?: number })?.status === 409) stale.value = true
      else matchError.value = '未能读取选材建议，可以手动选择经历。'
    } finally { if (run === matchRun) matching.value = false }
  }
  watch([facts, target, loadingFacts, loadingTarget, targetError, factsError], () => void suggest())
  return { facts, target, requestedTarget, loading, loadingFacts, loadingTarget, matching, factsError, targetError,
    matchError, stale, selected, manual, usable, ordered, selection, length, valid, plan, coverage, evidence,
    choose, move, reset, readFacts, readTarget, refresh, pick, suggest }
}
