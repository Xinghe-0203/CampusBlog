import { describe, expect, it, vi } from 'vitest'
import { effectScope, nextTick, reactive } from 'vue'
import { createPinia } from 'pinia'
import { campusDefaults, readAppearance, useCampusAppearance } from '../useCampusAppearance'
import { pageNumber, useCampusFeed } from '../useCampusFeed'
import { useThemeStore } from '@/stores/theme'

const query = reactive({ sort: 'latest', page: '1' })
const getPostList = vi.fn()
const replace = vi.fn()
vi.mock('vue-router', () => ({
  useRoute: () => ({ query }),
  useRouter: () => ({ replace, push: vi.fn() })
}))
vi.mock('@/api/post', () => ({
  postApi: { getPostList: (...args: unknown[]) => getPostList(...args) }
}))

describe('campus display preferences', () => {
  it('rejects malformed and extreme values while allowing opt-outs', () => {
    expect(readAppearance('{')).toEqual(campusDefaults)
    expect(readAppearance('null')).toEqual(campusDefaults)
    expect(
      readAppearance('{"radius":0,"blur":99,"fontSize":"18","glass":false,"showCover":false}')
    ).toEqual({ ...campusDefaults, glass: false, showCover: false })
  })

  it('restores changes from local storage in a new scope', async () => {
    const scope = effectScope()
    scope.run(() => {
      useCampusAppearance().fontSize = 22
    })
    await nextTick()
    expect(scope.run(useCampusAppearance)?.fontSize).toBe(22)
    scope.stop()
    localStorage.removeItem('edu_campus_appearance')
  })

  it('reacts to system changes and removes the old listener on reinitialization', () => {
    const media = Object.assign(new EventTarget(), { matches: false })
    const spy = vi.spyOn(window, 'matchMedia').mockReturnValue(media as unknown as MediaQueryList)
    const store = useThemeStore(createPinia())
    try {
      store.initTheme()
      store.setTheme('system')
      store.initTheme()
      expect(store.isDarkMode).toBe(false)
      media.matches = true
      media.dispatchEvent(new Event('change'))
      expect(store.isDarkMode).toBe(true)
      store.destroyTheme()
      media.matches = false
      media.dispatchEvent(new Event('change'))
      expect(store.isDarkMode).toBe(true)
    } finally {
      store.destroyTheme()
      spy.mockRestore()
      document.documentElement.classList.remove('dark-mode')
      localStorage.removeItem('edu_theme')
    }
  })
})

describe('URL-driven article feed', () => {
  it('accepts only positive supported page numbers', () => {
    expect(pageNumber('23')).toBe(23)
    for (const page of [null, '0', '4x', '1e2', '-5', ['4'], '2147483648'])
      expect(pageNumber(page)).toBe(1)
  })

  it('keeps the newest response when filters change during a request', async () => {
    const scope = effectScope()
    let resolveOld!: (result: unknown) => void
    getPostList
      .mockReturnValueOnce(
        new Promise((resolve) => {
          resolveOld = resolve
        })
      )
      .mockResolvedValueOnce({ data: { records: [{ id: 2 }], pages: 3 } })
    const feed = scope.run(useCampusFeed)!
    query.sort = 'hot'
    await nextTick()
    await nextTick()
    resolveOld({ data: { records: [{ id: 1 }], pages: 1 } })
    await nextTick()
    expect(feed.posts.value.map((post) => post.id)).toEqual([2])
    expect(feed.displayedPages.value).toEqual([1, 2, 3])
    expect(feed.loading.value).toBe(false)
    scope.stop()
  })

  it('redirects a stale last page without adding to browser history', async () => {
    query.page = '5'
    query.sort = 'essence'
    getPostList.mockResolvedValueOnce({ data: { records: [], pages: 3 } })
    const scope = effectScope()
    scope.run(useCampusFeed)
    await nextTick()
    expect(replace).toHaveBeenCalledWith({ query: { page: '3', sort: 'essence' } })
    scope.stop()
  })
})
