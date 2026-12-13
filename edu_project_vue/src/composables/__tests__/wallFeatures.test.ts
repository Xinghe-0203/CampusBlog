import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { effectScope, nextTick, reactive, ref, type EffectScope } from 'vue'
import { flushPromises } from '@vue/test-utils'
import { parseTopic, useWallFeed } from '../useWallFeed'
import { useCircleBookmarks } from '../useCircleBookmarks'

const route = reactive({ fullPath: '/?feed=hot', query: {} as Record<string, string> })
const user = reactive({ isLoggedIn: false, sessionVersion: 0 })
const router = { push: vi.fn(), resolve: () => ({ fullPath: '/?feed=following' }) }
const feed = { getRecommendFeed: vi.fn(), getFollowingFeed: vi.fn() }
const bookmarks = { status: vi.fn(), add: vi.fn(), remove: vi.fn() }
vi.mock('vue-router', () => ({ useRoute: () => route, useRouter: () => router }))
vi.mock('@/stores/user', () => ({ useUserStore: () => user }))
vi.mock('@/api/circle', () => ({
  circleApi: {
    getRecommendFeed: (...args: unknown[]) => feed.getRecommendFeed(...args),
    getFollowingFeed: (...args: unknown[]) => feed.getFollowingFeed(...args)
  }
}))
vi.mock('@/api/circleBookmarks', () => ({
  circleBookmarksApi: {
    status: (...args: unknown[]) => bookmarks.status(...args),
    add: (id: number) => bookmarks.add(id),
    remove: (id: number) => bookmarks.remove(id)
  }
}))
vi.mock('@/utils/toast', () => ({ toast: { error: vi.fn() } }))

let scope: EffectScope
beforeEach(() => {
  vi.resetAllMocks()
  scope = effectScope()
  route.query = {}
  user.isLoggedIn = false
  user.sessionVersion = 0
})
afterEach(() => scope.stop())

describe('wall feed', () => {
  it('only passes positive, safe topic ids', () => {
    expect(parseTopic('45')).toBe(45)
    for (const value of [0, '0', '-8', '2e2', ['2'], '9007199254740993', undefined])
      expect(parseTopic(value)).toBeUndefined()
  })
  it('does not request following data as a guest and preserves login intent', async () => {
    route.query = { feed: 'following', topic: '7' }
    const wall = scope.run(useWallFeed)!
    await wall.select('following')
    expect(router.push).toHaveBeenCalledWith({
      name: 'Login',
      query: { redirect: '/?feed=following' }
    })
    expect(feed.getFollowingFeed).not.toHaveBeenCalled()
    expect(feed.getRecommendFeed).not.toHaveBeenCalled()
    feed.getFollowingFeed.mockResolvedValue({ data: [{ id: 1 }] })
    user.isLoggedIn = true
    user.sessionVersion++
    await flushPromises()
    expect(feed.getFollowingFeed).toHaveBeenCalledWith(
      { pageNum: 1, pageSize: 8 },
      expect.any(AbortSignal)
    )
    expect(wall.entries.value.map((p) => p.id)).toEqual([1])
    user.isLoggedIn = false
    user.sessionVersion++
    await nextTick()
    expect(wall.entries.value).toEqual([])
  })
  it('ignores late pages from old filters and keeps valid topic in the URL', async () => {
    let old!: (data: unknown) => void
    feed.getRecommendFeed
      .mockReturnValueOnce(
        new Promise((resolve) => {
          old = resolve
        })
      )
      .mockResolvedValue({ data: [{ id: 2 }] })
    const wall = scope.run(useWallFeed)!
    route.query = { feed: 'hot', topic: '7' }
    await flushPromises()
    expect(feed.getRecommendFeed.mock.calls[0]![1].aborted).toBe(true)
    expect(feed.getRecommendFeed).toHaveBeenLastCalledWith(
      { sort: 'hot', topicId: 7, pageNum: 1, pageSize: 8 },
      expect.any(AbortSignal)
    )
    old({ data: [{ id: 1 }] })
    await flushPromises()
    expect(wall.entries.value.map((p) => p.id)).toEqual([2])
    await wall.select('recommended')
    expect(router.push).toHaveBeenCalledWith({ path: '/', query: { feed: undefined, topic: '7' } })
  })
  it('retries an append on the same page and de-duplicates overlapping posts', async () => {
    feed.getRecommendFeed
      .mockResolvedValueOnce({ data: Array.from({ length: 8 }, (_, id) => ({ id: id + 1 })) })
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValueOnce({ data: [{ id: 8 }, { id: 9 }] })
    const wall = scope.run(useWallFeed)!
    await flushPromises()
    await wall.load()
    expect(wall.failed.value).toBe(true)
    expect(wall.entries.value).toHaveLength(8)
    await wall.load()
    await wall.load()
    expect(feed.getRecommendFeed.mock.calls.map(([params]) => params.pageNum)).toEqual([1, 2, 2])
    expect(wall.entries.value.map((p) => p.id)).toEqual([1, 2, 3, 4, 5, 6, 7, 8, 9])
    expect(wall.failed.value).toBe(false)
  })
})
describe('circle bookmarks', () => {
  it('sends guests to login with their exact return URL and no status request', async () => {
    const saved = scope.run(() => useCircleBookmarks(() => [2]))!
    await saved.toggle(2)
    expect(router.push).toHaveBeenCalledWith({ name: 'Login', query: { redirect: route.fullPath } })
    expect(bookmarks.add).not.toHaveBeenCalled()
    expect(bookmarks.status).not.toHaveBeenCalled()
  })
  it('batches new ids, ignores duplicate clicks, and uses the actual removal response', async () => {
    user.isLoggedIn = true
    const visible = ref([1, 2, 2])
    bookmarks.status.mockResolvedValueOnce({ data: [2] }).mockResolvedValue({ data: [] })
    const saved = scope.run(() => useCircleBookmarks(() => visible.value.slice()))!
    await flushPromises()
    visible.value.push(3)
    await flushPromises()
    expect(bookmarks.status.mock.calls.map(([ids]) => ids)).toEqual([[1, 2], [3]])
    expect(saved.status(2)).toBe('saved')
    bookmarks.add.mockResolvedValue({ code: 200, data: true })
    bookmarks.remove.mockResolvedValue({ code: 200, data: false })
    await Promise.all([saved.toggle(1), saved.toggle(1)])
    expect(bookmarks.add).toHaveBeenCalledTimes(1)
    expect(saved.status(1)).toBe('saved')
    await saved.toggle(1)
    expect(saved.status(1)).toBe('available')
  })
  it('re-reads an ambiguous write instead of blindly submitting it twice', async () => {
    user.isLoggedIn = true
    bookmarks.status.mockResolvedValueOnce({ data: [] }).mockResolvedValueOnce({ data: [3] })
    bookmarks.add.mockRejectedValueOnce(new Error('timeout'))
    const saved = scope.run(() => useCircleBookmarks(() => [3]))!
    await flushPromises()
    await saved.toggle(3)
    expect(saved.status(3)).toBe('error')
    await saved.toggle(3)
    await flushPromises()
    expect(saved.status(3)).toBe('saved')
    expect(bookmarks.add).toHaveBeenCalledTimes(1)
  })
  it('a delayed response from a previous account cannot change the new account', async () => {
    user.isLoggedIn = true
    let old!: (data: unknown) => void
    bookmarks.status
      .mockReturnValueOnce(
        new Promise((resolve) => {
          old = resolve
        })
      )
      .mockResolvedValue({ data: [] })
    const saved = scope.run(() => useCircleBookmarks(() => [4]))!
    user.sessionVersion++
    await flushPromises()
    old({ data: [4] })
    await flushPromises()
    expect(saved.status(4)).toBe('available')
    expect(bookmarks.status.mock.calls[0]![1].aborted).toBe(true)
  })
})
