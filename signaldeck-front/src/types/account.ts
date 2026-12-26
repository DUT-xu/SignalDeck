/** 原始 JSON 外层，业务错误和会话过期均可能没有 data。 */
export interface BaseResponse<T> {
  code: number
  data: T | null
  message: string | null
}

export interface LoginUser {
  // userApi 保留长整数精度，小 ID 仍可能是 JSON 数字。
  id: string | number
  userAccount: string
  userName: string | null
  userAvatar: string | null
  userProfile: string | null
  userRole: string
  createTime: string | null
  updateTime: string | null
}
export interface Credentials {
  userAccount: string
  userPassword: string
}

export interface WatchItem {
  thscode: string
  assetType: string
  sortOrder: number
  pinned: boolean
  followPrice: number | null
  followTime: string | null
  remark: string | null
}
export interface Watchlist {
  owner: string
  initialized: boolean
  version: string
  items: WatchItem[]
}
export interface WatchChanges {
  add: { thscode: string }
  remove: { thscode: string }
  edit: { thscode: string; pinned?: boolean; remark?: string }
  sort: { codes: string[] }
  import: { codes: string[] }
}
export type WatchChange<K extends keyof WatchChanges> = { version: string } & WatchChanges[K]
