import { inject, onScopeDispose, provide, reactive, ref, watch, type InjectionKey } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { circleBookmarksApi } from '@/api/circleBookmarks'
import { useUserStore } from '@/stores/user'
import { toast } from '@/utils/toast'

type BookmarkState = 'loading' | 'saved' | 'available' | 'saving' | 'removing' | 'error'

/** One batch per newly displayed page, shared by every button within that view. */
export function useCircleBookmarks(postIds: () => number[]) {
  const user = useUserStore()
  const router = useRouter()
  const route = useRoute()
  const states = reactive(new Map<number, BookmarkState>())
  const retry = ref(0)

  watch(
    [() => user.sessionVersion, postIds, retry],
    async ([version, visible], [previous], onCleanup) => {
      if (version !== previous || !user.isLoggedIn) states.clear()
      if (!user.isLoggedIn) return
      const ids = new Set(visible)
      for (const id of states.keys()) {
        if (!ids.has(id) && !['saving', 'removing'].includes(states.get(id)!)) states.delete(id)
      }
      const unknown = [...ids].filter(
        (id) => !states.has(id) || states.get(id) === 'loading' || states.get(id) === 'error'
      )
      if (!unknown.length) return
      const controller = new AbortController()
      onCleanup(() => controller.abort())
      for (const id of unknown) states.set(id, 'loading')
      try {
        const { data } = await circleBookmarksApi.status(unknown, controller.signal)
        if (controller.signal.aborted || version !== user.sessionVersion) return
        const saved = new Set(data.map(Number))
        for (const id of unknown) states.set(id, saved.has(id) ? 'saved' : 'available')
      } catch {
        if (controller.signal.aborted || version !== user.sessionVersion) return
        for (const id of unknown) states.set(id, 'error')
      }
    },
    { immediate: true }
  )
  onScopeDispose(() => states.clear())

  function status(id: number): BookmarkState {
    return user.isLoggedIn ? (states.get(id) ?? 'loading') : 'available'
  }

  async function toggle(id: number) {
    if (!user.isLoggedIn) {
      await router.push({ name: 'Login', query: { redirect: route.fullPath } })
      return
    }
    const state = status(id)
    if (state === 'error') {
      retry.value++
      return
    }
    if (state !== 'saved' && state !== 'available') return
    const version = user.sessionVersion
    const remove = state === 'saved'
    states.set(id, remove ? 'removing' : 'saving')
    try {
      const result = await (remove ? circleBookmarksApi.remove(id) : circleBookmarksApi.add(id))
      if (version !== user.sessionVersion || !states.has(id)) return
      if (result.code !== 200 || result.data !== !remove) throw new Error('收藏操作未确认')
      states.set(id, remove ? 'available' : 'saved')
    } catch {
      if (version !== user.sessionVersion || !states.has(id)) return
      // A failed response may still mean the server committed. Re-read before another mutation.
      states.set(id, 'error')
      toast.error('无法确认收藏状态，请点击重试')
    }
  }
  return { status, toggle }
}

const key: InjectionKey<ReturnType<typeof useCircleBookmarks>> = Symbol('circleBookmarks')
export function provideCircleBookmarks(postIds: () => number[]) {
  provide(key, useCircleBookmarks(postIds))
}
export function useProvidedBookmarks() {
  const result = inject(key)
  if (!result) throw new Error('动态收藏按钮缺少列表上下文')
  return result
}
