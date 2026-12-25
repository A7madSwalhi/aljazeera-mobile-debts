import { describe, expect, it } from 'vitest'
import { checkFullName, checkPassword, checkUsername, normalizeUsername } from './account-rules.ts'

describe('username', () => {
  it.each(['abc', ' Owner ', 'a.b_c-9', 'a'.repeat(30)])('accepts %j', (username) => {
    expect(checkUsername(username)).toBeUndefined()
  })

  it.each(['', 'ab', 'a'.repeat(31), 'my owner', 'صاحب', '٠٧٩٠', 'a@b.c'])(
    'refuses %j',
    (username) => {
      expect(checkUsername(username)).toBe('اسم المستخدم من 3 إلى 30 حرفًا إنجليزيًا أو رقمًا')
    },
  )

  it('is sent trimmed and in lowercase', () => {
    expect(normalizeUsername(' Owner ')).toBe('owner')
  })
})

it('requires a name that fits its column', () => {
  expect(checkFullName('  ')).toBe('اكتب الاسم')
  expect(checkFullName('س'.repeat(100))).toBeUndefined()
  expect(checkFullName('س'.repeat(101))).toBe('الاسم 100 حرف على الأكثر')
})

describe('password', () => {
  it.each(['a'.repeat(10), 'a'.repeat(72), 'س'.repeat(36)])('accepts %s', (password) => {
    expect(checkPassword(password)).toBeUndefined()
  })

  it.each(['', '123456789', '😀'.repeat(9)])('is 10 characters or more: %j', (password) => {
    expect(checkPassword(password)).toBe('كلمة السر 10 أحرف على الأقل')
  })

  it.each(['a'.repeat(73), 'س'.repeat(37)])('is 72 bytes or less: %s', (password) => {
    expect(checkPassword(password)).toContain('كلمة السر طويلة')
  })
})
