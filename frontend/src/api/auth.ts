import http from './http'
import type { ApiResult, LoginResult, UserInfo } from '@/types/api'

export function loginApi(payload: { username: string; password: string }) {
  return http.post<ApiResult<LoginResult>>('/auth/login', payload)
}

export function logoutApi() {
  return http.post<ApiResult<void>>('/auth/logout')
}

export function meApi() {
  return http.get<ApiResult<UserInfo>>('/auth/me')
}

export function changePasswordApi(payload: { oldPassword: string; newPassword: string }) {
  return http.put<ApiResult<{ revokedSessions: number }>>('/auth/password', payload)
}
