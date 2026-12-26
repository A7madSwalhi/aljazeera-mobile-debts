import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { api, ApiError, onUnauthorized } from './client.ts'

const fetchMock = vi.fn<typeof fetch>()
const csrf = { headerName: 'X-CSRF-TOKEN', token: 'token-1' }

function answer(status: number, body?: unknown) {
  const text = body === undefined || typeof body === 'string' ? body : JSON.stringify(body)
  fetchMock.mockResolvedValueOnce(new Response(text ?? null, { status }))
}

const headersOf = (call: number) => new Headers(fetchMock.mock.calls[call][1]?.headers)
const failure = (request: Promise<unknown>) =>
  request.then(
    () => expect.fail('should have failed'),
    (error: unknown) => {
      expect(error).toBeInstanceOf(ApiError)
      return error as ApiError
    },
  )

beforeEach(() => vi.stubGlobal('fetch', fetchMock))
afterEach(() => {
  vi.unstubAllGlobals()
  fetchMock.mockReset()
  onUnauthorized(() => {})
})

describe('requests', () => {
  it('reads without asking for a CSRF token, and keeps amounts as text', async () => {
    answer(200, { balance: '150.000' })
    expect(await api.get('/api/customers/1')).toEqual({ balance: '150.000' })
    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(headersOf(0).has('X-CSRF-TOKEN')).toBe(false)
  })

  it.each([
    ['POST', () => api.post('/api/payments', { amount: '150.000' }), '{"amount":"150.000"}'],
    ['PUT', () => api.put('/api/settings', { lateDays: 30 }), '{"lateDays":30}'],
    ['POST', () => api.post('/api/auth/logout'), undefined],
    ['DELETE', () => api.delete('/api/categories/1'), undefined],
  ])('%s carries the CSRF token', async (method, request, body) => {
    answer(200, csrf)
    answer(200, { id: 1 })
    expect(await request()).toEqual({ id: 1 })
    expect(fetchMock.mock.calls[0][0]).toBe('/api/auth/csrf')
    expect(fetchMock.mock.calls[1][1]).toMatchObject({ method, body })
    expect(headersOf(1).get('X-CSRF-TOKEN')).toBe('token-1')
    expect(headersOf(1).get('Content-Type')).toBe(body ? 'application/json' : null)
  })

  it('sends a file as it is, without what its name says', async () => {
    answer(200, csrf)
    answer(204)
    const file = new File(['photo'], 'x.jpg', { type: 'image/jpeg' })
    await api.put('/api/products/1/image', file)
    expect(fetchMock.mock.calls[1][1]?.body).toBe(file)
    expect(headersOf(1).get('Content-Type')).toBe('application/octet-stream')
  })

  it('asks for a new token for every change', async () => {
    for (const token of ['before-login', 'after-login']) {
      answer(200, { ...csrf, token })
      answer(204)
      await api.post('/api/auth/login')
    }
    expect([1, 3].map((call) => headersOf(call).get('X-CSRF-TOKEN'))).toEqual([
      'before-login',
      'after-login',
    ])
  })

  it('sends nothing when the token does not arrive', async () => {
    answer(500)
    await failure(api.post('/api/payments', {}))
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('accepts an empty answer', async () => {
    answer(204)
    expect(await api.get('/api/setup')).toBeUndefined()
  })
})

describe('errors', () => {
  it('keeps the code, the message and the errors of each field', async () => {
    answer(422, {
      status: 422,
      code: 'AMOUNT_EXCEEDS_BALANCE',
      detail: 'المبلغ أكبر من المتبقي',
      errors: { amount: 'المتبقي 150.000' },
    })
    expect(await failure(api.get('/api/payments/1'))).toMatchObject({
      status: 422,
      code: 'AMOUNT_EXCEEDS_BALANCE',
      message: 'المبلغ أكبر من المتبقي',
      errors: { amount: 'المتبقي 150.000' },
    })
  })

  it('names the warning that the user may accept', async () => {
    answer(409, { code: 'CONFIRMATION_REQUIRED', detail: 'رقم مكرر', warning: 'DUPLICATE_PHONE' })
    answer(409, { code: 'USERNAME_TAKEN', detail: 'اسم مكرر' })
    expect((await failure(api.get('/api/customers'))).warning).toBe('DUPLICATE_PHONE')
    expect((await failure(api.get('/api/users'))).warning).toBeNull()
  })

  it.each([
    ['a framework error in English', 403, { detail: 'Access Denied' }, 'لا تملك صلاحية'],
    ['a code without a message', 409, { code: 'CONFLICT' }, 'تعارضت العملية'],
    ['an HTML page', 502, '<html>Bad Gateway</html>', 'حدث خطأ في النظام'],
    ['JSON that is not an object', 404, 'null', 'العنصر غير موجود'],
    ['an empty answer', 400, undefined, 'البيانات المرسلة غير صحيحة'],
  ])('turns %s into an Arabic message', async (_, status, body, message) => {
    answer(status, body)
    const error = await failure(api.get('/api/customers'))
    expect(error.message).toContain(message)
    expect(error).toMatchObject({ status, errors: {} })
  })

  it('reports a success that is not JSON', async () => {
    answer(200, '<!doctype html>')
    expect((await failure(api.get('/api/customers'))).message).toContain('حدث خطأ في النظام')
  })

  it('reports a lost connection', async () => {
    fetchMock.mockRejectedValueOnce(new TypeError('Failed to fetch'))
    const error = await failure(api.get('/api/customers'))
    expect(error).toMatchObject({ status: 0, code: null })
    expect(error.message).toContain('تعذر الاتصال بالنظام')
  })

  it('does not turn a request that the page cancelled into an error message', async () => {
    const controller = new AbortController()
    fetchMock.mockImplementationOnce(async (_, options) => {
      controller.abort()
      throw options!.signal!.reason
    })
    await expect(api.get('/api/customers', controller.signal)).rejects.toMatchObject({
      name: 'AbortError',
    })
  })
})

describe('a file', () => {
  it('has the name that the server gives it', async () => {
    fetchMock.mockResolvedValueOnce(
      new Response('%PDF', {
        headers: {
          'Content-Disposition': `attachment; filename="=?UTF-8?Q?x?="; filename*=UTF-8''${encodeURIComponent('تقرير-الزبائن.pdf')}`,
        },
      }),
    )
    const file = await api.download('/api/reports/customers.pdf')
    expect(file.name).toBe('تقرير-الزبائن.pdf')
    expect(await file.content.text()).toBe('%PDF')
  })

  it('fails like any other answer', async () => {
    answer(503, { code: 'PDF_BUSY', detail: 'انتظر قليلًا' })
    expect(await failure(api.download('/api/reports/customers.pdf'))).toMatchObject({
      status: 503,
      code: 'PDF_BUSY',
      message: 'انتظر قليلًا',
    })
  })
})

describe('401', () => {
  it('opens the login page, and still fails', async () => {
    const openLogin = vi.fn()
    onUnauthorized(openLogin)
    answer(401)
    const error = await failure(api.get('/api/customers'))
    expect(error.message).toContain('انتهت الجلسة')
    expect(openLogin).toHaveBeenCalledOnce()
  })

  it('is left to the page that only asks whether there is a session', async () => {
    const openLogin = vi.fn()
    onUnauthorized(openLogin)
    answer(401)
    await failure(api.get('/api/auth/me'))
    expect(openLogin).not.toHaveBeenCalled()
  })

  it.each([403, 404, 500])('%i stays on the page', async (status) => {
    const openLogin = vi.fn()
    onUnauthorized(openLogin)
    answer(status)
    await failure(api.get('/api/customers'))
    expect(openLogin).not.toHaveBeenCalled()
  })
})
