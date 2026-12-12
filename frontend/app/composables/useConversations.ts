import type {
  AiChatAttachment,
  AiConversation,
  AiConversationDetail,
  AiConversationMessage,
  AssistantAcademicContext,
  AssistantMode,
} from '~/types/ai'

export function useConversations() {
  const api = useApi()
  const conversations = ref<AiConversation[]>([])
  const active = ref<AiConversationDetail | null>(null)
  const attachments = ref<AiChatAttachment[]>([])
  const loading = ref(false)

  async function refresh(): Promise<void> {
    loading.value = true
    try {
      conversations.value = await api.request<AiConversation[]>('/assistant/conversations')
    } finally {
      loading.value = false
    }
  }

  async function select(id: string): Promise<void> {
    const [detail, files] = await Promise.all([
      api.request<AiConversationDetail>(`/assistant/conversations/${id}`),
      api.request<AiChatAttachment[]>(`/assistant/conversations/${id}/attachments`),
    ])
    active.value = detail
    attachments.value = files
  }

  async function create(mode: AssistantMode, context?: AssistantAcademicContext): Promise<AiConversation> {
    const conversation = await api.request<AiConversation>('/assistant/conversations', {
      method: 'POST',
      body: { mode, academicContext: context },
    })
    await refresh()
    await select(conversation.id)
    return conversation
  }

  async function rename(id: string, title: string): Promise<void> {
    await api.request(`/assistant/conversations/${id}`, {
      method: 'PATCH',
      body: { title },
    })
    await refresh()
    if (active.value?.conversation.id === id) {
      await select(id)
    }
  }

  async function remove(id: string): Promise<void> {
    await api.request(`/assistant/conversations/${id}`, { method: 'DELETE' })
    if (active.value?.conversation.id === id) {
      active.value = null
      attachments.value = []
    }
    await refresh()
  }

  async function send(
    id: string,
    content: string,
    attachmentIds: string[],
    idempotencyKey: string,
    interventionLabel?: string,
  ): Promise<AiConversationMessage> {
    const response = await api.request<AiConversationMessage>(`/assistant/conversations/${id}/messages`, {
      method: 'POST',
      body: { content, attachmentIds, idempotencyKey, interventionLabel },
    })
    if (active.value?.conversation.id === id) {
      await select(id)
    }
    await refresh()
    return response
  }

  async function upload(id: string, file: File): Promise<AiChatAttachment> {
    const form = new FormData()
    form.append('file', file)
    const uploaded = await api.request<AiChatAttachment>(`/assistant/conversations/${id}/attachments`, {
      method: 'POST',
      body: form,
    })
    attachments.value = await api.request<AiChatAttachment[]>(`/assistant/conversations/${id}/attachments`)
    return uploaded
  }

  async function removeAttachment(id: string, attachmentId: string): Promise<void> {
    await api.request(`/assistant/conversations/${id}/attachments/${attachmentId}`, { method: 'DELETE' })
    attachments.value = attachments.value.filter((item) => item.id !== attachmentId)
  }

  return {
    conversations,
    active,
    attachments,
    loading,
    refresh,
    select,
    create,
    rename,
    remove,
    send,
    upload,
    removeAttachment,
  }
}
