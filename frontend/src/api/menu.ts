import http from './http'
import type { ApiResult, MenuNode } from '@/types/api'

export function fetchMyMenus() {
  return http.get<ApiResult<MenuNode[]>>('/menus/me')
}
