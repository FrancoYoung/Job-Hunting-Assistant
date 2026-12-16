import type { MaterialRequirement } from '@/modules/jobs'
import type { Experience } from '@/modules/profile'
import type { ResumeFacts } from '../api/client'

export const maxFacts = 20
export const maxContentLength = 30000
type Material = Experience & { sectionContent?: string }
export const factLength = (fact: Material) => fact.title.length + (fact.sectionContent ?? fact.originalText).length
export const sectionBody = (facts: Pick<ResumeFacts, 'bodyOffsets'> | null, fact: Experience) => {
  const offset = facts?.bodyOffsets?.[fact.factId]
  return typeof offset === 'number' && offset > 0 && offset < fact.originalText.length ?
    fact.originalText.slice(offset) : fact.originalText
}
export const isQaSupplement = (fact: Experience) =>
  (fact.module === 'CUSTOM' && fact.customModule === '对话补充') || fact.title.startsWith('问答补充：')

function withinLimits(facts: Material[]) {
  const ids: string[] = []
  let length = 0
  for (const fact of facts) {
    if (ids.length >= maxFacts) break
    if (length + factLength(fact) > maxContentLength) continue
    ids.push(fact.factId)
    length += factLength(fact)
  }
  return ids
}

/** Only confirmed, usable entries come in. The server owns evidence and validates the submitted IDs again. */
export function planMaterials(facts: Material[], requirements: MaterialRequirement[]) {
  const links = new Map<string, MaterialRequirement[]>()
  for (const requirement of requirements) {
    for (const id of requirement.factIds) {
      const matches = links.get(id) ?? []
      matches.push(requirement)
      links.set(id, matches)
    }
  }
  const primary = facts.filter(fact => !isQaSupplement(fact))
  const general = withinLimits(primary.length ? primary : facts)
  const firstDegree = primary.find(fact => fact.module === 'EDUCATION')
  const candidates = primary.filter(fact => links.has(fact.factId))
  const ranked: Material[] = []
  const covered = new Set<MaterialRequirement>()
  // Choose distinct evidence for as many core requirements as possible before bonus or repeated evidence.
  const rank = (fact: Experience) => {
    let core = 0, bonus = 0
    for (const req of links.get(fact.factId) ?? []) {
      if (covered.has(req)) continue
      if (req.group === 'CORE') core += req.weight
      else bonus += req.weight
    }
    return { core, bonus, applied: Number(['PROJECT', 'INTERNSHIP', 'RESEARCH', 'COMPETITION'].includes(fact.module)) }
  }
  let remaining = maxContentLength - (firstDegree ? factLength(firstDegree) : 0)
  if (firstDegree) {
    ranked.push(firstDegree)
    links.get(firstDegree.factId)?.forEach(req => covered.add(req))
  }
  while (ranked.length < maxFacts) {
    const best = candidates.filter(fact => factLength(fact) <= remaining)
      .map(fact => ({ fact, ...rank(fact) }))
      .sort((a, b) => b.core - a.core || b.bonus - a.bonus || b.applied - a.applied)[0]
    if (!best || !(best.core || best.bonus)) break
    ranked.push(best.fact)
    remaining -= factLength(best.fact)
    links.get(best.fact.factId)?.forEach(req => covered.add(req))
  }
  const suggested = covered.size ? ranked.map(fact => fact.factId) : []
  return { suggested, general, links }
}

export function materialCoverage(requirements: MaterialRequirement[], ids: string[]) {
  const selected = new Set(ids)
  const core = requirements.filter(req => req.group === 'CORE')
  const missing = core.filter(req => !req.factIds.some(id => selected.has(id)))
  return { total: core.length, referenced: core.length - missing.length, missing }
}
