import { expect, it } from 'vitest'
import { newRequestKey } from './request-key.ts'

it('makes a different random UUID every time', () => {
  const keys = Array.from({ length: 200 }, newRequestKey)
  expect(new Set(keys).size).toBe(200)
  for (const key of keys)
    expect(key).toMatch(/^[\da-f]{8}-[\da-f]{4}-4[\da-f]{3}-[89ab][\da-f]{3}-[\da-f]{12}$/)
})
