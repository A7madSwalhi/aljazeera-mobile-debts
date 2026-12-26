import { expect, it } from 'vitest'
import { checkReason, cleanReason } from './void-reason.ts'

it('needs a reason that fits', () => {
  expect(checkReason('')).toBe('اكتب السبب')
  expect(checkReason(' \n ')).toBe('اكتب السبب')
  expect(checkReason('س'.repeat(301))).toBe('السبب 300 حرف على الأكثر')
  expect(checkReason(` ${'س'.repeat(300)} `)).toBeUndefined()
  expect(cleanReason('  سعر \n خاطئ ')).toBe('سعر خاطئ')
})
