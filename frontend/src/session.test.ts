import { describe, expect, it } from 'vitest'
import { loginPathFrom, requestedPage } from './session.ts'

describe('the page to return to after the login', () => {
  it.each(['/customers', '/customers/12?q=%D8%B9%D9%84%D9%8A&page=2', '/no-such-page'])(
    'is kept for %s',
    (page) => {
      const [path, search = ''] = page.split('?')
      const login = loginPathFrom({ pathname: path, search: search && `?${search}` })
      expect(login).toMatch(/^\/login\?from=/)
      expect(requestedPage(login.slice('/login'.length))).toBe(page)
    },
  )

  it('is not written for the first page', () => {
    expect(loginPathFrom({ pathname: '/', search: '' })).toBe('/login')
    expect(requestedPage('')).toBe('/')
  })

  it.each([
    'https://evil.example/customers',
    '//evil.example',
    '/\\evil.example',
    '\\\\evil.example',
    '/\t/evil.example',
    '/.//evil.example',
    '/customers/..//evil.example',
    'javascript:alert(1)',
    'http://',
    '/login',
    '/login?from=/customers',
  ])('is the first page for %j', (from) => {
    expect(requestedPage(`?${new URLSearchParams({ from })}`)).toBe('/')
  })
})
