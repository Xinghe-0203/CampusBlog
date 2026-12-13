import { describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { mount, flushPromises } from '@vue/test-utils'
import { createRouter, createMemoryHistory, RouterView } from 'vue-router'
import ProfileEdit from '../ProfileEdit.vue'
import { useAuthStore } from '@/stores/user'
import { userApi } from '@/api/user'
import { toast } from '@/utils/toast'

vi.mock('@/utils/toast', () => ({ toast: { success: vi.fn(), warning: vi.fn(), error: vi.fn() } }))
const account = {
  id: 1,
  username: 'reader',
  nickname: '读者',
  avatar: '',
  email: '',
  role: 'user' as const
}

async function open(fail = false) {
  vi.restoreAllMocks()
  vi.clearAllMocks()
  const pinia = createPinia()
  setActivePinia(pinia)
  const store = useAuthStore()
  store.user = account
  const load = vi
    .spyOn(userApi, 'getUserById')
    .mockResolvedValue({ code: 200, message: 'ok', data: { ...account, bio: '已有简介' } })
  if (fail) load.mockRejectedValueOnce(new Error('offline'))
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/profile-edit', component: ProfileEdit },
      { path: '/profile', component: { template: '<p>主页</p>' } }
    ]
  })
  await router.push('/profile-edit')
  const wrapper = mount(RouterView, { global: { plugins: [pinia, router] } })
  await flushPromises()
  return { wrapper, router, store }
}

describe('profile editor', () => {
  it('uses full server details, not the sparse login snapshot, without dirtying a new form', async () => {
    const { wrapper, router } = await open()
    expect(wrapper.get('textarea').element.value).toBe('已有简介')
    expect(wrapper.get('button[type=submit]').attributes('disabled')).toBeDefined()
    await router.push('/profile')
    expect(router.currentRoute.value.path).toBe('/profile')
    wrapper.unmount()
  })
  it('preserves input after a failed save and does not report success', async () => {
    const { wrapper, router, store } = await open()
    const save = vi
      .spyOn(store, 'updateProfile')
      .mockResolvedValue({ success: false, message: '未保存，请重试' })
    await wrapper.get('input[type=text]').setValue('后来者')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(save).toHaveBeenCalledWith({ nickname: '后来者', bio: '已有简介' })
    expect(toast.error).toHaveBeenCalledWith('未保存，请重试')
    expect(toast.success).not.toHaveBeenCalled()
    expect(router.currentRoute.value.path).toBe('/profile-edit')
    expect(wrapper.get('input[type=text]').element).toHaveValue('后来者')
    wrapper.unmount()
  })
  it('blocks editing when the initial fetch fails and offers a retry', async () => {
    const { wrapper } = await open(true)
    expect(wrapper.find('form').exists()).toBe(false)
    await wrapper.get('[role=alert] button').trigger('click')
    await flushPromises()
    expect(wrapper.get('textarea').element.value).toBe('已有简介')
    wrapper.unmount()
  })
})
