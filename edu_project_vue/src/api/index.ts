import axios, { CanceledError, type AxiosError, type InternalAxiosRequestConfig } from 'axios'
import { useUserStore } from '@/stores/user'
import { API_TIMEOUT, MAX_RETRIES, RETRY_DELAY, RETRYABLE_CODES } from '@/constants'
import { requestErrorMessage } from './error'

type Config = InternalAxiosRequestConfig & {
  sessionVersion?: number
  renewalTried?: boolean
  readRetries?: number
}
type ApiError = AxiosError<{ message?: string }> & { userMessage?: string }

const api = axios.create({ baseURL: '/api', timeout: API_TIMEOUT })
const anonymous = new Set(['/user/login', '/user/register', '/user/logout', '/user/refresh'])
const passive = new Set(['get', 'head', 'options'])

function isCurrent(config: Config) {
  return (
    config.sessionVersion === undefined || config.sessionVersion === useUserStore().sessionVersion
  )
}

function assertCurrent(config: Config) {
  if (!isCurrent(config) || config.signal?.aborted)
    throw new CanceledError('会话已切换或请求已取消')
}

function traceId() {
  return Array.from(crypto.getRandomValues(new Uint8Array(16)), (n) =>
    n.toString(16).padStart(2, '0')
  ).join('')
}

// Capture identity synchronously at the call site, before logout/login can change the owner.
api.interceptors.request.use(
  (config: Config) => {
    config.headers.set('X-Trace-Id', traceId())
    if (anonymous.has(config.url ?? '') || config.url?.startsWith('/auth/')) return config
    const store = useUserStore()
    config.sessionVersion ??= store.sessionVersion
    assertCurrent(config)
    if (store.token) config.headers.set('Authorization', 'Bearer ' + store.token)
    return config
  },
  (error) => {
    throw error
  },
  { synchronous: true }
)

function canRetry(error: ApiError, config: Config) {
  return (
    !error.response &&
    !axios.isCancel(error) &&
    passive.has(config.method ?? '') &&
    (config.readRetries ?? 0) < MAX_RETRIES &&
    (RETRYABLE_CODES.some((code) => code === error.code) || error.message === 'Network Error')
  )
}

async function redirectAfterExpiry(version: number) {
  const { default: router } = await import('@/router')
  const store = useUserStore()
  if (store.sessionVersion !== version || store.isLoggedIn) return
  const page = router.currentRoute.value
  // Expired login must not take visitors away from a public article or search.
  if (page.meta.requiresAuth || page.meta.requiresAdmin) {
    await router.replace({ name: 'Login', query: { redirect: page.fullPath } })
  }
}

api.interceptors.response.use(
  (response) => {
    assertCurrent(response.config)
    return response.data
  },
  async (error: ApiError) => {
    if (!error || axios.isCancel(error)) throw error
    const config = error.config as Config | undefined
    if (!config) throw error
    assertCurrent(config)
    error.userMessage = requestErrorMessage(error)

    if (canRetry(error, config)) {
      config.readRetries = (config.readRetries ?? 0) + 1
      const delay = RETRY_DELAY * config.readRetries
      await new Promise((resolve) => setTimeout(resolve, delay))
      assertCurrent(config)
      return api.request(config)
    }

    // Login/register, explicit refresh and logout keep their own credentials and error semantics.
    if (
      error.response?.status !== 401 ||
      config.sessionVersion === undefined ||
      config.renewalTried
    )
      throw error
    const store = useUserStore()
    if (!store.token || !config.headers.has('Authorization')) throw error
    config.renewalTried = true
    // Another pending read may already have renewed the pair before this 401 arrived.
    if (
      config.headers.get('Authorization') === 'Bearer ' + store.token &&
      !(await store.refreshSession())
    ) {
      if (!store.isLoggedIn) await redirectAfterExpiry(store.sessionVersion)
      throw error
    }
    assertCurrent(config)
    if (passive.has(config.method ?? '')) return api.request(config)
    error.userMessage = '登录已更新，请确认操作结果后再试'
    throw error
  }
)

export default api
