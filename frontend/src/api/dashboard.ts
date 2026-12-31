import http from './http'
import type { ApiResult } from '@/types/api'

export interface DashboardData {
  metrics: {
    consultTotal: number
    consultWeek: number
    applicationTotal: number
    applicationWeek: number
    hitRate: number | null
    hitLogTotal: number
    hitLogHit: number
    avgHandleMinutes: number | null
    avgHandleText: string
  }
  trend: {
    dates: string[]
    consult: number[]
    application: number[]
  }
  statusDistribution: Array<{ name: string; value: number }>
  intentDistribution: Array<{ name: string; value: number }>
  topItems: Array<{ name: string; value: number }>
  extras: {
    kbActive: number
    kbTotal: number
    feedbackTotal: number
    feedbackHelpful: number
  }
  generatedAt: string
}

export function fetchDashboard() {
  return http.get<ApiResult<DashboardData>>('/admin/dashboard')
}
