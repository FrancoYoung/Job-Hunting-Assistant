import { readonly, ref } from 'vue'

export function requiresFeatureLogin(path: string) {
  return /^\/(?:applications|community|profile|resumes|ai-tools)(?:\/|$)/i.test(path)
}

export function createFeatureLoginPrompt() {
  const destination = ref<string | null>(null)
  return {
    destination: readonly(destination),
    open(path: string) { destination.value = path },
    close() { destination.value = null },
  }
}
const prompt = createFeatureLoginPrompt()
export function useFeatureLoginPrompt() { return prompt }
