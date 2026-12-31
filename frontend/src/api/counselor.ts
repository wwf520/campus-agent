import http from './http'
import type { ApiResult } from '@/types/api'

export interface CounselorStudentRow {
  id: number
  studentNo?: string | null
  realName?: string | null
  gender?: number | null
  phone?: string | null
  email?: string | null
  orgId?: number | null
  orgName?: string | null
  major?: string | null
  grade?: string | null
  className?: string | null
  enrollmentYear?: number | null
  studentStatus?: string | null
  difficultyLevel: number
  difficultyText: string
  status: number
}

export interface CounselorStudentPage {
  records: CounselorStudentRow[]
  total: number
  size: number
  current: number
}

export interface DifficultyRecordRow {
  id: number
  studentId: number
  academicYear: string
  difficultyLevel: number
  difficultyText: string
  recognizedBy?: number | null
  recognizedByName?: string | null
  recognizedAt?: string | null
  remark?: string | null
}

export function fetchMyStudents(params: { keyword?: string; page: number; size: number }) {
  return http.get<ApiResult<CounselorStudentPage>>('/counselor/students', { params })
}

export function updateStudentDifficulty(
  studentId: number,
  payload: { difficultyLevel: number; academicYear?: string; remark?: string }
) {
  return http.put<ApiResult<Record<string, unknown>>>(`/counselor/students/${studentId}/difficulty`, payload)
}

export function fetchDifficultyRecords(studentId: number) {
  return http.get<ApiResult<DifficultyRecordRow[]>>(`/counselor/students/${studentId}/difficulty-records`)
}
