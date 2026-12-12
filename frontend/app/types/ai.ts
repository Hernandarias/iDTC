export type AiSourceAccess = 'MANAGE' | 'AUDIT' | 'CONSULT'
export type AiRevisionStatus = 'PENDING' | 'PROCESSING' | 'READY' | 'FAILED' | 'SUPERSEDED'
export type AiIngestionStatus = 'PENDING' | 'PROCESSING' | 'COMPLETED' | 'FAILED' | null

export interface AiSourceRevision {
  id: string
  revisionNumber: number
  originalFileName: string
  detectedMimeType: string
  sizeBytes: number
  status: AiRevisionStatus
  sanitizedError: string | null
  embeddingModel: string | null
  embeddingDimensions: number | null
  active: boolean
  createdAt: string
  updatedAt: string
  activatedAt: string | null
  ingestionStatus: AiIngestionStatus
  ingestionAttempts: number
  nextAttemptAt: string | null
}

export interface AiSource {
  id: string
  name: string
  description: string | null
  category: string
  originType: 'UPLOAD' | 'ACADEMIC_SNAPSHOT' | 'ALLOWLISTED_URL'
  enabled: boolean
  createdAt: string
  updatedAt: string
  version: number
  latestRevision: AiSourceRevision | null
  access: AiSourceAccess
}

export interface AiSourceDetail {
  source: AiSource
  revisions: AiSourceRevision[]
}

export interface AiSourcePayload {
  name: string
  description: string
  category: string
  expectedVersion?: number
}

export type AssistantMessageRole = 'USER' | 'ASSISTANT'

export interface AssistantAcademicContext {
  programId?: string
  planningId?: string
  revisionId?: string
  developmentId?: string
  locale: string
}

export type AssistantMode = 'GENERAL' | 'PROGRAM' | 'PLANNING' | 'DEVELOPMENT'

export interface AiConversation {
  id: string
  mode: AssistantMode
  resourceId: string | null
  resourceLabel: string | null
  academicContextJson: string | null
  title: string
  createdAt: string
  updatedAt: string
  lastMessageAt: string | null
}

export interface AiConversationCitation {
  reference: string
  citationType: 'SYSTEM_DOCUMENT' | 'PROGRAM_DOCUMENT' | 'ACADEMIC_CONTEXT' | 'MOODLE_CONTEXT' | 'ATTACHMENT'
  sourceId: string | null
  revisionId: string | null
  locator: string | null
  visibleLabel: string
}

export interface AiConversationMessage {
  id: string
  sequenceNumber: number
  displayContent?: string | null
  role: AssistantMessageRole
  content: string
  status: 'PENDING' | 'COMPLETED' | 'FAILED'
  model: string | null
  createdAt: string
  citations: AiConversationCitation[]
  attachments: AiChatAttachment[]
}

export interface AiConversationDetail {
  conversation: AiConversation
  messages: AiConversationMessage[]
}

export interface AiChatAttachment {
  id: string
  name: string
  mime: string
  sizeBytes: number
  createdAt: string
  attached: boolean
  truncated?: boolean
}

export interface AiKeyInfo {
  id: string
  label: string
  provider: string
  providerId: string
  maskedKey: string
  enabled: boolean
  usageCount: number
  lastUsedAt: string | null
}

export interface AiChatProvider {
  id: string
  name: string
  connectionType: 'GEMINI' | 'OPENAI_COMPATIBLE'
  baseUrl: string | null
}

export interface AiKeyUsageHistory {
  from: string
  to: string
  rows: {
    date: string
    keyId: string
    keyLabel: string
    maskedKey: string
    providerId: string
    providerName: string
    providerModel: string
    count: number
  }[]
}

export interface AiChatModel {
  id: string
  name: string
  active: boolean
}

export interface AiChatRoute {
  id: string
  modelId: string
  providerId: string
  providerModel: string
  priority: number
  providerName: string
  connectionType: AiChatProvider['connectionType']
  baseUrl: string | null
}

export type AiPromptMode = 'COMMON' | 'APPLICATION' | AssistantMode

export interface AiPromptVersion {
  id: string
  mode: AiPromptMode
  language: string
  versionNumber: number
  content: string
  status: 'DRAFT' | 'PUBLISHED' | 'ARCHIVED'
  createdAt: string
  publishedAt: string | null
}
