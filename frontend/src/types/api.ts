export interface ApiResult<T> {
  code: number
  message: string
  data: T
}

export interface UserInfo {
  id: number
  username: string
  realName: string
  grade?: string
  orgId?: number
  roles: string[]
  roleNames?: string[]
  perms?: string[]
}

export interface LoginResult {
  token: string
  tokenType: string
  expiresIn: number
  user: UserInfo
}

export interface MenuNode {
  id: number
  parentId: number
  name: string
  path: string
  component?: string
  icon?: string
  type: string
  perm?: string
  sortNo: number
  children: MenuNode[]
}
