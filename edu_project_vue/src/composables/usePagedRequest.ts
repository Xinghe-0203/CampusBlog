import { computed, onScopeDispose, ref, shallowRef } from 'vue'
import { requestErrorMessage } from '@/api/error'

export interface PageResult<T> {
  items: T[]
  total?: number
  more: boolean
  notice?: string
}

/**
 * The committed query owns its rows. A late response may neither replace another query's
 * results nor reset its loading indicator. Failed appends never advance the page.
 */
export function usePagedRequest<Q, T>(
  fetchPage: (query: Q, page: number) => Promise<PageResult<T>>
) {
  const rows = shallowRef<T[]>([])
  const loading = ref(false)
  const error = ref('')
  const notice = ref('')
  const total = ref(0)
  const hasMore = ref(false)
  const page = ref(0)
  const query = shallowRef<Q | null>(null)
  let ticket = 0

  function reset() {
    ticket++
    query.value = null
    rows.value = []
    loading.value = hasMore.value = false
    page.value = total.value = 0
    error.value = notice.value = ''
  }

  async function next() {
    const current = query.value
    if (current == null || loading.value || (page.value && !hasMore.value)) return false
    const request = ++ticket
    const target = page.value + 1
    error.value = ''
    loading.value = true
    try {
      const result = await fetchPage(current, target)
      if (request !== ticket) return false
      rows.value = target === 1 ? result.items : [...rows.value, ...result.items]
      total.value = result.total ?? rows.value.length
      hasMore.value = result.more && result.items.length > 0
      notice.value = result.notice ?? ''
      page.value = target
      return true
    } catch (reason) {
      if (request === ticket) error.value = requestErrorMessage(reason, '加载失败，请稍后重试')
      return false
    } finally {
      if (request === ticket) loading.value = false
    }
  }

  function start(value: Q) {
    reset()
    query.value = value
    return next()
  }

  onScopeDispose(() => {
    ticket++
  })
  return {
    rows,
    error,
    loading,
    total,
    notice,
    hasMore,
    active: computed(() => query.value !== null),
    start,
    next,
    reset
  }
}
