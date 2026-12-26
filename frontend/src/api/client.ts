/** The only way the app talks to the server. Amounts are strings in both directions. */

type Path = `/api/${string}`
type Method = 'GET' | 'HEAD' | 'POST' | 'PUT' | 'DELETE'

export class ApiError extends Error {
  /** HTTP status, or 0 when no answer arrived. */
  readonly status: number
  /** The fixed code from the server, such as AMOUNT_EXCEEDS_BALANCE. */
  readonly code: string | null
  /** Arabic message for each field. */
  readonly errors: Record<string, string>
  /**
   * With CONFIRMATION_REQUIRED: what the user has to accept, such as DUPLICATE_PHONE. Send the same
   * request again with it in `confirmed`.
   */
  readonly warning: string | null
  /** What came with the warning, such as the current prices. */
  readonly data: Record<string, unknown>

  constructor(
    status: number,
    message: string,
    code: string | null = null,
    errors: Record<string, string> = {},
    warning: string | null = null,
    data: Record<string, unknown> = {},
  ) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.errors = errors
    this.warning = warning
    this.data = data
  }
}

const NO_CONNECTION = 'تعذر الاتصال بالنظام. تأكد أنه يعمل ثم حاول مرة أخرى.'
const UNEXPECTED = 'حدث خطأ في النظام. حاول مرة أخرى.'

/** For answers without a message of ours. */
const statusMessages: Record<number, string> = {
  400: 'البيانات المرسلة غير صحيحة. راجعها ثم حاول مرة أخرى.',
  401: 'انتهت الجلسة. سجّل الدخول مرة أخرى.',
  403: 'لا تملك صلاحية لهذه العملية.',
  404: 'العنصر غير موجود.',
  409: 'تعارضت العملية مع بيانات محفوظة. حدّث الصفحة ثم حاول مرة أخرى.',
  422: 'البيانات المرسلة غير صحيحة. راجعها ثم حاول مرة أخرى.',
}

let unauthorizedHandler = () => {}

/** Called when a request needs a session and there is none, to open the login page. */
export function onUnauthorized(handler: () => void) {
  unauthorizedHandler = handler
}

let passwordChangeHandler = () => {}

/** Called when the server refuses a request until the user changes a temporary password. */
export function onPasswordChangeRequired(handler: () => void) {
  passwordChangeHandler = handler
}

export const api = {
  get: <T>(path: Path, signal?: AbortSignal) => send<T>('GET', path, undefined, signal),
  /** Whether a GET would succeed, without its content. A refusal has a status but no message. */
  head: (path: Path) => send<void>('HEAD', path),
  post: <T>(path: Path, body?: unknown) => change<T>('POST', path, body),
  put: <T>(path: Path, body?: unknown) => change<T>('PUT', path, body),
  delete: <T>(path: Path) => change<T>('DELETE', path),
  /** A file, with the name that the server gives it. */
  download: (path: Path, signal?: AbortSignal) =>
    request('GET', path, readFile, { signal, accept: '*/*' }),
}

export type DownloadedFile = { name: string; content: Blob }

/** Asks for a new CSRF token every time: a kept one stops working after login and logout. */
async function change<T>(method: Method, path: Path, body?: unknown): Promise<T> {
  const csrf = await send<{ headerName: string; token: string }>('GET', '/api/auth/csrf')
  return send<T>(method, path, body, undefined, { [csrf.headerName]: csrf.token })
}

async function send<T>(
  method: Method,
  path: Path,
  body?: unknown,
  signal?: AbortSignal,
  headers: Record<string, string> = {},
): Promise<T> {
  const { status, text } = await request(
    method,
    path,
    async (response) => ({ status: response.status, text: await response.text() }),
    { body, signal, headers },
  )
  if (text === '') return undefined as T
  try {
    return JSON.parse(text) as T
  } catch {
    throw new ApiError(status, UNEXPECTED)
  }
}

type RequestOptions = {
  body?: unknown
  signal?: AbortSignal
  headers?: Record<string, string>
  accept?: string
}

/** @param read takes what it needs from a good answer */
async function request<T>(
  method: Method,
  path: Path,
  read: (response: Response) => Promise<T>,
  { body, signal, headers, accept = 'application/json' }: RequestOptions,
): Promise<T> {
  let response: Response
  let refusal: string
  try {
    response = await fetch(path, {
      method,
      signal,
      headers: {
        Accept: `${accept}, application/problem+json`,
        ...(body === undefined ? {} : { 'Content-Type': contentType(body) }),
        ...headers,
      },
      body: body === undefined || body instanceof Blob ? body : JSON.stringify(body),
    })
    if (response.ok) return await read(response)
    refusal = await response.text()
  } catch (error) {
    // Cancelled by the page itself, which is not a failure to show
    if (signal?.aborted) throw error
    throw new ApiError(0, NO_CONNECTION)
  }

  // The pages ask for the user before they open, and go to the login themselves
  if (response.status === 401 && path !== '/api/auth/me') unauthorizedHandler()
  const error = toApiError(response.status, refusal)
  if (error.code === 'PASSWORD_CHANGE_REQUIRED') passwordChangeHandler()
  throw error
}

async function readFile(response: Response): Promise<DownloadedFile> {
  const disposition = response.headers.get('Content-Disposition') ?? ''
  const name = /filename\*=UTF-8''([^;]+)/i.exec(disposition)?.[1] ?? ''
  return { name: decodeURIComponent(name), content: await response.blob() }
}

/** A file is sent as it is. The server reads its type from its content. */
const contentType = (body: unknown) =>
  body instanceof Blob ? 'application/octet-stream' : 'application/json'

function toApiError(status: number, text: string): ApiError {
  const fallback = statusMessages[status] ?? UNEXPECTED
  const problem = parseObject(text)
  // Without our code the text comes from the framework or a proxy, in English
  if (typeof problem.code !== 'string') return new ApiError(status, fallback)
  return new ApiError(
    status,
    typeof problem.detail === 'string' && problem.detail ? problem.detail : fallback,
    problem.code,
    (problem.errors ?? {}) as Record<string, string>,
    typeof problem.warning === 'string' ? problem.warning : null,
    (problem.data ?? {}) as Record<string, unknown>,
  )
}

function parseObject(text: string): Record<string, unknown> {
  try {
    return Object(JSON.parse(text))
  } catch {
    return {}
  }
}
