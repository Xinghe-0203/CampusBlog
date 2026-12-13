import { afterEach, beforeEach, expect, it } from 'vitest'
import { createPinia, disposePinia, setActivePinia, type Pinia } from 'pinia'
import type { InternalAxiosRequestConfig } from 'axios'
import api from '@/api'
import { circleBookmarksApi } from '@/api/circleBookmarks'
import { useUserStore } from '@/stores/user'

const saved = api.defaults.adapter
let pinia: Pinia
let requests: InternalAxiosRequestConfig[]
beforeEach(() => {
  pinia = createPinia()
  setActivePinia(pinia)
  useUserStore().token = 'test-reader'
  requests = []
  api.defaults.adapter = async (config) => {
    requests.push(config)
    const data = config.url?.endsWith('/status')
      ? config.params.postIds.split(',').map(Number)
      : config.method === 'put'
    return {
      config,
      status: 200,
      statusText: 'ok',
      headers: {},
      data: { code: 200, message: 'ok', data }
    }
  }
})
afterEach(() => {
  api.defaults.adapter = saved
  disposePinia(pinia)
})

it('routes the list, add and remove calls through the authenticated transport', async () => {
  await circleBookmarksApi.list(4, 10)
  expect((await circleBookmarksApi.add(42)).data).toBe(true)
  expect((await circleBookmarksApi.remove(42)).data).toBe(false)
  expect(requests.map(({ method, url }) => [method, url])).toEqual([
    ['get', '/circle/bookmarks'],
    ['put', '/circle/bookmarks/42'],
    ['delete', '/circle/bookmarks/42']
  ])
  expect(requests[0]?.params).toEqual({ pageNum: 4, pageSize: 10 })
  expect(requests.every((r) => r.headers.Authorization === 'Bearer test-reader')).toBe(true)
})

it('deduplicates and splits status requests into at most 100 comma-separated IDs', async () => {
  expect((await circleBookmarksApi.status([])).data).toEqual([])
  expect(requests).toHaveLength(0)
  const ids = Array.from({ length: 102 }, (_, i) => i + 1)
  const result = await circleBookmarksApi.status([1, ...ids, 102])
  expect(requests.map(({ url, params }) => [url, params.postIds])).toEqual([
    ['/circle/bookmarks/status', ids.slice(0, 100).join(',')],
    ['/circle/bookmarks/status', '101,102']
  ])
  expect(result.data).toEqual(ids)
})

it('does not report an error response as a wall full of unsaved posts', async () => {
  api.defaults.adapter = async (config) => ({
    config,
    status: 200,
    statusText: 'ok',
    headers: {},
    data: { code: 403, message: '不可查看', data: null }
  })
  await expect(circleBookmarksApi.status([3])).rejects.toThrow()
})
