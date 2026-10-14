import { describe, expect, it } from 'vitest'
import { validateCredentials } from './validation'

describe('account form validation', () => {
  it('uses Unicode code points rather than UTF-16 units for password limits', () => {
    expect(validateCredentials({ username: 'student_1', password: '😀'.repeat(11) }).password).toBeDefined()
    expect(validateCredentials({ username: 'student_1', password: '😀'.repeat(128) })).toEqual({})
    expect(validateCredentials({ username: 'student_1', password: '😀'.repeat(129) }).password).toBeDefined()
  })
  it('allows spaces in passwords and trims only the username', () => {
    expect(validateCredentials({ username: ' Student_1 ', password: ' twelve chars ' }, ' twelve chars ')).toEqual({})
    expect(validateCredentials({ username: 'Student_1', password: ' twelve chars ' }, 'twelve chars').confirmPassword).toBeDefined()
  })
  it('rejects unsupported usernames and mismatched confirmation', () => {
    expect(validateCredentials({ username: '学生用户', password: 'twelve chars!' }, 'different')).toMatchObject({ username: expect.any(String), confirmPassword: expect.any(String) })
  })
})
