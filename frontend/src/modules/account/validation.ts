import type { AccountCredentials } from './api/types'

export interface CredentialErrors { username?: string; password?: string; confirmPassword?: string }

export function validatePasswordChange(currentPassword: string, newPassword: string, confirmation: string) {
  const errors: { currentPassword?: string; newPassword?: string; confirmation?: string } = {}
  if ([...currentPassword].length < 12 || [...currentPassword].length > 128) errors.currentPassword = '请输入 12–128 个字符的当前密码。'
  if ([...newPassword].length < 12 || [...newPassword].length > 128) errors.newPassword = '新密码须为 12–128 个字符。'
  else if (newPassword === currentPassword) errors.newPassword = '新密码须与当前密码不同。'
  if (newPassword !== confirmation) errors.confirmation = '两次输入的新密码不一致。'
  return errors
}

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
