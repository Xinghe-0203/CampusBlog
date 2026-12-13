import { postApi } from '@/api/post'
import { userApi } from '@/api/user'
import { circleApi } from '@/api/circle'
import { tagApi } from '@/api/tag'
import { topicApi } from '@/api/topic'
import type { PageResult } from '@/composables/usePagedRequest'
import type { CirclePost, Post, User, Tag, Topic } from '@/types'

export const filters = [
  { label: '全部', value: 'all' },
  { label: '文章', value: 'posts' },
  { label: '校园动态', value: 'circles' },
  { label: '标签', value: 'tags' },
  { label: '话题', value: 'topics' },
  { label: '用户', value: 'users' }
] as const

export type SearchFilter = (typeof filters)[number]['value']
type Category = Exclude<SearchFilter, 'all'>
export interface SearchQuery {
  keyword: string
  filter: SearchFilter
}

type Result =
  | ({ type: 'post' } & Post)
  | ({ type: 'circle' } & Omit<CirclePost, 'type'>)
  | ({ type: 'tag' } & Tag)
  | ({ type: 'topic' } & Topic)
  | ({ type: 'user' } & User)

async function categoryPage(
  filter: Category,
  keyword: string,
  pageNum: number,
  pageSize: number
): Promise<PageResult<Result>> {
  const params = { keyword, pageNum, pageSize }
  switch (filter) {
    case 'users': {
      const { data } = await userApi.searchUsers(params)
      return {
        items: data.records.map((item) => ({ ...item, type: 'user' })),
        total: data.total,
        more: pageNum < data.pages
      }
    }
    case 'posts': {
      const { data } = await postApi.advancedSearch(params)
      return {
        items: data.records.map((item) => ({ ...item, type: 'post' })),
        total: data.total,
        more: pageNum < data.pages
      }
    }
    case 'circles': {
      // This endpoint returns a bare list with no count, unlike the post and user endpoints.
      const { data } = await circleApi.searchPosts(params)
      return {
        items: data.map((item) => ({ ...item, type: 'circle' })),
        more: data.length === pageSize
      }
    }
    case 'tags': {
      const { data } = await tagApi.searchTags(keyword)
      return { items: data.map((item) => ({ ...item, type: 'tag' })), more: false }
    }
    case 'topics': {
      const { data } = await topicApi.searchTopics(keyword)
      return { items: data.map((item) => ({ ...item, type: 'topic' })), more: false }
    }
  }
}

export async function searchPage(
  { filter, keyword }: SearchQuery,
  page: number
): Promise<PageResult<Result>> {
  if (filter !== 'all') return categoryPage(filter, keyword, page, 20)

  const groups = filters.filter((group) => group.value !== 'all')
  const responses = await Promise.allSettled(
    groups.map((group) => categoryPage(group.value, keyword, 1, 10))
  )
  const failed: string[] = []
  const items: Result[] = []
  responses.forEach((response, index) => {
    if (response.status === 'fulfilled') items.push(...response.value.items)
    else failed.push(groups[index]!.label)
  })
  if (failed.length === groups.length) throw new Error('所有搜索来源均加载失败')
  return {
    items,
    more: false,
    notice: failed.length ? failed.join('、') + '暂时无法加载，可切换到对应分类重试。' : ''
  }
}
