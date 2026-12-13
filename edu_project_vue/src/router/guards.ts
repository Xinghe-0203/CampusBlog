import type { Router } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { toast } from '@/utils/toast'

export function setupGuards(router: Router) {
  router.beforeEach(async (to) => {
    const store = useUserStore()
    const protectedPage = to.meta.requiresAuth || to.meta.requiresAdmin
    if (!protectedPage && !to.meta.guest) return

    const login = { name: 'Login', query: { redirect: to.fullPath } }
    if (store.isLoggedIn) {
      const version = store.sessionVersion
      try {
        const valid = await store.validateToken()
        if (store.sessionVersion !== version && store.isLoggedIn) return false
        if (!valid) {
          if (store.sessionVersion === version) store.resetState()
          if (protectedPage) {
            toast.warning('登录已过期，请重新登录')
            return login
          }
          return
        }
      } catch {
        if (store.sessionVersion !== version) return false
        toast.warning('暂时无法验证登录状态，请检查网络后重试')
        return false
      }
    }
    if (protectedPage && !store.isLoggedIn) {
      toast.warning('请先登录')
      return login
    }
    if (to.meta.requiresAdmin && !store.isAdmin) {
      toast.error('无管理员权限')
      return { name: 'Home' }
    }
    if (to.meta.guest && store.isLoggedIn) return { name: 'Home' }
  })

  router.onError((error) => {
    const chunkFailed =
      error.name === 'ChunkLoadError' ||
      /Loading chunk|dynamically imported module/.test(error.message)
    toast.error(chunkFailed ? '页面加载失败，请刷新重试' : '页面导航失败，请重试')
  })

  router.afterEach((to, _from, failure) => {
    if (!failure)
      document.title = to.meta.title ? String(to.meta.title) + ' - 校园博客' : '校园博客'
  })
}
