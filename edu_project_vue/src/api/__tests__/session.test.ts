import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { AxiosError, type InternalAxiosRequestConfig } from 'axios'
import api from '@/api'
import { useAuthStore } from '@/stores/user'
import { setupGuards } from '@/router/guards'
import { persistSession, savedSession, sessionKey } from '@/stores/session'
import { requestErrorMessage } from '@/api/error'

vi.mock('@/utils/toast', () => ({ toast: { warning: vi.fn(), error: vi.fn() } }))

type Config = InternalAxiosRequestConfig
const originalAdapter = api.defaults.adapter
const stamp = (expiry: number) => 'header.' + btoa(JSON.stringify({ exp: expiry })) + '.sample'
const account = (id = 1) => ({
  id,
  username: 'reader' + id,
  nickname: '同学',
  email: '',
  avatar: '',
  role: 'user' as const
})
const tokens = { token: 'current', refreshToken: 'next' }
const details = { ...account(), ...tokens }
function success(config: Config, data: unknown = null) {
  return {
    config,
    data: { code: 200, message: 'ok', data },
    status: 200,
    statusText: 'OK',
    headers: {}
  }
}
function rejected(config: Config, status = 401) {
  return new AxiosError('rejected', 'ERR_BAD_REQUEST', config, undefined, {
    ...success(config),
    status
  })
}
function deferred() {
  let resolve!: () => void
  const promise = new Promise<void>((done) => {
    resolve = done
  })
  return { promise, resolve }
}
function start() {
  const store = useAuthStore()
  store.user = account()
  store.updateTokens('old', 'old-refresh')
  return store
}
beforeEach(() => {
  setActivePinia(createPinia())
  localStorage.clear()
  sessionStorage.clear()
})
afterEach(() => {
  useAuthStore().$dispose()
  api.defaults.adapter = originalAdapter
  vi.useRealTimers()
})
describe('session persistence and ownership', () => {
  it.each([true, false])(
    'saves one consistent record and restores remember=%s',
    async (remember) => {
      const store = useAuthStore()
      api.defaults.adapter = async (config) => success(config, details)
      expect(
        (await store.login({ username: 'reader', password: 'example', remember })).success
      ).toBe(true)
      const bucket = remember ? 'localStorage' : 'sessionStorage'
      expect(savedSession(bucket)).toEqual({ ...tokens, user: account() })
      expect(savedSession(remember ? 'sessionStorage' : 'localStorage')).toBeNull()
      store.restoreFromStorage()
      expect(store.user?.nickname).toBe('同学')
      expect(store.remember).toBe(remember)
      store.resetState()
      expect(savedSession(bucket)).toBeNull()
    }
  )

  it('never combines partial saved sessions from separate stores', () => {
    localStorage.setItem(sessionKey, btoa(JSON.stringify({ token: 'first' })))
    sessionStorage.setItem(sessionKey, btoa(JSON.stringify({ refreshToken: 'other' })))
    useAuthStore().restoreFromStorage()
    expect(useAuthStore().isLoggedIn).toBe(false)
    expect(localStorage.getItem(sessionKey)).toBeNull()
  })

  it('keeps only the most recent login result, even when the old login returns last', async () => {
    const store = useAuthStore()
    const wait = deferred()
    let calls = 0
    api.defaults.adapter = async (config) => {
      const id = ++calls
      if (id === 1) await wait.promise
      return success(config, { ...details, ...account(id) })
    }
    const first = store.login({ username: 'a', password: 'test' })
    await store.login({ username: 'b', password: 'test' })
    wait.resolve()
    expect((await first).success).toBe(false)
    expect(store.userId).toBe(2)
    expect(store.loading).toBe(false)
  })

  it('signs out locally before logout finishes, without clearing a subsequent login', async () => {
    const store = start()
    const wait = deferred()
    api.defaults.adapter = async (config) => {
      if (config.url === '/user/logout') {
        expect(config.headers.get('Authorization')).toBe('Bearer old')
        await wait.promise
        throw rejected(config)
      }
      return success(config, { ...details, ...account(2) })
    }
    const existing = store.logout()
    expect(store.isLoggedIn).toBe(false)
    await store.login({ username: 'new', password: 'test' })
    wait.resolve()
    await existing
    expect(store.userId).toBe(2)
  })

  it('rejects late responses that belonged to a previous account', async () => {
    const store = start()
    const wait = deferred()
    api.defaults.adapter = async (config) => {
      await wait.promise
      return success(config, { nickname: 'ignored' })
    }
    const old = api.get('/user/1')
    store.resetState()
    store.user = account(2)
    store.updateTokens('changed', 'new-session')
    wait.resolve()
    await expect(old).rejects.toMatchObject({ code: 'ERR_CANCELED' })
    expect(store.userId).toBe(2)
  })

  it('drops late unread counters and coalesces polling', async () => {
    const store = start()
    const wait = deferred()
    const adapter = vi.fn(async (config: Config) => {
      await wait.promise
      return success(config, 8)
    })
    api.defaults.adapter = adapter
    const pair = Promise.all([store.fetchUnreadCounts(), store.fetchUnreadCounts()])
    expect(adapter).toHaveBeenCalledTimes(2)
    store.resetState()
    wait.resolve()
    await pair
    expect(store.totalUnread).toBe(0)
  })
})

describe('cross-tab persistence', () => {
  it('a tab-local session never erases a later remembered login in another tab', () => {
    const store = start()
    persistSession({ ...tokens, user: account(2) }, true)
    store.updateUserInfo({ nickname: 'new' })
    store.resetState()
    expect(savedSession('localStorage')?.user.id).toBe(2)
    expect(savedSession('sessionStorage')).toBeNull()
  })

  it('does not revoke a refreshed record from another tab on a late refusal', async () => {
    const store = start()
    store.remember = true
    store.saveToStorage(true)
    const wait = deferred()
    api.defaults.adapter = async (config) => {
      await wait.promise
      throw rejected(config)
    }
    const renewing = store.refreshSession()
    persistSession({ ...tokens, user: account() }, true)
    wait.resolve()
    await expect(renewing).resolves.toBe(true)
    expect(store.token).toBe('current')
    expect(savedSession('localStorage')?.refreshToken).toBe('next')
  })

  it('does not persist a late success after logout in another remembered tab', async () => {
    const store = start()
    store.remember = true
    store.saveToStorage(true)
    const wait = deferred()
    api.defaults.adapter = async (config) => {
      await wait.promise
      return success(config, tokens)
    }
    const renewing = store.refreshSession()
    localStorage.removeItem(sessionKey)
    wait.resolve()
    await expect(renewing).resolves.toBe(false)
    expect(store.isLoggedIn).toBe(false)
    expect(savedSession('localStorage')).toBeNull()
  })
})

describe('transport renewal and retries', () => {
  it('only refreshes once for concurrent reads and a late unauthorized response', async () => {
    const store = start()
    const wait = deferred()
    let refreshes = 0
    api.defaults.adapter = async (config) => {
      if (config.url === '/user/refresh') {
        refreshes++
        expect(config.headers.get('Authorization')).toBe('Bearer old-refresh')
        return success(config, tokens)
      }
      if (config.headers.get('Authorization') === 'Bearer old') {
        if (config.url === '/later') await wait.promise
        throw rejected(config)
      }
      return success(config, 'done')
    }
    const late = api.get('/later')
    expect(await Promise.all([api.get('/first'), api.get('/second')])).toMatchObject([
      { data: 'done' },
      { data: 'done' }
    ])
    wait.resolve()
    await expect(late).resolves.toMatchObject({ data: 'done' })
    expect(refreshes).toBe(1)
    expect(store.refreshToken).toBe('next')
    expect(savedSession('sessionStorage')?.token).toBe('current')
  })
  it('never restores a session when an expired refresh completes after signout', async () => {
    const store = start()
    const wait = deferred()
    api.defaults.adapter = async (config) => {
      await wait.promise
      return success(config, tokens)
    }
    const task = store.refreshSession()
    store.resetState()
    wait.resolve()
    expect(await task).toBe(false)
    expect(store.isLoggedIn).toBe(false)
    expect(savedSession('sessionStorage')).toBeNull()
  })
  it('does not sign out on temporary refresh failures', async () => {
    const store = start()
    api.defaults.adapter = async (config) => {
      throw rejected(config, 503)
    }
    await expect(store.refreshSession()).rejects.toMatchObject({ response: { status: 503 } })
    expect(store.isLoggedIn).toBe(true)
  })
  it('cannot loop when even the retried read gets a 401', async () => {
    start()
    const adapter = vi.fn(async (config: Config) => {
      if (config.url === '/user/refresh') return success(config, tokens)
      throw rejected(config)
    })
    api.defaults.adapter = adapter
    await expect(api.get('/private')).rejects.toMatchObject({ response: { status: 401 } })
    expect(adapter).toHaveBeenCalledTimes(3)
  })
  it('does not turn a failed login into a session refresh', async () => {
    const store = start()
    const adapter = vi.fn(async (config: Config) => {
      throw rejected(config)
    })
    api.defaults.adapter = adapter
    expect((await store.login({ username: 'a', password: 'test' })).success).toBe(false)
    expect(store.token).toBe('old')
    expect(adapter).toHaveBeenCalledTimes(1)
  })
  it.each(['post', 'put', 'delete', 'patch'])('never replays a timed-out %s', async (method) => {
    start()
    const adapter = vi.fn(async (config: Config) => {
      throw new AxiosError('timeout', 'ECONNABORTED', config)
    })
    api.defaults.adapter = adapter
    await expect(api.request({ method, url: '/post' })).rejects.toMatchObject({
      code: 'ECONNABORTED'
    })
    expect(adapter).toHaveBeenCalledTimes(1)
  })
  it('retries transient read failure and rechecks ownership before reuse', async () => {
    vi.useFakeTimers()
    const store = start()
    const adapter = vi.fn(async (config: Config) => {
      throw new AxiosError('timeout', 'ECONNABORTED', config)
    })
    api.defaults.adapter = adapter
    const result = expect(api.get('/read')).rejects.toMatchObject({ code: 'ERR_CANCELED' })
    await vi.advanceTimersByTimeAsync(20)
    store.resetState()
    await vi.runAllTimersAsync()
    await result
    expect(adapter).toHaveBeenCalledTimes(1)
  })
  it('does not auto-submit a refused write after rotating credentials', async () => {
    start()
    const adapter = vi.fn(async (config: Config) => {
      if (config.url === '/user/refresh') return success(config, tokens)
      throw rejected(config)
    })
    api.defaults.adapter = adapter
    await expect(api.post('/post')).rejects.toMatchObject({
      userMessage: '登录已更新，请确认操作结果后再试'
    })
    expect(adapter).toHaveBeenCalledTimes(2)
  })
  it('uses a human-readable fallback rather than raw transport messages', () => {
    expect(requestErrorMessage(new Error('opaque'), '请稍后再试')).toBe('请稍后再试')
  })
})

describe('real router guards', () => {
  async function navigate(expired: boolean, status = 200) {
    const store = start()
    store.updateTokens(stamp(Date.now() / 1000 + (expired ? -60 : 60)), 'refresh')
    const endpoint = vi.fn(async (config: Config) => {
      if (status !== 200) throw rejected(config, status)
      return success(config, { ...tokens, token: stamp(Date.now() / 1000 + 300) })
    })
    api.defaults.adapter = endpoint
    const component = { template: '<div />' }
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/', component, name: 'Home' },
        { path: '/login', component, name: 'Login', meta: { guest: true } },
        { path: '/drafts', component, name: 'Drafts', meta: { requiresAuth: true } },
        { path: '/admin', component, name: 'Admin', meta: { requiresAdmin: true } }
      ]
    })
    setupGuards(router)
    await router.push('/')
    await router.push('/drafts?tab=all#latest')
    return { store, router, endpoint }
  }
  it('renews expired access before entering a protected route and refuses the admin route', async () => {
    const { router, endpoint } = await navigate(true)
    expect(router.currentRoute.value.name).toBe('Drafts')
    expect(endpoint).toHaveBeenCalledTimes(1)
    await router.push('/admin')
    expect(router.currentRoute.value.name).toBe('Home')
  })
  it('preserves the original target on rejected refresh', async () => {
    const { router, store } = await navigate(true, 401)
    expect(store.isLoggedIn).toBe(false)
    expect(router.currentRoute.value.query.redirect).toBe('/drafts?tab=all#latest')
  })
  it('keeps the current page and login on temporary network trouble', async () => {
    const { router, store } = await navigate(true, 503)
    expect(store.isLoggedIn).toBe(true)
    expect(router.currentRoute.value.name).toBe('Home')
  })
})
