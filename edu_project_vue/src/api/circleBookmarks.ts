import api from './index'
import type { ApiResponse, CirclePost } from '@/types'

const path = '/circle/bookmarks'
const statusLimit = 100

// MyBatis IPage uses current/size, unlike pageNum/pageSize sent in the request.
export interface BookmarkPage<T> {
  records: T[]
  total: number
  current: number
  size: number
  pages: number
}

export const circleBookmarksApi = {
  list(
    pageNum = 1,
    pageSize = 20,
    signal?: AbortSignal
  ): Promise<ApiResponse<BookmarkPage<CirclePost>>> {
    return api.get(path, { params: { pageNum, pageSize }, signal })
  },

  // The endpoint accepts comma-separated IDs, not Axios's default postIds[] encoding.
  async status(postIds: readonly number[], signal?: AbortSignal): Promise<ApiResponse<number[]>> {
    const ids = [...new Set(postIds)]
    const batches: Promise<ApiResponse<number[]>>[] = []
    for (let i = 0; i < ids.length; i += statusLimit) {
      const params = { postIds: ids.slice(i, i + statusLimit).join(',') }
      batches.push(api.get(path + '/status', { params, signal }))
    }
    const results = await Promise.all(batches)
    const data = results.flatMap((result) => {
      if (result.code !== 200 || !Array.isArray(result.data)) throw new Error('无法读取收藏状态')
      return result.data
    })
    return { code: 200, message: results[0]?.message ?? '', data }
  },

  add(postId: number): Promise<ApiResponse<boolean>> {
    return api.put(path + '/' + postId)
  },

  remove(postId: number): Promise<ApiResponse<boolean>> {
    return api.delete(path + '/' + postId)
  }
}
