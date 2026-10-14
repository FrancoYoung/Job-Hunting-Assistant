import type { AccountCredentials } from './api/types'

export interface CredentialErrors { username?: string; password?: string; confirmPassword?: string }

export function validateCredentials(credentials: AccountCredentials, confirmPassword?: string): CredentialErrors {
  const errors: CredentialErrors = {}
  if (!/^[A-Za-z0-9_]{4,32}$/.test(credentials.username.trim())) {
    errors.username = '用户名须为 4–32 位英文字母、数字或下划线。'
  }
  const passwordLength = [...credentials.password].length
  if (passwordLength < 12 || passwordLength > 128) {
    errors.password = '密码须为 12–128 个字符，可包含空格，不会自动裁剪。'
  }
  if (confirmPassword !== undefined && credentials.password !== confirmPassword) {
    errors.confirmPassword = '两次输入的密码不一致。'
  }
  return errors
}
