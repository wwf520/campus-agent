export type MenuSection = 'student' | 'admin'

export interface MenuItem {
  path: string
  name: string
  icon: string
  section: MenuSection
}

export const STUDENT_PATHS = new Set([
  '/chat',
  '/hall',
  '/applications',
  '/progress',
  '/knowledge',
  '/history',
  '/feedback',
  '/counselor/students'
])

export function sectionOf(path: string): MenuSection {
  return STUDENT_PATHS.has(path) ? 'student' : 'admin'
}
