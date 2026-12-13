import { beforeEach, afterEach, it, expect, vi } from 'vitest'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { createRouter, createMemoryHistory } from 'vue-router'
import { createPinia, disposePinia, setActivePinia, type Pinia } from 'pinia'
import { AxiosError, type InternalAxiosRequestConfig } from 'axios'
import Collections from '../Collections.vue'
import { useUserStore } from '@/stores/user'
import api from '@/api'
import { toast } from '@/utils/toast'

vi.mock('@/utils/toast', () => ({ toast: { success: vi.fn(), error: vi.fn() } }))
type Config = InternalAxiosRequestConfig
const adapter = api.defaults.adapter
const article = { postId: 42, collectId: 33, title: '读书会安排', collectTime: '2025-01-01' }
const post = {
  id: 42,
  content: '今晚操场见',
  userNickname: '小罗',
  topicNames: ['运动'],
  timeAgo: '2 小时前'
}
const circlePath = '/circle/bookmarks'
let wrapper: VueWrapper
let pinia: Pinia

function ok(config: Config, data: unknown) {
  return { config, data: { code: 200, data }, status: 200, statusText: 'OK', headers: {} }
}

function page(config: Config, records: unknown[], total = records.length) {
  return ok(config, {
    records,
    total,
    pages: Math.ceil(total / 10),
    current: config.params.pageNum,
    size: 10
  })
}

function signIn(id: number) {
  const store = useUserStore()
  store.user = { id, username: 'reader', nickname: '用户', avatar: '', email: '', role: 'user' }
  store.token = 'reader-' + id
}

async function open(query = '') {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/collections', component: Collections },
      { path: '/:pathMatch(.*)*', component: { template: '<p>详情</p>' } }
    ]
  })
  await router.push('/collections' + query)
  wrapper = mount(Collections, { global: { plugins: [pinia, router], stubs: { teleport: true } } })
  await flushPromises()
  return router
}

async function confirmRemove() {
  await wrapper.get('.remove-btn').trigger('click')
  await wrapper.get('[role=dialog] .btn-primary').trigger('click')
  await flushPromises()
}

beforeEach(() => {
  vi.clearAllMocks()
  pinia = createPinia()
  setActivePinia(pinia)
  signIn(1)
})

afterEach(() => {
  wrapper?.unmount()
  api.defaults.adapter = adapter
  disposePinia(pinia)
})

it('keeps existing articles and gives same-ID campus posts their own tab and detail links', async () => {
  const requests: string[] = []
  api.defaults.adapter = async (config) => {
    requests.push(config.url!)
    return page(
      config,
      config.url === circlePath ? [post, { id: 91, images: ['/uploads/p.png'] }] : [article]
    )
  }
  const router = await open()
  expect(wrapper.get('article a').attributes('href')).toBe('/post/42')
  expect(wrapper.text()).toContain('收藏于')
  await wrapper.get('[aria-label=收藏类型] button:last-child').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.query.tab).toBe('circle')
  expect(requests).toEqual(['/collect/my', circlePath])
  expect(wrapper.get('article a').attributes('href')).toBe('/circle/42')
  expect(wrapper.text()).toContain('小罗')
  expect(wrapper.text()).toContain('#运动')
  expect(wrapper.text()).toContain('发布于 2 小时前')
  expect(wrapper.text()).toContain('1 张图片')
  expect(wrapper.text()).toContain('仅自己可见')
  expect(wrapper.text()).not.toContain(article.title)
  await wrapper.get('[aria-label=网格视图]').trigger('click')
  expect(wrapper.get('.collection-list').classes()).toContain('grid')
  router.back()
  await flushPromises()
  expect(wrapper.text()).toContain(article.title)
  expect(wrapper.text()).not.toContain(post.content)
})

it('cancels a late response when switching categories', async () => {
  let release!: () => void
  const delayed = new Promise<void>((resolve) => {
    release = resolve
  })
  api.defaults.adapter = async (config) => {
    if (config.url === circlePath) await delayed
    return page(config, config.url === circlePath ? [post] : [article])
  }
  const router = await open('?tab=circle')
  await router.push('/collections')
  await flushPromises()
  release()
  await flushPromises()
  expect(wrapper.text()).toContain(article.title)
  expect(wrapper.text()).not.toContain(post.content)
})

it('hides private lists immediately on logout and ignores the previous account response', async () => {
  let release!: () => void
  const delayed = new Promise<void>((resolve) => {
    release = resolve
  })
  let reads = 0
  api.defaults.adapter = async (config) => {
    reads++
    if (config.params.pageNum === 2 && reads === 2) await delayed
    return page(config, [{ ...post, content: config.headers.Authorization }], 11)
  }
  await open('?tab=circle')
  expect(wrapper.text()).toContain('reader-1')
  await wrapper.get('nav button:last-child').trigger('click')
  await flushPromises()
  useUserStore().resetState()
  await flushPromises()
  expect(wrapper.text()).toContain('登录后查看')
  expect(wrapper.text()).not.toContain('reader-1')
  signIn(2)
  await flushPromises()
  release()
  await flushPromises()
  expect(wrapper.text()).toContain('reader-2')
  expect(wrapper.text()).not.toContain('reader-1')
  expect(reads).toBe(3)
})

it('discards a pending confirmation after logout without issuing a write', async () => {
  const methods: string[] = []
  api.defaults.adapter = async (config) => {
    methods.push(config.method!)
    return page(config, [post])
  }
  await open('?tab=circle')
  await wrapper.get('.remove-btn').trigger('click')
  const confirm = wrapper.get('[role=dialog] .btn-primary')
  useUserStore().resetState()
  await confirm.trigger('click')
  await flushPromises()
  expect(methods).toEqual(['get'])
  expect(wrapper.find('[role=dialog]').exists()).toBe(false)
  expect(wrapper.text()).not.toContain(post.content)
})

it('retries a failed page without going back to page one or showing a false empty state', async () => {
  const pages: number[] = []
  api.defaults.adapter = async (config) => {
    pages.push(config.params.pageNum)
    if (pages.length === 1)
      throw new AxiosError('fail', 'ERR_BAD_RESPONSE', config, undefined, {
        ...ok(config, null),
        status: 503
      })
    return page(config, [post], 11)
  }
  await open('?tab=circle&page=2')
  expect(wrapper.text()).not.toContain('还没有收藏')
  await wrapper.get('[role=alert] button').trigger('click')
  await flushPromises()
  expect(pages).toEqual([2, 2])
  expect(wrapper.text()).toContain(post.content)
  expect(wrapper.get('nav').text()).toContain('2 / 2')
})

it('uses DELETE only once and reloads the previous page when the last row is removed', async () => {
  const requests: string[] = []
  api.defaults.adapter = async (config) => {
    requests.push([config.method, config.url, config.params?.pageNum].join(':'))
    if (config.method === 'delete') return ok(config, false)
    return config.params.pageNum === 2
      ? page(config, [post], 11)
      : page(config, [{ ...post, id: 17, content: '上一条' }], 10)
  }
  const router = await open('?tab=circle&page=2')
  await confirmRemove()
  expect(requests).toEqual([
    'get:/circle/bookmarks:2',
    'delete:/circle/bookmarks/42:',
    'get:/circle/bookmarks:1'
  ])
  expect(wrapper.text()).toContain('上一条')
  expect(wrapper.find('nav').exists()).toBe(false)
  expect(router.currentRoute.value.fullPath).toBe('/collections?tab=circle')
  expect(toast.success).toHaveBeenCalledOnce()
})

it('does not remove a row or report success when the write is not acknowledged', async () => {
  api.defaults.adapter = async (config) =>
    config.method === 'delete' ? ok(config, true) : page(config, [post])
  await open('?tab=circle')
  await confirmRemove()
  expect(wrapper.text()).toContain(post.content)
  expect(wrapper.get('.remove-btn').attributes('disabled')).toBeUndefined()
  expect(toast.error).toHaveBeenCalledOnce()
  expect(toast.success).not.toHaveBeenCalled()
})

it('uses article status to avoid toggling an already removed article back on', async () => {
  const urls: string[] = []
  api.defaults.adapter = async (config) => {
    urls.push(config.url!)
    if (config.url === '/collect/42/status') return ok(config, { collected: false })
    return page(config, urls.length === 1 ? [article] : [])
  }
  await open()
  await confirmRemove()
  expect(urls).toEqual(['/collect/my', '/collect/42/status', '/collect/my'])
  expect(wrapper.text()).toContain('还没有收藏文章')
})

it('handles a shrinking list and normalizes an empty out-of-range page', async () => {
  const pages: number[] = []
  api.defaults.adapter = async (config) => {
    pages.push(config.params.pageNum)
    return page(config, [])
  }
  const router = await open('?tab=circle&page=17')
  expect(pages).toEqual([17, 1])
  expect(router.currentRoute.value.fullPath).toBe('/collections?tab=circle')
  expect(wrapper.get('.shelf-state a').attributes('href')).toBe('/circle')
  expect(wrapper.text()).toContain('还没有收藏动态')
})
