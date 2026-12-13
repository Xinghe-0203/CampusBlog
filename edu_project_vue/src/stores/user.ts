import { defineStore } from 'pinia'
import { ref, computed, onScopeDispose } from 'vue'
import { notificationApi } from '@/api/notification'
import { messageApi } from '@/api/message'
import { userApi } from '@/api/user'
import { requestErrorMessage } from '@/api/error'
import {
  accessExpired,
  clearSession,
  persistSession,
  restoreSession,
  savedSession,
  sessionKey
} from './session'
import type {
  User,
  LoginRequest,
  RegisterRequest,
  ChangePasswordRequest,
  UpdateProfileRequest
} from '@/types'

type Outcome = { success: boolean; message?: string }
const stale = (): Outcome => ({ success: false, message: '当前登录状态已改变' })

export const useAuthStore = defineStore('auth', () => {
  const token = ref<string | null>(null)
  const refreshToken = ref<string | null>(null)
  const user = ref<User | null>(null)
  const remember = ref(false)
  const busy = ref(0)
  const loading = computed(() => busy.value > 0)
  const isLoggedIn = computed(() => !!token.value && !!user.value)
  const isAdmin = computed(() => user.value?.role === 'admin')
  const userId = computed(() => user.value?.id)
  const username = computed(() => user.value?.username)
  const avatar = computed(() => user.value?.avatar)
  const nickname = computed(() => user.value?.nickname || user.value?.username)
  const unreadNotifications = ref(0)
  const unreadMessages = ref(0)
  const totalUnread = computed(() => unreadNotifications.value + unreadMessages.value)

  // A renewal keeps this version; switching accounts or signing out invalidates every old callback.
  const sessionVersion = ref(0)
  let loginAttempt = 0
  let renewal: Promise<boolean> | null = null
  let counts: Promise<void> | null = null

  function saveToStorage(freshLogin = false) {
    if (token.value && refreshToken.value && user.value) {
      persistSession(
        { token: token.value, refreshToken: refreshToken.value, user: user.value },
        remember.value,
        freshLogin
      )
    }
  }

  function forget() {
    sessionVersion.value++
    loginAttempt++
    renewal = counts = null
    busy.value = 0
    user.value = token.value = refreshToken.value = null
    remember.value = false
    unreadNotifications.value = unreadMessages.value = 0
  }

  function clearStorage() {
    clearSession(remember.value, token.value)
  }

  function resetState() {
    clearStorage()
    forget()
  }

  function restoreFromStorage() {
    const saved = restoreSession()
    forget()
    if (!saved) return
    user.value = saved.user
    token.value = saved.token
    refreshToken.value = saved.refreshToken
    remember.value = saved.remember
  }

  // A logout in another tab must not be undone by an older in-flight response here.
  function syncSession(event: StorageEvent) {
    if (!remember.value || (event.key !== null && event.key !== sessionKey)) return
    const saved = savedSession('localStorage')
    if (!saved || saved.user.id !== userId.value) return forget()
    if (saved.token !== token.value) {
      sessionVersion.value++
      renewal = counts = null
      busy.value = 0
      user.value = saved.user
      token.value = saved.token
      refreshToken.value = saved.refreshToken
    }
  }
  window.addEventListener('storage', syncSession)
  onScopeDispose(() => window.removeEventListener('storage', syncSession))

  function updateTokens(access: string, refresh: string, freshLogin = false) {
    token.value = access
    refreshToken.value = refresh
    saveToStorage(freshLogin)
  }

  function refreshSession(): Promise<boolean> {
    if (renewal) return renewal
    const refresh = refreshToken.value
    if (!refresh || !isLoggedIn.value) {
      resetState()
      return Promise.resolve(false)
    }
    const version = sessionVersion.value
    // Another tab may rotate this pair before this tab gets its storage event.
    const shared = remember.value && savedSession('localStorage')?.refreshToken === refresh
    const reconcile = () => {
      if (!shared) return undefined
      const saved = savedSession('localStorage')
      if (!saved || saved.user.id !== userId.value) {
        forget()
        return false
      }
      if (saved.refreshToken === refresh) return undefined
      token.value = saved.token
      refreshToken.value = saved.refreshToken
      user.value = saved.user
      return true
    }
    const task = userApi
      .refreshToken(refresh)
      .then(({ data }) => {
        if (version !== sessionVersion.value || refresh !== refreshToken.value) return false
        const synchronized = reconcile()
        if (synchronized !== undefined) return synchronized
        if (!data?.token || !data.refreshToken || (data.id != null && data.id !== userId.value)) {
          resetState()
          return false
        }
        if (user.value && data.role) user.value.role = data.role
        updateTokens(data.token, data.refreshToken)
        return true
      })
      .catch((reason: unknown) => {
        if (version !== sessionVersion.value || refresh !== refreshToken.value) return false
        const synchronized = reconcile()
        if (synchronized !== undefined) return synchronized
        const status = (reason as { response?: { status?: number } })?.response?.status
        if (status === 400 || status === 401 || status === 403) {
          resetState()
          return false
        }
        // A temporary outage does not prove that the user's credentials are invalid.
        throw reason
      })
      .finally(() => {
        if (renewal === task) renewal = null
      })
    renewal = task
    return task
  }

  async function validateToken() {
    if (!token.value) return false
    if (!accessExpired(token.value)) return true
    if (!refreshToken.value) return false
    return refreshSession()
  }

  async function login(credentials: LoginRequest): Promise<Outcome> {
    const attempt = ++loginAttempt
    const version = sessionVersion.value
    busy.value++
    try {
      const { data } = await userApi.login(credentials)
      if (attempt !== loginAttempt || version !== sessionVersion.value) return stale()
      if (
        !data?.token ||
        !data.refreshToken ||
        !data.id ||
        !data.username ||
        !['user', 'admin'].includes(data.role)
      ) {
        return { success: false, message: '登录失败，服务器响应异常' }
      }
      forget()
      const { id, username, nickname, avatar, email, role } = data
      user.value = { id, username, nickname, avatar, email, role }
      remember.value = !!credentials.remember
      updateTokens(data.token, data.refreshToken, true)
      return { success: true }
    } catch (reason) {
      return { success: false, message: requestErrorMessage(reason, '登录失败') }
    } finally {
      if (version === sessionVersion.value) busy.value--
    }
  }

  async function logout() {
    const access = token.value
    resetState()
    if (!access) return
    try {
      await userApi.logout(access)
    } catch {
      // Keep the browser signed out even while offline.
    }
  }

  async function accountAction(
    run: () => Promise<unknown>,
    fallback: string,
    after?: () => void
  ): Promise<Outcome> {
    const version = sessionVersion.value
    busy.value++
    try {
      await run()
      if (version !== sessionVersion.value) return stale()
      after?.()
      return { success: true }
    } catch (reason) {
      return { success: false, message: requestErrorMessage(reason, fallback) }
    } finally {
      if (version === sessionVersion.value) busy.value--
    }
  }

  function updateUserInfo(changes: Partial<User>) {
    if (!user.value) return
    const fields = [
      'username',
      'nickname',
      'avatar',
      'email',
      'coverImage',
      'bio',
      'gender',
      'birthday',
      'phone',
      'school',
      'major',
      'grade',
      'signature'
    ] as const
    for (const key of fields) {
      if (Object.prototype.hasOwnProperty.call(changes, key))
        Object.assign(user.value, { [key]: changes[key] })
    }
    saveToStorage()
  }

  function updateProfile(changes: UpdateProfileRequest) {
    const sent = { ...changes }
    return accountAction(
      () => userApi.updateProfile(sent),
      '更新失败',
      () => updateUserInfo(sent)
    )
  }

  function fetchUnreadCounts(): Promise<void> {
    if (!isLoggedIn.value) return Promise.resolve()
    if (counts) return counts
    const version = sessionVersion.value
    const task = Promise.allSettled([notificationApi.getUnreadCount(), messageApi.getUnreadCount()])
      .then(([notifications, messages]) => {
        if (version !== sessionVersion.value) return
        if (notifications.status === 'fulfilled')
          unreadNotifications.value = notifications.value.data ?? 0
        if (messages.status === 'fulfilled') unreadMessages.value = messages.value.data ?? 0
      })
      .finally(() => {
        if (counts === task) counts = null
      })
    counts = task
    return task
  }

  return {
    token,
    refreshToken,
    user,
    remember,
    loading,
    sessionVersion,
    isLoggedIn,
    isAdmin,
    userId,
    username,
    avatar,
    nickname,
    unreadNotifications,
    unreadMessages,
    totalUnread,
    saveToStorage,
    clearStorage,
    restoreFromStorage,
    resetState,
    validateToken,
    refreshSession,
    login,
    logout,
    register: (data: RegisterRequest) => accountAction(() => userApi.register(data), '注册失败'),
    changePassword: (data: ChangePasswordRequest) =>
      accountAction(() => userApi.changePassword(data), '修改密码失败', resetState),
    updateTokens,
    updateUserInfo,
    updateProfile,
    updateAvatar: (avatar: string) => updateUserInfo({ avatar }),
    updateCoverImage: (coverImage: string) => updateUserInfo({ coverImage }),
    fetchUnreadCounts,
    incrementNotifications: (count = 1) => {
      unreadNotifications.value += count
    },
    incrementMessages: (count = 1) => {
      unreadMessages.value += count
    }
  }
})

export const useUserStore = useAuthStore
