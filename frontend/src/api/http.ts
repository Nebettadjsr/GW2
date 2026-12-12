import type { ApiErrorBody } from './types'

/**
 * Minimal `fetch` wrapper for the backend HTTP API.
 *
 * The base path is relative by default, so the browser calls the same origin it was served from —
 * the dev server and any deployment proxy forward `/api` to the backend. No other host is ever
 * contacted from the browser. The GW2 key is held by the account session module, never here.
 */
export const API_BASE_PATH: string = import.meta.env.VITE_API_BASE_PATH ?? '/api'
let accountMaxAgeMs: number | null = null
/** Cache policy advertised by our backend; never a frontend guess about freshness. */
export function getAccountMaxAgeMs(): number | null { return accountMaxAgeMs }

/** Remembers the cache policy header of a backend answer, when it carries a usable one. */
export function readAccountMaxAge(response: Response): void {
  const maxAge = Number(response.headers.get('X-Account-Max-Age-Ms'))
  if (Number.isFinite(maxAge) && maxAge > 0) accountMaxAgeMs = maxAge
}

/** A mapped backend failure, carrying the backend's own error code where it supplied one. */
export class ApiRequestError extends Error {
  readonly code: string
  readonly status: number | null
  readonly taskStatusUrl: string | null
  /** Seconds the backend asks the client to wait (feedback 429), otherwise null. */
  readonly retryAfterSeconds: number | null

  constructor(
    message: string, code: string, status: number | null, taskStatusUrl: string | null = null,
    retryAfterSeconds: number | null = null
  ) {
    super(message)
    this.retryAfterSeconds = retryAfterSeconds
    this.name = 'ApiRequestError'
    this.code = code
    this.status = status
    this.taskStatusUrl = taskStatusUrl
  }
}

/** Code used when the request never reached the backend (offline, DNS, proxy down, abort). */
export const UNREACHABLE_CODE = 'BACKEND_UNREACHABLE'
/** Code used when the backend answered with a status but no readable error body. */
export const UNEXPECTED_STATUS_CODE = 'UNEXPECTED_STATUS'

export async function getJson<T>(path: string): Promise<T> {
  return sendJson<T>(path, { method: 'GET', headers: { Accept: 'application/json' } })
}

/**
 * A read whose non-2xx answers are themselves meaningful states (Characters: 403 grant required,
 * 404 unknown, 503 unavailable). A structured body carrying a string `state` is returned as data so
 * the state and reason are never lost; any other failure still throws like `getJson`.
 */
export async function getStateJson<T extends { state: string }>(path: string): Promise<T> {
  return sendJsonAttempt<T>(path, { method: 'GET', headers: { Accept: 'application/json' } }, true, true)
}

/**
 * An authorized plain-text read (owner export). Carries the account headers like any account route and
 * rejects when the account changed while the request or its body was in flight; the caller owns the abort.
 */
export async function getText(path: string, accept: string, signal?: AbortSignal): Promise<string> {
  return (await getTextAttempt(path, accept, signal, true)).text
}

/** An authorized text attachment: the body plus the server-chosen file name (never built by the browser). */
export async function getAttachment(path: string, accept: string, signal?: AbortSignal):
    Promise<{ text: string; filename: string | null }> {
  return getTextAttempt(path, accept, signal, true)
}

function attachmentName(header: string | null): string | null {
  const match = header === null ? null : /filename="([A-Za-z0-9._-]+)"/.exec(header)
  return match?.[1] ?? null
}

async function getTextAttempt(path: string, accept: string, signal: AbortSignal | undefined, mayRecover: boolean):
    Promise<{ text: string; filename: string | null }> {
  const transport = accountTransport !== null && isAccountPath(path) ? accountTransport : null
  const ticket = transport === null ? null : await transport.begin(false)
  let response: Response
  try {
    response = await fetch(`${API_BASE_PATH}${path}`, {
      method: 'GET', headers: { Accept: accept, ...(ticket?.headers ?? {}) }, signal
    })
  } catch (cause) {
    throw new ApiRequestError(`The backend could not be reached (${describeCause(cause)}).`, UNREACHABLE_CODE, null)
  }
  if (transport !== null && ticket !== null && !transport.isCurrent(ticket)) {
    throw accountChanged('request was in flight')
  }
  if (!response.ok) {
    const error = await toRequestError(response)
    if (transport !== null && ticket !== null && mayRecover && !signal?.aborted &&
        (await transport.recover(ticket, error)) && !signal?.aborted) {
      return getTextAttempt(path, accept, signal, false)
    }
    throw error
  }
  const text = await response.text()
  if (transport !== null && ticket !== null && !transport.isCurrent(ticket)) {
    throw accountChanged('response was downloading')
  }
  return { text, filename: attachmentName(response.headers.get('Content-Disposition')) }
}

export async function postJson<T>(path: string, body: unknown, signal?: AbortSignal): Promise<T> {
  return sendJson<T>(path, {
    method: 'POST',
    headers: { Accept: 'application/json', 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
    ...(signal === undefined ? {} : { signal })
  })
}

/** A POST whose success answer (204) has no body. */
export async function postNoContent(path: string): Promise<void> {
  await sendRaw(path, { method: 'POST', headers: { Accept: 'application/json' } }, () => undefined)
}

/** A DELETE whose success answer (204) has no body. */
export async function deleteNoContent(path: string): Promise<void> {
  await sendRaw(path, { method: 'DELETE', headers: { Accept: 'application/json' } }, () => undefined)
}

/** A multipart POST; the browser sets the Content-Type with its boundary, so none is given here. */
export async function postForm<T>(path: string, form: FormData): Promise<T> {
  return sendRaw(path, { method: 'POST', headers: { Accept: 'application/json' }, body: form },
    (response) => response.json() as Promise<T>)
}

/** An authorized binary read (feedback screenshots); the caller owns the abort. */
export async function getBlob(path: string, signal?: AbortSignal): Promise<Blob> {
  return sendRaw(path, { method: 'GET', headers: { Accept: 'image/*' }, ...(signal === undefined ? {} : { signal }) },
    (response) => response.blob())
}

/**
 * One account-transport request with a custom success body: it carries the account headers, discards an
 * answer for a replaced account and retries once after a recovered refusal, like the JSON helpers.
 */
async function sendRaw<T>(
  path: string, init: RequestInit, read: (response: Response) => T | Promise<T>, mayRecover = true
): Promise<T> {
  const transport = accountTransport !== null && isAccountPath(path) ? accountTransport : null
  const ticket = transport === null ? null : await transport.begin(false)
  const attempt = ticket === null ? init
    : { ...init, headers: { ...(init.headers as Record<string, string>), ...ticket.headers } }
  let response: Response
  try {
    response = await fetch(`${API_BASE_PATH}${path}`, attempt)
  } catch (cause) {
    throw new ApiRequestError(`The backend could not be reached (${describeCause(cause)}).`, UNREACHABLE_CODE, null)
  }
  if (transport !== null && ticket !== null && !transport.isCurrent(ticket)) {
    throw accountChanged('request was in flight')
  }
  if (!response.ok) {
    const error = await toRequestError(response)
    if (transport !== null && ticket !== null && mayRecover && !init.signal?.aborted &&
        (await transport.recover(ticket, error)) && !init.signal?.aborted) {
      return sendRaw(path, init, read, false)
    }
    throw error
  }
  const body = await read(response)
  if (transport !== null && ticket !== null && !transport.isCurrent(ticket)) {
    throw accountChanged('response was downloading')
  }
  return body
}

async function sendJson<T>(path: string, init: RequestInit): Promise<T> {
  return sendJsonAttempt<T>(path, init, true, false)
}

/**
 * The account-session hook (`docs/ARCHITECTURE.md`). It is installed once by the application
 * entry point, so the session lifecycle stays in one module and this transport only asks it three
 * things: headers for an account request, whether the answer still belongs to the current account,
 * and whether a refused request is worth one retry after re-proving the retained key.
 */
export interface AccountRequestTicket {
  readonly generation: number
  readonly headers: Record<string, string>
}

export interface AccountTransport {
  begin(sendKey: boolean): Promise<AccountRequestTicket>
  isCurrent(ticket: AccountRequestTicket): boolean
  /** Handles a refused request; resolves true when the caller may repeat it once. */
  recover(ticket: AccountRequestTicket, error: ApiRequestError): Promise<boolean>
}

/** Code of an answer discarded because the account changed while its request was in flight. */
export const ACCOUNT_CHANGED_CODE = 'ACCOUNT_CHANGED'

let accountTransport: AccountTransport | null = null

function accountChanged(stage: string): ApiRequestError {
  return new ApiRequestError(`The account changed while this ${stage}.`, ACCOUNT_CHANGED_CODE, null)
}

export function installAccountTransport(transport: AccountTransport | null): void {
  accountTransport = transport
}

/** Account-scoped backend routes; global routes (game data, prices, icons) carry no account. */
function isAccountPath(path: string): boolean {
  const route = path.split('?')[0] ?? path
  return route.startsWith('/account/') || route.startsWith('/crafting/profit') ||
    route.startsWith('/crafting/discovery') || route === '/mystic-forge/project' || route === '/mystic-forge/path-margins' || route === '/crafting/selector-options' ||
    route.startsWith('/sync/account') || route.startsWith('/sync/full/') || route === '/sync/global' || route.startsWith('/sync/tasks/') || route.startsWith('/system/status') || route.startsWith('/system/operations') || route.startsWith('/system/api-compatibility')
}

/**
 * Only an explicit account refresh trigger needs the key itself. Calculations (Profit, Discovery,
 * detail) are keyless cached reads under a live session; the backend reports a needed refresh
 * instead of re-proving a key.
 */
function sendsKey(path: string, method: string | undefined): boolean {
  if (method !== 'POST') return false
  const route = path.split('?')[0] ?? path
  return route.startsWith('/sync/account')
}

async function sendJsonAttempt<T>(
  path: string,
  init: RequestInit,
  mayRecover: boolean,
  acceptStateBody: boolean
): Promise<T> {
  const transport = accountTransport !== null && isAccountPath(path) ? accountTransport : null
  let attempt = init
  let ticket: AccountRequestTicket | null = null
  if (transport !== null) {
    ticket = await transport.begin(sendsKey(path, init.method))
    attempt = { ...init, headers: { ...(init.headers as Record<string, string>), ...ticket.headers } }
  }

  let response: Response
  try {
    response = await fetch(`${API_BASE_PATH}${path}`, attempt)
  } catch (cause) {
    throw new ApiRequestError(
      `The backend could not be reached (${describeCause(cause)}).`,
      UNREACHABLE_CODE,
      null
    )
  }

  // A late answer for a replaced or disconnected account must never reach the new one.
  if (transport !== null && ticket !== null && !transport.isCurrent(ticket)) {
    throw accountChanged('request was in flight')
  }

  if (path.startsWith('/account/')) readAccountMaxAge(response)
  if (!response.ok && acceptStateBody) {
    const stateBody = await readStateBody<T>(response.clone())
    if (stateBody !== null) {
      if (transport !== null && ticket !== null && !transport.isCurrent(ticket)) {
        throw accountChanged('response was downloading')
      }
      return stateBody
    }
  }
  if (!response.ok) {
    const error = await toRequestError(response)
    if (transport !== null && ticket !== null && mayRecover && (await transport.recover(ticket, error))) {
      return sendJsonAttempt<T>(path, init, false, acceptStateBody)
    }
    throw error
  }
  const body = (await response.json()) as T
  if (transport !== null && ticket !== null && !transport.isCurrent(ticket)) {
    throw accountChanged('response was downloading')
  }
  return body
}

export async function toRequestError(response: Response): Promise<ApiRequestError> {
  const body = await readErrorBody(response)
  if (body === null) {
    return new ApiRequestError(
      `The backend answered with HTTP ${response.status}.`,
      UNEXPECTED_STATUS_CODE,
      response.status
    )
  }
  return new ApiRequestError(body.message, body.error, response.status, body.taskStatusUrl ?? null,
    typeof body.retryAfterSeconds === 'number' ? body.retryAfterSeconds : null)
}

async function readStateBody<T>(response: Response): Promise<T | null> {
  try {
    const parsed: unknown = await response.json()
    return typeof parsed === 'object' && parsed !== null && typeof (parsed as { state?: unknown }).state === 'string'
      ? (parsed as T)
      : null
  } catch {
    return null
  }
}

async function readErrorBody(response: Response): Promise<ApiErrorBody | null> {
  try {
    const parsed: unknown = await response.json()
    if (
      typeof parsed === 'object' &&
      parsed !== null &&
      typeof (parsed as ApiErrorBody).error === 'string' &&
      typeof (parsed as ApiErrorBody).message === 'string'
    ) {
      return parsed as ApiErrorBody
    }
    return null
  } catch {
    return null
  }
}

function describeCause(cause: unknown): string {
  return cause instanceof Error ? cause.message : String(cause)
}
