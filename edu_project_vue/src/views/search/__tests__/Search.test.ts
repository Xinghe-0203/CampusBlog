import { beforeEach, afterEach, it, expect, vi } from 'vitest'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { createRouter, createMemoryHistory } from 'vue-router'
import { createPinia } from 'pinia'
import { AxiosError, type InternalAxiosRequestConfig } from 'axios'
import Search from '@/views/search/Search.vue'
import api from '@/api'

type Config = InternalAxiosRequestConfig
const originalAdapter = api.defaults.adapter
let wrapper: VueWrapper
function ok(config: Config, data: unknown) {
  return { config, data: { code: 200, data }, status: 200, statusText: 'OK', headers: {} }
}
function fail(config: Config) {
  return new AxiosError('fail', 'ERR_BAD_RESPONSE', config, undefined, {
    ...ok(config, null),
    status: 503
  })
}
async function open(query: string) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/search', component: Search, name: 'Search' },
      { path: '/:pathMatch(.*)*', component: { template: '<div />' } }
    ]
  })
  await router.push('/search' + query)
  wrapper = mount(Search, { global: { plugins: [createPinia(), router] } })
  await flushPromises()
  return router
}
beforeEach(() => {
  localStorage.clear()
  sessionStorage.clear()
})
afterEach(() => {
  wrapper.unmount()
  api.defaults.adapter = originalAdapter
  vi.useRealTimers()
})

it('appends the requested page and retries a failed append without losing the first page', async () => {
  const pages: number[] = []
  api.defaults.adapter = async (config) => {
    const page = config.params.pageNum
    pages.push(page)
    if (pages.length === 2) throw fail(config)
    return ok(config, { records: [{ id: page, title: '文章' + page }], total: 2, pages: 2 })
  }
  await open('?q=词&scope=posts')
  expect(wrapper.text()).toContain('文章1')
  await wrapper.get('.load-more-row button').trigger('click')
  await flushPromises()
  expect(wrapper.text()).toContain('文章1')
  expect(wrapper.text()).toContain('重试加载更多')
  await wrapper.get('.load-more-row button').trigger('click')
  await flushPromises()
  expect(pages).toEqual([1, 2, 2])
  expect(wrapper.findAll('.post-card-title').map((x) => x.text())).toEqual(['文章1', '文章2'])
  expect(wrapper.find('.load-more-row').exists()).toBe(false)
})

it('ignores old results and clearing the route resets the search', async () => {
  let finish!: () => void
  const gate = new Promise<void>((resolve) => {
    finish = resolve
  })
  api.defaults.adapter = async (config) => {
    if (config.params.keyword === 'prev') await gate
    return ok(config, { records: [{ id: 1, title: config.params.keyword }], total: 1, pages: 1 })
  }
  const router = await open('?q=prev&scope=posts')
  await router.push('/search?q=next&scope=posts')
  await flushPromises()
  expect(wrapper.text()).toContain('next')
  finish()
  await flushPromises()
  expect(wrapper.text()).not.toContain('prev')
  await router.push('/search')
  await flushPromises()
  expect(wrapper.find('.results-section').exists()).toBe(false)
  expect(wrapper.find('.history-section').text()).toContain('next')
  expect(wrapper.find('.history-section').text()).not.toContain('prev')
})

it('combines page envelopes, array results and users, and describes a failed source without hiding others', async () => {
  api.defaults.adapter = async (config) => {
    switch (config.url) {
      case '/user/search':
        return ok(config, { records: [{ id: 3, username: 'c3' }], pages: 1, total: 1 })
      case '/post/search/advanced':
        return ok(config, { records: [{ id: 4, title: '校园日记' }], pages: 1, total: 1 })
      case '/circle/search':
        return ok(config, [{ id: 5, content: '校友会', topicNames: ['书会'], topicIds: [6] }])
      case '/tag/search':
        return ok(config, [{ id: 7, name: '每日' }])
      default:
        throw fail(config)
    }
  }
  await open('?q=campus')
  expect(wrapper.get('.user-card').attributes('href')).toBe('/user/3')
  expect(wrapper.get('.post-card').text()).toContain('校园日记')
  expect(wrapper.get('.circle-card').text()).toContain('校友会')
  expect(wrapper.get('.topic-tag').attributes('href')).toBe('/topic/6')
  expect(wrapper.find('a a').exists()).toBe(false)
  expect(wrapper.get('.tag-inline-card').text()).toContain('每日')
  expect(wrapper.get('[role="status"]').text()).toContain('话题暂时无法加载')
  expect(wrapper.get('.result-count').text()).toContain('4')
})

it('reports a complete failure separately from empty results', async () => {
  api.defaults.adapter = async (config) => {
    throw fail(config)
  }
  await open('?q=campus')
  expect(wrapper.get('.state-error').text()).toContain('重试')
  expect(wrapper.find('.state-empty').exists()).toBe(false)
})

it('does not search on IME confirmation; keyboard search updates the URL exactly once', async () => {
  const calls = vi.fn(async (config: Config) => ok(config, { records: [], total: 0, pages: 0 }))
  api.defaults.adapter = calls
  const router = await open('?scope=posts')
  const field = wrapper.get('.search-field')
  await field.setValue('校友')
  await field.trigger('keydown', { key: 'Enter', isComposing: true })
  await flushPromises()
  expect(calls).not.toHaveBeenCalled()
  await field.trigger('keydown', { key: 'Enter' })
  await flushPromises()
  expect(router.currentRoute.value.query.q).toBe('校友')
  expect(calls).toHaveBeenCalledTimes(1)
})

it('keeps a complete circle page and follows up using the next list offset', async () => {
  const pages: number[] = []
  api.defaults.adapter = async (config) => {
    pages.push(config.params.pageNum)
    return ok(
      config,
      Array.from({ length: pages.length === 1 ? 20 : 1 }, (_, i) => ({
        id: pages.length * 100 + i,
        content: '条目' + i
      }))
    )
  }
  await open('?q=campus&scope=circles')
  expect(wrapper.findAll('.circle-card')).toHaveLength(20)
  await wrapper.get('.load-more-row button').trigger('click')
  await flushPromises()
  expect(pages).toEqual([1, 2])
  expect(wrapper.findAll('.circle-card')).toHaveLength(21)
})
