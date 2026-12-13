const messages: Record<number, string> = {
  400: '请求参数错误',
  401: '登录已过期，请重新登录',
  403: '没有访问权限',
  404: '请求的资源不存在',
  409: '内容已更新，请刷新后再试',
  429: '操作过于频繁，请稍后再试',
  500: '服务器内部错误，请稍后再试'
}

export function requestErrorMessage(reason: unknown, fallback = '请求失败，请稍后重试'): string {
  if (!reason || typeof reason !== 'object') return fallback
  const error = reason as {
    userMessage?: string
    code?: string
    response?: { status?: number; data?: { message?: string } }
  }
  const message = error.response?.data?.message
  if (typeof message === 'string' && message.trim()) return message
  if (error.userMessage) return error.userMessage
  if (error.code === 'ECONNABORTED') return '请求超时，请检查操作结果后再试'
  if (error.code === 'ERR_NETWORK') return '网络异常，请检查网络连接'
  return messages[error.response?.status ?? 0] || fallback
}
