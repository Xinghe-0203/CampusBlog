import { STORAGE_KEY_PREFIX } from '@/constants'
import { decodeData, encodeData, safeGetItem } from '@/utils/crypto'
import type { User } from '@/types'

export interface Session {
  token: string
  refreshToken: string
  user: User
}

const buckets = ['sessionStorage', 'localStorage'] as const
export const sessionKey = STORAGE_KEY_PREFIX + 'session'
type Bucket = (typeof buckets)[number]
const legacy = ['token', 'refreshToken', 'user', 'remember', 'token_fingerprint', 'xsrf_token']

function remove(bucket: Bucket, key: string) {
  try {
    window[bucket].removeItem(key)
  } catch {
    // Storage may be disabled. Continue clearing the other bucket.
  }
}

export function clearSession(remember: boolean, token: string | null) {
  const bucket = remember ? 'localStorage' : 'sessionStorage'
  if (token && savedSession(bucket)?.token === token) remove(bucket, sessionKey)
}

export function savedSession(bucket: Bucket): Session | null {
  const record = decodeData<Session>(safeGetItem(sessionKey, bucket))
  if (
    !record ||
    !record.user ||
    !Number.isSafeInteger(record.user.id) ||
    record.user.id <= 0 ||
    !['user', 'admin'].includes(record.user.role) ||
    typeof record.user.username !== 'string' ||
    typeof record.token !== 'string' ||
    !record.token ||
    typeof record.refreshToken !== 'string' ||
    !record.refreshToken
  )
    return null
  return record
}

// A single record per login: never combine a user from one store with another store's tokens.
export function restoreSession() {
  for (const bucket of buckets) {
    for (const key of legacy) remove(bucket, STORAGE_KEY_PREFIX + key)
  }
  for (const bucket of buckets) {
    const record = savedSession(bucket)
    if (record) return { ...record, remember: bucket === 'localStorage' }
    remove(bucket, sessionKey)
  }
  return null
}

export function persistSession(session: Session, remember: boolean, freshLogin = false) {
  const bucket = remember ? 'localStorage' : 'sessionStorage'
  // Only the explicit login may change the persistence choice. A tab-local login
  // updating its profile must not erase a different tab's newly remembered session.
  if (freshLogin) remove(remember ? 'sessionStorage' : 'localStorage', sessionKey)
  const value = encodeData(session)
  if (!value) return remove(bucket, sessionKey)
  try {
    window[bucket].setItem(sessionKey, value)
  } catch {
    remove(bucket, sessionKey)
  }
}

// Only a scheduling hint. The server authenticates every protected request.
export function accessExpired(token: string) {
  try {
    const parts = token.split('.')
    if (parts.length !== 3 || !parts[1]) return true
    const { exp } = JSON.parse(atob(parts[1].replace(/-/g, '+').replace(/_/g, '/')))
    return !Number.isFinite(exp) || exp * 1000 <= Date.now()
  } catch {
    return true
  }
}
