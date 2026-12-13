import api from './index'
import type { ApiResponse, PaginationParams } from '@/types'
import type { BookmarkPage } from './circleBookmarks'

export interface CollectedArticle {
  collectId: number
  postId: number
  title: string
  summary?: string
  authorNickname?: string
  collectTime: string
}

export const collectApi = {
  toggleCollect(
    postId: number | string
  ): Promise<ApiResponse<{ action: 'collect' | 'uncollect'; collectCount: number }>> {
    return api.post(`/collect/${postId}`)
  },

  checkCollectStatus(
    postId: number | string
  ): Promise<ApiResponse<{ collected: boolean; collectCount: number }>> {
    return api.get(`/collect/${postId}/status`)
  },

  checkCollectStatusBatch(postIds: (number | string)[]): Promise<ApiResponse<boolean[]>> {
    return api.post('/collect/check/batch', postIds)
  },

  getMyCollections(
    params: PaginationParams,
    signal?: AbortSignal
  ): Promise<ApiResponse<BookmarkPage<CollectedArticle>>> {
    return api.get('/collect/my', { params, signal })
  }
}
