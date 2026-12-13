import type { ReportTargetType } from '@/types'

export const reportTargetLabels: Record<ReportTargetType, string> = {
  post: '文章',
  circle_post: '校园动态',
  user: '用户',
  comment: '评论'
}

export function isReportTarget(value: unknown): value is ReportTargetType {
  return (
    typeof value === 'string' && Object.prototype.hasOwnProperty.call(reportTargetLabels, value)
  )
}
