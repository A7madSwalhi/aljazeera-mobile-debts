import { describe, expect, it } from 'vitest'
import copied from '../tokens.css?raw'

const design = Object.values(
  import.meta.glob<string>('../../../design/tokens.css', {
    query: '?raw',
    import: 'default',
    eager: true,
  }),
)[0]

const sources = Object.entries(
  import.meta.glob<string>(
    [
      './*.{ts,tsx,css}',
      '../{api,dev,layout,pages}/*.{ts,tsx}',
      '../*.{ts,tsx,css}',
      '!../tokens.css',
      '!../**/*.test.*',
    ],
    { query: '?raw', import: 'default', eager: true },
  ),
)

const colors = new Map(
  [...copied.matchAll(/--color-([\w-]+):\s*(#[0-9A-F]{6})/gi)].map(([, name, hex]) => [name, hex]),
)

function luminance(name: string): number {
  const hex = colors.get(name)
  if (!hex) throw new Error(`no token named ${name}`)
  const [r, g, b] = [1, 3, 5].map((start) => {
    const channel = parseInt(hex.slice(start, start + 2), 16) / 255
    return channel <= 0.04045 ? channel / 12.92 : ((channel + 0.055) / 1.055) ** 2.4
  })
  return 0.2126 * r + 0.7152 * g + 0.0722 * b
}

function contrast(text: string, background: string): number {
  const [dark, light] = [luminance(text), luminance(background)].sort((a, b) => a - b)
  return (light + 0.05) / (dark + 0.05)
}

it('uses the approved design tokens unchanged', () => {
  // يحتاج المستودع كاملًا، وليس مجلد frontend وحده
  expect(design, 'design/tokens.css was not found').toContain('--color-green')
  expect(copied).toBe(design)
})

describe('text contrast is at least 4.5:1', () => {
  it.each([
    ['ink', 'paper'],
    ['ink', 'sheet'],
    ['ink', 'row-hover'],
    ['muted', 'paper'],
    ['muted', 'sheet'],
    ['muted', 'row-hover'],
    ['muted', 'line'],
    ['muted', 'line-soft'],
    ['green', 'paper'],
    ['green', 'sheet'],
    ['green', 'row-hover'],
    ['gold-text', 'paper'],
    ['gold-text', 'sheet'],
    ['gold-text', 'row-hover'],
    ['paper', 'green'],
    ['paper', 'green-hover'],
    ['gold-light', 'green'],
    ['paper', 'danger'],
    ['danger', 'sheet'],
    ['ok', 'ok-bg'],
    ['warn', 'warn-bg'],
    ['sheet', 'warn'],
  ])('%s on %s', (text, background) => {
    expect(contrast(text, background)).toBeGreaterThanOrEqual(4.5)
  })
})

describe('source rules', () => {
  it('reads the components and their styles', () => {
    expect(sources.length).toBeGreaterThan(15)
    expect(sources.filter(([, source]) => source === '')).toEqual([])
  })

  it.each(sources)('%s has no written colour and no left or right', (_, source) => {
    expect(source).not.toMatch(/#[0-9a-f]{3,8}\b|\b(rgba?|hsla?|oklch)\(/i)
    expect(source).not.toMatch(
      /\b(m[lr]|p[lr]|left|right|border-[lr]|rounded-[lr])-[\w[]|\btext-(left|right)\b|(margin|padding|border)-(left|right)/,
    )
    expect(source).not.toMatch(/https?:\/\//)
  })
})
