import type { ResourceImportContext, ResourceImportTarget } from '~/types/resource-importers'
import type { SemanticResourceSubmission } from '~/types/semantic'

export interface ZoteroStatus {
  available: boolean
  connected: boolean
  username: string | null
}
export interface ZoteroLibrary {
  type: string
  id: string
  name: string
}
export interface ZoteroCollection {
  key: string
  name: string
  parentKey: string
}
export interface ZoteroItem {
  key: string
  title: string
  creators: string
  date: string
  itemType: string
  link: string
}
export interface ZoteroItemPage {
  items: ZoteroItem[]
  total: number
  start: number
  limit: number
}
export interface ZoteroPreparedItem {
  itemKey: string
  resource: SemanticResourceSubmission
  warnings: string[]
}
export interface ZoteroImportRequest {
  context: ResourceImportContext
  target: ResourceImportTarget
}
export interface ZoteroSelection {
  itemKey: string
  title: string
  bibliographyType: string
}
