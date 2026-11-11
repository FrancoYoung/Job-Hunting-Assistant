import { accountRequest } from './accountRequest'
export type TranslationLanguage = 'zh-CN' | 'en'
export interface TranslationInput { text: string; sourceLanguage: TranslationLanguage; targetLanguage: TranslationLanguage; externalProcessingConsent: boolean }
export interface TranslationResult { translatedText: string; sourceLanguage: TranslationLanguage; targetLanguage: TranslationLanguage }
export const translateText = (input: TranslationInput) => accountRequest<TranslationResult>('/api/ai-tools/translation', {
  method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(input),
})
