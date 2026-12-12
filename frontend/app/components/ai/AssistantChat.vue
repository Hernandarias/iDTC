<script setup lang="ts">
import type { AssistantLaunchRequest } from '~/composables/useTeacherAssistant'
import type { AiConversation, AssistantAcademicContext, AssistantMode } from '~/types/ai'
import type { DevelopmentSummary } from '~/types/development'
import type { PlanningSummary } from '~/types/planning'
import type { ProgramSummary } from '~/types/program'
import { apiErrorCode } from '~/utils/api-error'

const props = defineProps<{
  open: boolean
  academicContext?: Omit<AssistantAcademicContext, 'locale'>
  beforeQuery?: () => Promise<boolean>
  launchRequest?: AssistantLaunchRequest | null
}>()
const emit = defineEmits<{ 'update:open': [value: boolean] }>()
const { locale, t, te } = useI18n()
const { user } = useAuth()
const api = useApi()
const chats = useConversations()
const question = ref('')
const pending = ref(false)
const errorMessage = ref('')
const historyOpen = ref(false)
const historyPage = ref(0)
const followupPresentation = ref<{ content: string; label: string } | null>(null)
useOverlayScrollLock(() => props.open)
const orderedConversations = computed(() =>
  [...chats.conversations.value].sort(
    (first, second) =>
      Date.parse(second.lastMessageAt || second.createdAt) -
      Date.parse(first.lastMessageAt || first.createdAt),
  ),
)
const visibleConversations = computed(() =>
  orderedConversations.value.slice(historyPage.value * 25, (historyPage.value + 1) * 25),
)
watch(
  () => chats.conversations.value.length,
  () => {
    historyPage.value = Math.min(
      historyPage.value,
      Math.max(0, Math.ceil(chats.conversations.value.length / 25) - 1),
    )
  },
)
function chatDate(value: string): string {
  return new Intl.DateTimeFormat(locale.value, { dateStyle: 'short', timeStyle: 'short' }).format(
    new Date(value),
  )
}
const fileInput = ref<HTMLInputElement | null>(null)
const messageList = ref<HTMLElement | null>(null)
const dialog = ref<HTMLElement | null>(null)
const viewportStyle = shallowRef<Record<string, string>>()
const selectedAttachmentIds = ref<string[]>([])
const imagePreviews = ref<Record<string, string>>({})
const uploadPending = ref(false)
const draftMessagesByConversation = ref(new Map<string, string>())
const draftSelectedAttachmentsByConversation = ref(new Map<string, string[]>())

function saveConversationDraft(conversationId?: string | null): void {
  const id = conversationId ?? chats.active.value?.conversation.id
  if (!id) {
    return
  }
  draftMessagesByConversation.value.set(id, question.value)
  draftSelectedAttachmentsByConversation.value.set(id, [...selectedAttachmentIds.value])
}

function restoreConversationDraft(conversationId?: string | null): void {
  const id = conversationId ?? chats.active.value?.conversation.id
  if (!id) {
    question.value = ''
    selectedAttachmentIds.value = []
    return
  }
  question.value = draftMessagesByConversation.value.get(id) ?? ''
  const savedAttachments = draftSelectedAttachmentsByConversation.value.get(id)
  if (savedAttachments) {
    const unattachedIds = new Set(
      chats.attachments.value.filter((file) => !file.attached).map((file) => file.id),
    )
    selectedAttachmentIds.value = savedAttachments.filter((fileId) => unattachedIds.has(fileId))
  } else {
    selectedAttachmentIds.value = chats.attachments.value
      .filter((file) => !file.attached)
      .map((file) => file.id)
  }
}
const attachmentLimits = ref({ maxFiles: 3, maxTotalBytes: 3 * 1024 * 1024 })
const confirmDelete = ref<AiConversation | null>(null)
const renameConversation = ref<AiConversation | null>(null)
const renameTitle = ref('')
const pendingRequest = ref<{
  conversationId: string
  content: string
  attachments: string[]
  key: string
  interventionLabel?: string
} | null>(null)
const LAST_CHAT_KEY = 'idtc_last_conversation_id'
const lastConsultedId = ref<string | null>(null)
const pendingConversationId = ref<string | null>(null)
const isThinking = computed(
  () => pending.value && chats.active.value?.conversation.id === pendingConversationId.value,
)

function getStoredConversationId(): string | null {
  if (!import.meta.client) {
    return null
  }
  try {
    return localStorage.getItem(LAST_CHAT_KEY)
  } catch (error) {
    console.debug('Failed to get stored conversation id', error)
    return null
  }
}
function setStoredConversationId(id: string | null): void {
  if (!import.meta.client) {
    return
  }
  try {
    if (id) {
      localStorage.setItem(LAST_CHAT_KEY, id)
    } else {
      localStorage.removeItem(LAST_CHAT_KEY)
    }
  } catch (error) {
    console.debug('Failed to set stored conversation id', error)
  }
}

const currentMode = computed<AssistantMode>(() => {
  if (props.academicContext?.developmentId) {
    return 'DEVELOPMENT'
  }
  if (props.academicContext?.planningId || props.academicContext?.revisionId) {
    return 'PLANNING'
  }
  if (props.academicContext?.programId) {
    return 'PROGRAM'
  }
  return 'GENERAL'
})
const currentResourceId = computed(
  () =>
    props.academicContext?.developmentId ||
    props.academicContext?.revisionId ||
    props.academicContext?.planningId ||
    props.academicContext?.programId ||
    null,
)
const canSubmit = computed(
  () =>
    (question.value.trim().length > 0 || selectedAttachmentIds.value.length > 0) &&
    !pending.value &&
    !uploadPending.value,
)
const pendingAttachments = computed(() =>
  chats.attachments.value.filter((file) => selectedAttachmentIds.value.includes(file.id)),
)
const hasTruncatedAttachments = computed(() =>
  pendingAttachments.value.some((file) => Boolean(file.truncated)),
)
const greeting = ref('')
const initializing = ref(false)
let handledLaunchId = 0
let launching = false

async function launchChat(): Promise<void> {
  const request = props.launchRequest
  if (!request || handledLaunchId === request.id || pending.value || launching) {
    return
  }
  launching = true
  try {
    saveConversationDraft()
    const conversation = await chats.create('DEVELOPMENT', {
      developmentId: request.developmentId,
      locale: locale.value,
    })
    handledLaunchId = request.id
    lastConsultedId.value = conversation.id
    setStoredConversationId(conversation.id)
    selectedAttachmentIds.value = []
    followupPresentation.value = null
    if (request.displayMessage) {
      followupPresentation.value = { content: request.message.trim(), label: request.displayMessage }
    }
    historyPage.value = 0
    question.value = request.message
    historyOpen.value = false
    await nextTick()
    dialog.value?.focus({ preventScroll: true })
    await submit()
  } finally {
    launching = false
    if (props.open && props.launchRequest?.id !== request.id) {
      await launchChat()
    }
  }
}

watch(
  () => props.open,
  (open, _, onCleanup) => {
    if (!open || !import.meta.client) {
      return
    }
    const viewport = window.visualViewport
    if (!viewport) {
      return
    }

    const syncViewport = (): void => {
      viewportStyle.value = {
        '--chat-viewport-left': `${viewport.offsetLeft}px`,
        '--chat-viewport-top': `${viewport.offsetTop}px`,
        '--chat-viewport-width': `${viewport.width}px`,
        '--chat-viewport-height': `${viewport.height}px`,
      }
    }

    syncViewport()
    viewport.addEventListener('resize', syncViewport)
    viewport.addEventListener('scroll', syncViewport)
    onCleanup(() => {
      viewport.removeEventListener('resize', syncViewport)
      viewport.removeEventListener('scroll', syncViewport)
    })
  },
  { immediate: true },
)

watch(
  () => props.launchRequest?.id,
  async () => {
    if (!props.open || initializing.value) {
      return
    }
    try {
      await launchChat()
    } catch (error) {
      errorMessage.value = translatedError(error)
    }
  },
)

watch(pending, async (busy) => {
  if (busy || !props.open || initializing.value) {
    return
  }
  try {
    await launchChat()
  } catch (error) {
    errorMessage.value = translatedError(error)
  }
})

watch(
  () => props.open,
  async (open) => {
    if (!open) {
      saveConversationDraft()
      dragCounter = 0
      isDraggingOver.value = false
      return
    }
    errorMessage.value = ''
    initializing.value = true
    const hour = new Date().getHours()
    let period = 'night'
    if (hour >= 5 && hour < 12) {
      period = 'morning'
    }
    if (hour >= 12 && hour < 20) {
      period = 'afternoon'
    }
    greeting.value = t(`ai.assistant.greeting.${period}`, { name: user.value?.firstName || '' })
    try {
      const [limits] = await Promise.all([
        api.request<{ maxFiles: number; maxTotalBytes: number }>(
          '/assistant/conversations/attachment-limits',
        ),
        chats.refresh(),
      ])
      attachmentLimits.value = limits
      if (props.launchRequest && props.launchRequest.id !== handledLaunchId) {
        await launchChat()
        return
      }
      let lastTarget: AiConversation | undefined
      const storedId = lastConsultedId.value || getStoredConversationId()
      if (storedId) {
        lastTarget = chats.conversations.value.find((item) => item.id === storedId)
      }
      const matching = chats.conversations.value.find(
        (item) => item.mode === currentMode.value && item.resourceId === currentResourceId.value,
      )
      const target =
        lastTarget ||
        matching ||
        chats.conversations.value.find((item) => item.mode === 'GENERAL') ||
        chats.conversations.value[0]
      if (target) {
        lastConsultedId.value = target.id
        setStoredConversationId(target.id)
        await chats.select(target.id)
        restoreConversationDraft(target.id)
      } else {
        chats.active.value = null
        question.value = ''
        selectedAttachmentIds.value = []
      }
      await nextTick()
      dialog.value?.focus({ preventScroll: true })
      triggerScrollToEnd(600)
    } catch (error) {
      errorMessage.value = translatedError(error)
    } finally {
      initializing.value = false
    }
  },
)

function translatedError(error: unknown): string {
  const code = apiErrorCode(error)
  if (code && te(`errors.${code}`)) {
    return t(`errors.${code}`)
  }
  return t('ai.assistant.errors.unavailable')
}
function modeLabel(mode: AssistantMode): string {
  return t(`ai.assistant.modes.${mode.toLowerCase()}`)
}
function contextFor(mode: AssistantMode): AssistantAcademicContext | undefined {
  if (mode === 'GENERAL' || !props.academicContext) {
    return undefined
  }
  return { ...props.academicContext, locale: locale.value }
}
let autoScrollTimer: ReturnType<typeof setInterval> | null = null

function scrollToEnd(): void {
  if (messageList.value) {
    messageList.value.scrollTop = messageList.value.scrollHeight
  }
}
function triggerScrollToEnd(durationMs = 600): void {
  scrollToEnd()
  const startTime = Date.now()
  if (autoScrollTimer) {
    clearInterval(autoScrollTimer)
  }
  autoScrollTimer = setInterval(() => {
    scrollToEnd()
    if (Date.now() - startTime >= durationMs) {
      if (autoScrollTimer) {
        clearInterval(autoScrollTimer)
      }
      autoScrollTimer = null
    }
  }, 50)
}
function onUserScroll(): void {
  if (autoScrollTimer && messageList.value) {
    const isAtBottom =
      messageList.value.scrollHeight - messageList.value.scrollTop - messageList.value.clientHeight < 60
    if (!isAtBottom) {
      clearInterval(autoScrollTimer)
      autoScrollTimer = null
    }
  }
}
function clearPreviews(): void {
  for (const url of Object.values(imagePreviews.value)) {
    URL.revokeObjectURL(url)
  }
  imagePreviews.value = {}
}
onBeforeUnmount(() => {
  clearPreviews()
  if (autoScrollTimer) {
    clearInterval(autoScrollTimer)
  }
})

interface ResourceOption {
  id: string
  label: string
  secondary?: string
  updatedAt?: string
}

const newChatOpen = ref(false)
const newChatMode = ref<AssistantMode>('GENERAL')
const newChatResourceId = ref('')
const loadingResources = ref(false)
const resourceOptions = ref<ResourceOption[]>([])
const resourceSearch = ref('')
const resourcePage = ref(0)
const resourcePageSize = 6
const filteredResourceOptions = computed(() => {
  const search = resourceSearch.value.trim().toLocaleLowerCase(locale.value)
  if (!search) {
    return resourceOptions.value
  }
  return resourceOptions.value.filter((option) =>
    `${option.label} ${option.secondary || ''}`.toLocaleLowerCase(locale.value).includes(search),
  )
})
const resourcePageCount = computed(() => Math.ceil(filteredResourceOptions.value.length / resourcePageSize))
const visibleResourceOptions = computed(() =>
  filteredResourceOptions.value.slice(
    resourcePage.value * resourcePageSize,
    (resourcePage.value + 1) * resourcePageSize,
  ),
)
const resourcesByMode = ref<Record<AssistantMode, ResourceOption[]>>({
  GENERAL: [],
  PROGRAM: [],
  PLANNING: [],
  DEVELOPMENT: [],
})
const availableModes = computed(() =>
  (['GENERAL', 'PROGRAM', 'PLANNING', 'DEVELOPMENT'] as AssistantMode[]).filter(
    (mode) => mode === 'GENERAL' || resourcesByMode.value[mode].length > 0,
  ),
)

watch(resourceSearch, () => {
  resourcePage.value = 0
})

function resourceDate(value?: string): string {
  if (!value) {
    return ''
  }
  return new Intl.DateTimeFormat(locale.value, { dateStyle: 'medium', timeStyle: 'short' }).format(
    new Date(value),
  )
}

async function openNewChatModal(): Promise<void> {
  newChatMode.value = currentMode.value
  newChatResourceId.value = currentResourceId.value || ''
  resourceSearch.value = ''
  resourcePage.value = 0
  if (currentMode.value === 'PLANNING') {
    newChatResourceId.value = props.academicContext?.planningId || ''
  }
  newChatOpen.value = true
  loadingResources.value = true
  try {
    const [programs, plannings, developments] = await Promise.all([
      allResources<ProgramSummary>('/teacher/programs'),
      allResources<PlanningSummary>('/teacher/plannings'),
      allResources<DevelopmentSummary>('/teacher/developments'),
    ])
    resourcesByMode.value = {
      GENERAL: [],
      PROGRAM: programs.map((item) => ({
        id: item.id,
        label: item.name || t('ai.assistant.unnamedResource'),
        secondary: item.knowledgeArea || undefined,
        updatedAt: item.updatedAt,
      })),
      PLANNING: plannings
        .filter((item) => item.accessRole !== null)
        .map((item) => ({
          id: item.id,
          label: item.name || item.programName || t('ai.assistant.modes.planning'),
          secondary: [item.programName, item.year, item.period].filter(Boolean).join(' · '),
          updatedAt: item.updatedAt,
        })),
      DEVELOPMENT: developments.map((item) => ({
        id: item.id,
        label: item.name,
        secondary: item.planningName || undefined,
        updatedAt: item.updatedAt,
      })),
    }
    if (!availableModes.value.includes(newChatMode.value)) {
      newChatMode.value = 'GENERAL'
    }
    loadResourceOptions()
  } catch (error) {
    errorMessage.value = translatedError(error)
  } finally {
    loadingResources.value = false
  }
}

async function onNewChatModeChange(): Promise<void> {
  newChatResourceId.value = ''
  resourceSearch.value = ''
  resourcePage.value = 0
  await loadResourceOptions()
}

function loadResourceOptions(): void {
  resourceOptions.value = resourcesByMode.value[newChatMode.value]
  const selectedIndex = resourceOptions.value.findIndex((option) => option.id === newChatResourceId.value)
  if (selectedIndex < 0) {
    newChatResourceId.value = ''
  } else {
    resourcePage.value = Math.floor(selectedIndex / resourcePageSize)
  }
}

async function confirmCreateChat(): Promise<void> {
  errorMessage.value = ''
  try {
    saveConversationDraft()
    let context: AssistantAcademicContext | undefined
    if (newChatMode.value === 'PROGRAM') {
      context = { programId: newChatResourceId.value, locale: locale.value }
    } else if (newChatMode.value === 'PLANNING') {
      context = { planningId: newChatResourceId.value, locale: locale.value }
      if (
        props.academicContext?.planningId === newChatResourceId.value &&
        props.academicContext?.revisionId
      ) {
        context.revisionId = props.academicContext.revisionId
      }
    } else if (newChatMode.value === 'DEVELOPMENT') {
      context = { developmentId: newChatResourceId.value, locale: locale.value }
    }
    const created = await chats.create(newChatMode.value, context)
    lastConsultedId.value = created.id
    setStoredConversationId(created.id)
    question.value = ''
    pendingRequest.value = null
    selectedAttachmentIds.value = []
    clearPreviews()
    newChatOpen.value = false
    historyOpen.value = false
    await nextTick()
    triggerScrollToEnd(600)
  } catch (error) {
    errorMessage.value = translatedError(error)
  }
}

async function createNew(): Promise<void> {
  await openNewChatModal()
}

async function allResources<T>(path: string): Promise<T[]> {
  const items: T[] = []
  let page = 0
  let totalPages = 1
  while (page < totalPages) {
    const result = await api.request<{ items: T[]; totalPages: number }>(`${path}?page=${page}&size=100`)
    items.push(...result.items)
    totalPages = result.totalPages
    page += 1
  }
  return items
}
async function selectConversation(id: string): Promise<void> {
  try {
    saveConversationDraft()
    lastConsultedId.value = id
    setStoredConversationId(id)
    await chats.select(id)
    pendingRequest.value = null
    restoreConversationDraft(id)
    clearPreviews()
    historyOpen.value = false
    await nextTick()
    triggerScrollToEnd(600)
  } catch (error) {
    errorMessage.value = translatedError(error)
  }
}
async function submit(): Promise<void> {
  let content = question.value.trim()
  if (followupPresentation.value?.label === content) {
    content = followupPresentation.value.content
  }
  if (!content && selectedAttachmentIds.value.length) {
    content = t('ai.assistant.attachmentQuestion')
  }
  if (!content || pending.value) {
    return
  }
  errorMessage.value = ''

  const textToSend = content
  let interventionLabel: string | undefined
  if (followupPresentation.value?.content === textToSend) {
    interventionLabel = followupPresentation.value.label
  }
  const selected = [...selectedAttachmentIds.value]
  question.value = ''
  selectedAttachmentIds.value = []

  pending.value = true
  try {
    let conversation = chats.active.value?.conversation
    if (!conversation) {
      conversation = await chats.create(currentMode.value, contextFor(currentMode.value))
    }
    pendingConversationId.value = conversation.id
    lastConsultedId.value = conversation.id
    setStoredConversationId(conversation.id)
    if (
      conversation.mode === currentMode.value &&
      conversation.resourceId === currentResourceId.value &&
      props.beforeQuery &&
      !(await props.beforeQuery())
    ) {
      errorMessage.value = t('ai.assistant.errors.saveFailed')
      question.value = interventionLabel || textToSend
      selectedAttachmentIds.value = selected
      return
    }

    if (chats.active.value) {
      const tempId = 'temp-' + crypto.randomUUID()
      chats.active.value.messages.push({
        id: tempId,
        sequenceNumber: (chats.active.value.messages.length || 0) + 1,
        role: 'USER',
        content: textToSend,
        displayContent: interventionLabel,
        status: 'COMPLETED',
        model: null,
        createdAt: new Date().toISOString(),
        citations: [],
        attachments: chats.attachments.value.filter((file) => selected.includes(file.id)),
      })
    }
    await nextTick()
    triggerScrollToEnd(400)

    const previous = pendingRequest.value
    const sameRequest =
      previous?.conversationId === conversation.id &&
      previous.content === textToSend &&
      previous.interventionLabel === interventionLabel &&
      JSON.stringify(previous.attachments) === JSON.stringify(selected)
    let key: string = crypto.randomUUID()
    if (sameRequest && previous) {
      key = previous.key
    }
    pendingRequest.value = {
      conversationId: conversation.id,
      content: textToSend,
      attachments: selected,
      key,
      interventionLabel,
    }
    await chats.send(conversation.id, textToSend, selected, key, interventionLabel)
    followupPresentation.value = null
    historyPage.value = 0
    draftMessagesByConversation.value.delete(conversation.id)
    draftSelectedAttachmentsByConversation.value.delete(conversation.id)
    pendingRequest.value = null
    await nextTick()
    triggerScrollToEnd(600)
  } catch (error) {
    errorMessage.value = translatedError(error)
    if (chats.active.value) {
      await chats.select(chats.active.value.conversation.id).catch(() => undefined)
    }
    question.value = interventionLabel || textToSend
    selectedAttachmentIds.value = selected
  } finally {
    pending.value = false
    pendingConversationId.value = null
    await nextTick()
    triggerScrollToEnd(600)
  }
}
const isDraggingOver = ref(false)
let dragCounter = 0

function hasFiles(e: DragEvent): boolean {
  if (!e.dataTransfer) {
    return false
  }
  return Array.from(e.dataTransfer.types || []).includes('Files')
}

function onDragEnter(e: DragEvent): void {
  if (!hasFiles(e)) {
    return
  }
  dragCounter++
  isDraggingOver.value = true
}

function onDragOver(e: DragEvent): void {
  if (!hasFiles(e)) {
    return
  }
  e.preventDefault()
  if (e.dataTransfer) {
    e.dataTransfer.dropEffect = 'copy'
  }
}

function onDragLeave(e: DragEvent): void {
  if (!hasFiles(e)) {
    return
  }
  dragCounter--
  if (dragCounter <= 0) {
    dragCounter = 0
    isDraggingOver.value = false
  }
}

async function processFiles(files: File[]): Promise<void> {
  if (!files.length) {
    return
  }
  uploadPending.value = true
  errorMessage.value = ''
  try {
    let conversation = chats.active.value?.conversation
    if (!conversation) {
      conversation = await chats.create(currentMode.value, contextFor(currentMode.value))
    }
    for (const file of files) {
      if (!/\.(pdf|docx|txt|md|png|jpe?g)$/i.test(file.name)) {
        errorMessage.value = t('ai.assistant.errors.fileType')
        continue
      }
      if (chats.attachments.value.length >= attachmentLimits.value.maxFiles) {
        errorMessage.value = t('ai.assistant.errors.fileLimit', { count: attachmentLimits.value.maxFiles })
        break
      }
      const usedBytes = chats.attachments.value.reduce((sum, item) => sum + item.sizeBytes, 0)
      if (file.size > attachmentLimits.value.maxTotalBytes - usedBytes) {
        errorMessage.value = t('ai.assistant.errors.fileTooLarge', {
          size: attachmentLimits.value.maxTotalBytes / (1024 * 1024),
        })
        continue
      }
      try {
        const uploaded = await chats.upload(conversation.id, file)
        selectedAttachmentIds.value.push(uploaded.id)
        saveConversationDraft(conversation.id)
        if (uploaded.mime.startsWith('image/')) {
          imagePreviews.value[uploaded.id] = URL.createObjectURL(file)
        }
      } catch (error) {
        errorMessage.value = translatedError(error)
      }
    }
  } catch (error) {
    errorMessage.value = translatedError(error)
  } finally {
    uploadPending.value = false
  }
}

async function uploadFile(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement
  const files = [...(input.files || [])]
  input.value = ''
  await processFiles(files)
}

async function onDrop(e: DragEvent): Promise<void> {
  if (!hasFiles(e)) {
    return
  }
  e.preventDefault()
  dragCounter = 0
  isDraggingOver.value = false
  if (uploadPending.value) {
    return
  }
  const files = [...(e.dataTransfer?.files || [])]
  await processFiles(files)
}
async function deleteAttachment(id: string): Promise<void> {
  const conversationId = chats.active.value?.conversation.id
  if (!conversationId) {
    return
  }
  try {
    await chats.removeAttachment(conversationId, id)
    selectedAttachmentIds.value = selectedAttachmentIds.value.filter((value) => value !== id)
    const saved = draftSelectedAttachmentsByConversation.value.get(conversationId)
    if (saved) {
      draftSelectedAttachmentsByConversation.value.set(
        conversationId,
        saved.filter((value) => value !== id),
      )
    }
    if (imagePreviews.value[id]) {
      URL.revokeObjectURL(imagePreviews.value[id])
      imagePreviews.value = Object.fromEntries(
        Object.entries(imagePreviews.value).filter(([key]) => key !== id),
      )
    }
  } catch (error) {
    errorMessage.value = translatedError(error)
  }
}
async function removeConversation(): Promise<void> {
  if (!confirmDelete.value) {
    return
  }
  try {
    const deletedId = confirmDelete.value.id
    draftMessagesByConversation.value.delete(deletedId)
    draftSelectedAttachmentsByConversation.value.delete(deletedId)
    await chats.remove(deletedId)
    if (lastConsultedId.value === deletedId) {
      lastConsultedId.value = null
      setStoredConversationId(null)
    }
    pendingRequest.value = null
    clearPreviews()
    confirmDelete.value = null
    const next = chats.conversations.value[0]
    if (next) {
      await selectConversation(next.id)
    } else {
      chats.active.value = null
      question.value = ''
      selectedAttachmentIds.value = []
    }
  } catch (error) {
    errorMessage.value = translatedError(error)
  }
}
async function saveTitle(): Promise<void> {
  if (!renameConversation.value || !renameTitle.value.trim()) {
    return
  }
  try {
    await chats.rename(renameConversation.value.id, renameTitle.value.trim())
    renameConversation.value = null
  } catch (error) {
    errorMessage.value = translatedError(error)
  }
}
function beginRename(conversation: AiConversation): void {
  renameConversation.value = conversation
  renameTitle.value = conversation.title
}
function onKeydown(event: KeyboardEvent): void {
  if (event.key !== 'Enter' || event.shiftKey) {
    return
  }
  event.preventDefault()
  void submit()
}
</script>

<template>
  <Teleport to="body">
    <Transition
      name="assistant-panel"
      @after-enter="triggerScrollToEnd(300)"
    >
      <div
        v-if="open"
        class="chat-layer"
        :style="viewportStyle"
      >
        <button
          class="chat-backdrop"
          type="button"
          :aria-label="$t('common.close')"
          @click="emit('update:open', false)"
        />
        <section
          ref="dialog"
          class="chat-shell"
          :class="{ 'show-history': historyOpen }"
          role="dialog"
          aria-modal="true"
          tabindex="-1"
          :aria-label="$t('ai.assistant.title')"
          @keydown.esc="emit('update:open', false)"
        >
          <button
            v-if="historyOpen"
            class="chat-history-scrim"
            type="button"
            :aria-label="$t('common.close')"
            @click="historyOpen = false"
          />
          <aside
            class="chat-history"
            :aria-label="$t('ai.assistant.history')"
          >
            <div class="chat-history-head">
              <div>
                <small class="chat-eyebrow">{{ $t('ai.assistant.title') }}</small>
                <h2>{{ $t('ai.assistant.history') }}</h2>
              </div>
              <button
                class="chat-icon chat-history-close"
                type="button"
                :title="$t('common.close')"
                :aria-label="$t('common.close')"
                @click="historyOpen = false"
              >
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  close
                </span>
              </button>
            </div>
            <button
              class="chat-new-general secondary-btn"
              type="button"
              @click="createNew()"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                add_comment
              </span>
              {{ $t('ai.assistant.newChat') }}
            </button>
            <div class="chat-list">
              <div
                v-for="conversation in visibleConversations"
                :key="conversation.id"
                class="chat-item"
                :class="{ active: chats.active.value?.conversation.id === conversation.id }"
              >
                <button
                  type="button"
                  class="chat-item-select"
                  @click="selectConversation(conversation.id)"
                >
                  <strong>{{ conversation.title }}</strong>
                  <small>
                    {{ modeLabel(conversation.mode) }}
                    <template v-if="conversation.resourceLabel">· {{ conversation.resourceLabel }}</template>
                  </small>
                  <time :datetime="conversation.lastMessageAt || conversation.createdAt">
                    {{ chatDate(conversation.lastMessageAt || conversation.createdAt) }}
                  </time>
                </button>
                <div class="chat-item-actions">
                  <button
                    class="chat-icon"
                    type="button"
                    :title="$t('ai.assistant.rename')"
                    :aria-label="$t('ai.assistant.rename')"
                    @click="beginRename(conversation)"
                  >
                    <span
                      class="material-symbols-rounded"
                      aria-hidden="true"
                    >
                      edit
                    </span>
                  </button>
                  <button
                    class="chat-icon"
                    type="button"
                    :title="$t('ai.assistant.delete')"
                    :aria-label="$t('ai.assistant.delete')"
                    @click="confirmDelete = conversation"
                  >
                    <span
                      class="material-symbols-rounded"
                      aria-hidden="true"
                    >
                      delete
                    </span>
                  </button>
                </div>
              </div>
              <p
                v-if="!chats.conversations.value.length && !chats.loading.value"
                class="chat-list-empty"
              >
                {{ $t('ai.assistant.noChats') }}
              </p>
            </div>
            <AppPagination
              v-model:page="historyPage"
              :page-size="25"
              :total="chats.conversations.value.length"
            />
          </aside>
          <div
            class="chat-main"
            :class="{ 'chat-drop-active': isDraggingOver }"
            @dragenter="onDragEnter"
            @dragover="onDragOver"
            @dragleave="onDragLeave"
            @drop="onDrop"
          >
            <div
              v-if="isDraggingOver"
              class="chat-drop-overlay"
            >
              <div class="chat-drop-content">
                <span
                  class="material-symbols-rounded chat-drop-icon"
                  aria-hidden="true"
                >
                  upload_file
                </span>
                <p class="chat-drop-title">{{ $t('ai.assistant.dropFilesTitle') }}</p>
                <small class="chat-drop-hint">{{ $t('ai.assistant.dropFilesHint') }}</small>
              </div>
            </div>
            <header class="chat-head">
              <button
                class="chat-icon chat-history-toggle"
                type="button"
                :title="$t('ai.assistant.history')"
                :aria-label="$t('ai.assistant.history')"
                :aria-expanded="historyOpen"
                @click="historyOpen = !historyOpen"
              >
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  menu
                </span>
              </button>
              <div class="chat-head-copy">
                <strong>{{ chats.active.value?.conversation.title || $t('ai.assistant.title') }}</strong>
                <small>
                  {{ modeLabel(chats.active.value?.conversation.mode || currentMode) }}
                  <template v-if="chats.active.value?.conversation.resourceLabel">
                    · {{ chats.active.value.conversation.resourceLabel }}
                  </template>
                </small>
              </div>
              <button
                class="chat-icon"
                type="button"
                :title="$t('common.close')"
                :aria-label="$t('common.close')"
                @click="emit('update:open', false)"
              >
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  close
                </span>
              </button>
            </header>
            <div
              ref="messageList"
              class="chat-messages"
              aria-live="polite"
              @scroll="onUserScroll"
            >
              <div
                v-if="!chats.active.value?.messages.length"
                class="chat-empty"
              >
                <span
                  class="chat-empty-mark material-symbols-rounded"
                  aria-hidden="true"
                >
                  auto_awesome
                </span>
                <h3 class="chat-greeting">{{ greeting }}</h3>
                <p class="chat-empty-question">{{ $t('ai.assistant.emptyTitle') }}</p>
              </div>
              <AssistantMessage
                v-for="message in chats.active.value?.messages || []"
                :key="message.id"
                :message="message"
                @rendered="scrollToEnd"
              />
              <div
                v-if="isThinking"
                class="chat-thinking"
                role="status"
              >
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  auto_awesome
                </span>
                {{ $t('ai.assistant.thinking') }}
                <span
                  class="chat-thinking-dots"
                  aria-hidden="true"
                >
                  <i />
                  <i />
                  <i />
                </span>
              </div>
            </div>
            <footer class="chat-footer">
              <p
                v-if="errorMessage"
                class="chat-error"
                role="alert"
              >
                {{ errorMessage }}
              </p>
              <div
                v-if="hasTruncatedAttachments"
                class="chat-attachment-warning"
                role="status"
              >
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  warning
                </span>
                <span>{{ $t('ai.assistant.attachmentTruncatedWarning') }}</span>
              </div>
              <div
                v-if="pendingAttachments.length"
                class="chat-files"
              >
                <div
                  v-for="file in pendingAttachments"
                  :key="file.id"
                  class="chat-file"
                >
                  <img
                    v-if="imagePreviews[file.id]"
                    class="chat-file-preview"
                    :src="imagePreviews[file.id]"
                    :alt="file.name"
                  />
                  <span
                    v-else
                    class="material-symbols-rounded"
                    aria-hidden="true"
                  >
                    description
                  </span>
                  <span class="chat-file-name">{{ file.name }}</span>
                  <button
                    class="chat-icon"
                    type="button"
                    :title="$t('ai.assistant.removeAttachment')"
                    :aria-label="$t('ai.assistant.removeAttachment')"
                    @click="deleteAttachment(file.id)"
                  >
                    <span
                      class="material-symbols-rounded"
                      aria-hidden="true"
                    >
                      close
                    </span>
                  </button>
                </div>
              </div>
              <div class="chat-compose-row">
                <input
                  ref="fileInput"
                  class="sr-only"
                  type="file"
                  accept=".pdf,.docx,.txt,.md,.png,.jpg,.jpeg"
                  multiple
                  @change="uploadFile"
                />
                <button
                  class="chat-icon chat-attach"
                  type="button"
                  :disabled="uploadPending || chats.attachments.value.length >= attachmentLimits.maxFiles"
                  :title="$t('ai.assistant.attach')"
                  :aria-label="$t('ai.assistant.attach')"
                  @click="fileInput?.click()"
                >
                  <svg
                    width="22"
                    height="22"
                    viewBox="0 0 24 24"
                    fill="none"
                    stroke="currentColor"
                    stroke-width="2"
                    stroke-linecap="round"
                    aria-hidden="true"
                  >
                    <path d="M16 7v10a4 4 0 0 1-8 0V6a2.5 2.5 0 0 1 5 0v10a1 1 0 0 1-2 0V7" />
                  </svg>
                </button>
                <textarea
                  v-model="question"
                  rows="2"
                  :placeholder="$t('ai.assistant.placeholder')"
                  :maxlength="200000"
                  @keydown="onKeydown"
                />
                <button
                  class="chat-send"
                  type="button"
                  :disabled="!canSubmit"
                  :title="$t('ai.assistant.send')"
                  :aria-label="$t('ai.assistant.send')"
                  @click="submit"
                >
                  <svg
                    width="22"
                    height="22"
                    viewBox="0 0 24 24"
                    fill="none"
                    stroke="currentColor"
                    stroke-width="2"
                    stroke-linecap="round"
                    stroke-linejoin="round"
                    aria-hidden="true"
                  >
                    <path d="M12 19V5m-6 6 6-6 6 6" />
                  </svg>
                </button>
              </div>
              <small class="chat-compose-hint">
                {{ $t('ai.assistant.composeHint') }} ·
                {{
                  $t('ai.assistant.attachmentHint', {
                    count: attachmentLimits.maxFiles,
                    size: attachmentLimits.maxTotalBytes / (1024 * 1024),
                  })
                }}
              </small>
            </footer>
          </div>
        </section>
      </div>
    </Transition>
    <AppDialog
      :open="!!confirmDelete"
      size="small"
      :title="$t('ai.assistant.deleteTitle')"
      @close="confirmDelete = null"
    >
      <p>{{ $t('ai.assistant.deleteText', { title: confirmDelete?.title }) }}</p>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="confirmDelete = null"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="danger-btn"
          type="button"
          @click="removeConversation"
        >
          {{ $t('ai.assistant.delete') }}
        </button>
      </template>
    </AppDialog>
    <AppDialog
      :open="!!renameConversation"
      size="small"
      form
      :title="$t('ai.assistant.rename')"
      @close="renameConversation = null"
      @submit="saveTitle"
    >
      <label class="field">
        <span>{{ $t('ai.assistant.chatTitle') }}</span>
        <input
          v-model="renameTitle"
          class="input"
          maxlength="255"
          required
        />
      </label>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="renameConversation = null"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="submit"
        >
          {{ $t('common.save') }}
        </button>
      </template>
    </AppDialog>
    <AppDialog
      :open="newChatOpen"
      size="medium"
      :title="$t('ai.assistant.newChatTitle')"
      :eyebrow="$t('ai.assistant.title')"
      form
      @close="newChatOpen = false"
      @submit="confirmCreateChat"
    >
      <div class="ai-new-chat-form">
        <label class="field">
          <span>{{ $t('ai.assistant.selectMode') }}</span>
          <select
            v-model="newChatMode"
            class="select"
            :disabled="loadingResources"
            @change="onNewChatModeChange"
          >
            <option
              v-for="mode in availableModes"
              :key="mode"
              :value="mode"
            >
              {{ modeLabel(mode) }}
            </option>
          </select>
          <small class="field-hint">
            {{ $t(`ai.assistant.modeDescriptions.${newChatMode.toLowerCase()}`) }}
          </small>
        </label>

        <div
          v-if="newChatMode !== 'GENERAL'"
          class="field"
        >
          <span>{{ $t('ai.assistant.selectResource') }}</span>
          <label class="academic-search ai-resource-search">
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              search
            </span>
            <input
              v-model="resourceSearch"
              class="input"
              :placeholder="$t('ai.assistant.searchResources')"
              :aria-label="$t('ai.assistant.searchResources')"
            />
          </label>
          <div
            v-if="loadingResources"
            class="ai-resource-loading"
          >
            <span class="spinner brand" />
            {{ $t('ai.assistant.loadingResources') }}
          </div>
          <template v-else-if="resourceOptions.length">
            <small class="ai-resource-count">
              {{ $t('ai.assistant.resourceResults', { count: filteredResourceOptions.length }) }}
            </small>
            <div class="ai-resource-list">
              <button
                v-for="option in visibleResourceOptions"
                :key="option.id"
                class="academic-panel ai-resource-option"
                :class="{ selected: newChatResourceId === option.id }"
                type="button"
                :aria-pressed="newChatResourceId === option.id"
                @click="newChatResourceId = option.id"
              >
                <span class="ai-resource-copy">
                  <strong>{{ option.label }}</strong>
                  <small v-if="option.secondary">{{ option.secondary }}</small>
                  <small v-if="option.updatedAt">
                    {{ $t('ai.assistant.updatedAt', { date: resourceDate(option.updatedAt) }) }}
                  </small>
                </span>
                <span
                  v-if="newChatResourceId === option.id"
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  check_circle
                </span>
                <span
                  v-else
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  radio_button_unchecked
                </span>
              </button>
            </div>
            <p
              v-if="!filteredResourceOptions.length"
              class="ai-no-resources"
            >
              {{ $t('ai.assistant.noMatchingResources') }}
            </p>
            <nav
              v-if="resourcePageCount > 1"
              class="course-pagination ai-resource-pagination"
            >
              <button
                class="secondary-btn"
                type="button"
                :disabled="resourcePage === 0"
                @click="resourcePage--"
              >
                {{ $t('deliveries.list.previous') }}
              </button>
              <span>{{ resourcePage + 1 }} / {{ resourcePageCount }}</span>
              <button
                class="secondary-btn"
                type="button"
                :disabled="resourcePage + 1 >= resourcePageCount"
                @click="resourcePage++"
              >
                {{ $t('deliveries.list.next') }}
              </button>
            </nav>
          </template>
          <p
            v-else
            class="ai-no-resources"
          >
            {{ $t('ai.assistant.noResourcesFound') }}
          </p>
        </div>
      </div>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="newChatOpen = false"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="submit"
          :disabled="loadingResources || (newChatMode !== 'GENERAL' && !newChatResourceId)"
        >
          {{ $t('ai.assistant.createChat') }}
        </button>
      </template>
    </AppDialog>
  </Teleport>
</template>

<style scoped>
.chat-layer {
  --chat-gutter: 16px;

  position: fixed;
  z-index: 250;
  inset: 0;
}

.chat-backdrop {
  position: absolute;
  inset: 0;
  width: 100%;
  background: color-mix(in srgb, var(--backdrop) 42%, transparent);
  backdrop-filter: blur(5px);
}

.chat-shell {
  position: absolute;
  inset-block: var(--chat-gutter);
  right: var(--chat-gutter);
  display: grid;
  grid-template-columns: 280px minmax(0, 1fr);
  grid-template-rows: minmax(0, 1fr);
  min-width: 0;
  width: min(1120px, calc(100% - 2 * var(--chat-gutter)));
  overflow: hidden;
  border: 1px solid var(--line);
  border-radius: 26px;
  background: color-mix(in srgb, var(--panel) 88%, transparent);
  box-shadow: 0 28px 70px color-mix(in srgb, var(--brand-primary-strong) 25%, transparent);
  backdrop-filter: blur(18px);
  color: var(--text);
}

.chat-history {
  display: grid;
  grid-template-rows: auto auto minmax(0, 1fr) auto;
  gap: 14px;
  min-height: 0;
  padding: 18px;
  border-right: 1px solid var(--line);
  background: color-mix(in srgb, var(--bg-secondary) 70%, transparent);
}

.chat-history-scrim {
  display: none;
}

.chat-history-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 8px;
}

.chat-history-actions {
  display: flex;
  align-items: center;
}

.chat-icon.chat-history-close {
  display: none;
}

.chat-history-head .chat-eyebrow {
  color: var(--brand-primary);
  font-size: 0.69rem;
  font-weight: 900;
  letter-spacing: 0.1em;
  text-transform: uppercase;
}

.chat-history-head h2 {
  margin: 1px 0 0;
  font-size: 1.1rem;
}

.chat-new-general {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  width: 100%;
}

.chat-list {
  display: grid;
  align-content: start;
  gap: 8px;
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
}

.chat-list-empty {
  color: var(--muted);
  font-size: 0.85rem;
}

.chat-item {
  display: flex;
  align-items: center;
  min-width: 0;
  border: 1px solid var(--line);
  border-radius: 14px;
  background: var(--panel);
}

.chat-item.active {
  border-color: color-mix(in srgb, var(--brand-primary) 45%, var(--line));
  background: color-mix(in srgb, var(--brand-primary) 9%, var(--panel));
}

.chat-item-select {
  display: grid;
  gap: 2px;
  min-width: 0;
  flex: 1;
  padding: 10px;
  text-align: left;
  color: inherit;
}

.chat-item-select strong,
.chat-item-select small {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.chat-item-select strong {
  font-weight: 800;
}

.chat-item-select time {
  color: var(--muted);
  font-size: 0.7rem;
}

.chat-item-select small {
  color: var(--muted);
  font-size: 0.73rem;
}

.chat-item-actions {
  display: flex;
  align-items: center;
  padding-right: 4px;
}

.chat-icon {
  display: grid;
  place-items: center;
  flex: 0 0 34px;
  width: 34px;
  height: 34px;
  border-radius: 10px;
  color: var(--muted);
}

.chat-icon:hover,
.chat-icon:focus-visible {
  background: color-mix(in srgb, var(--brand-primary) 12%, transparent);
  color: var(--brand-primary);
}

.chat-main {
  position: relative;
  display: grid;
  grid-template-rows: auto minmax(0, 1fr) auto;
  min-width: 0;
  min-height: 0;
}

.chat-drop-overlay {
  position: absolute;
  inset: 0;
  z-index: 20;
  display: grid;
  place-items: center;
  padding: 24px;
  border: 2px dashed var(--brand-primary);
  border-radius: inherit;
  background: color-mix(in srgb, var(--panel) 92%, var(--brand-primary) 8%);
  backdrop-filter: blur(4px);
  pointer-events: none;
  text-align: center;
  animation: chat-drop-appear 0.15s ease-out;
}

.chat-drop-content {
  display: grid;
  justify-items: center;
  gap: 8px;
  max-width: 340px;
}

.chat-drop-icon {
  font-size: 48px;
  color: var(--brand-primary);
}

.chat-drop-title {
  margin: 0;
  font-size: 1.05rem;
  font-weight: 700;
  color: var(--text);
}

.chat-drop-hint {
  color: var(--muted);
  font-size: 0.8rem;
  line-height: 1.4;
}

@keyframes chat-drop-appear {
  from {
    opacity: 0;
    transform: scale(0.98);
  }

  to {
    opacity: 1;
    transform: scale(1);
  }
}

.chat-head {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 15px 18px;
  border-bottom: 1px solid var(--line);
  background: color-mix(in srgb, var(--panel) 68%, transparent);
}

.chat-head-copy {
  display: grid;
  min-width: 0;
  flex: 1;
}

.chat-head-copy strong,
.chat-head-copy small {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.chat-head-copy small {
  color: var(--muted);
  font-size: 0.75rem;
}

.chat-history-toggle {
  display: none;
}

.chat-messages {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 14px;
  min-height: 0;
  overflow-y: auto;
  padding: 20px;
  overscroll-behavior: contain;
}

.chat-empty {
  display: grid;
  justify-items: center;
  align-content: center;
  flex: 1;
  max-width: 500px;
  margin: auto;
  text-align: center;
}

.chat-empty-mark {
  display: grid;
  place-items: center;
  width: 62px;
  height: 62px;
  margin-bottom: 12px;
  border-radius: 20px;
  background: linear-gradient(135deg, var(--brand-primary), var(--assistant-gradient-end, var(--accent)));
  box-shadow: 0 16px 30px color-mix(in srgb, var(--brand-primary) 25%, transparent);
  color: var(--on-brand);
  font-size: 2.2rem;
}

.chat-empty h3 {
  margin: 0 0 5px;
}

.chat-empty p {
  margin: 0;
  color: var(--muted);
}

.chat-empty .chat-greeting {
  margin: 0 0 4px;
  color: var(--black);
  font-size: 1.2rem;
  font-weight: 900;
}

.chat-empty .chat-empty-question {
  color: var(--text);
  font-size: 0.94rem;
  font-weight: 700;
}

.chat-thinking {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  align-self: flex-start;
  padding: 10px 14px;
  border: 1px solid var(--line);
  border-radius: 14px;
  background: var(--bg-secondary);
  color: var(--text);
  font-size: 0.86rem;
}

.chat-thinking > .material-symbols-rounded {
  color: var(--brand-primary);
  font-size: 18px;
}

.chat-thinking-dots {
  display: inline-flex;
  align-items: center;
  gap: 3px;
}

.chat-thinking-dots i {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: var(--brand-primary);
  animation: chat-pulse 1.2s ease-in-out infinite;
}

.chat-thinking-dots i:nth-child(2) {
  animation-delay: 0.2s;
}

.chat-thinking-dots i:nth-child(3) {
  animation-delay: 0.4s;
}

.chat-footer {
  min-width: 0;
  display: grid;
  gap: 8px;
  padding: 12px 16px;
  border-top: 1px solid var(--line);
  background: color-mix(in srgb, var(--panel) 72%, transparent);
}

.chat-error {
  margin: 0;
  padding: 9px 12px;
  border: 1px solid color-mix(in srgb, var(--danger) 30%, var(--line));
  border-radius: 10px;
  background: color-mix(in srgb, var(--danger) 10%, var(--panel));
  color: var(--danger);
  font-size: 0.83rem;
  font-weight: 700;
}

.chat-attachment-warning {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 0;
  padding: 7px 11px;
  border: 1px solid color-mix(in srgb, var(--warning) 30%, transparent);
  border-radius: 10px;
  background: color-mix(in srgb, var(--warning) 10%, transparent);
  color: var(--text);
  font-size: 0.78rem;
  font-weight: 600;
  line-height: 1.35;
}

.chat-attachment-warning .material-symbols-rounded {
  flex: 0 0 auto;
  font-size: 17px;
  color: var(--warning);
}

.chat-files {
  display: flex;
  gap: 7px;
  overflow-x: auto;
}

.chat-file {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  max-width: 240px;
  padding: 2px 4px 2px 8px;
  border: 1px solid var(--line);
  border-radius: 9px;
  background: var(--bg-secondary);
  font-size: 0.75rem;
  white-space: nowrap;
}

.chat-file-name {
  overflow: hidden;
  text-overflow: ellipsis;
}

.chat-file .material-symbols-rounded {
  flex: 0 0 auto;
  font-size: 17px;
}

.chat-file .chat-icon {
  width: 26px;
  height: 26px;
  flex-basis: 26px;
}

.chat-file-preview {
  width: 28px;
  height: 28px;
  flex: 0 0 28px;
  border-radius: 5px;
  object-fit: cover;
}

.chat-compose-row {
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 6px;
  border: 1px solid var(--line);
  border-radius: 17px;
  background: var(--bg-secondary);
}

.chat-compose-row:focus-within {
  border-color: var(--brand-primary);
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--brand-primary) 10%, transparent);
}

.chat-compose-row textarea {
  min-width: 0;
  width: 100%;
  min-height: 48px;
  max-height: 150px;
  flex: 1;
  resize: vertical;
  padding: 9px 4px;
  border: 0;
  outline: 0;
  background: transparent;
  color: var(--text);
  font: inherit;
}

.chat-send {
  display: grid;
  place-items: center;
  flex: 0 0 38px;
  width: 38px;
  height: 38px;
  border-radius: 12px;
  background: var(--brand-primary);
  color: var(--on-brand);
}

.chat-send:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.chat-compose-hint {
  color: var(--muted);
  font-size: 0.7rem;
}

.assistant-panel-enter-active,
.assistant-panel-leave-active {
  transition: opacity 0.2s ease;
}

.assistant-panel-enter-from,
.assistant-panel-leave-to {
  opacity: 0;
}

.assistant-panel-enter-active .chat-shell,
.assistant-panel-leave-active .chat-shell {
  transition: transform 0.2s ease;
}

.assistant-panel-enter-from .chat-shell,
.assistant-panel-leave-to .chat-shell {
  transform: translateX(25px);
}

@keyframes chat-pulse {
  50% {
    opacity: 0.35;
  }
}

@media (width <= 800px) {
  .chat-layer {
    inset: var(--chat-viewport-top, 0) auto auto var(--chat-viewport-left, 0);
    width: var(--chat-viewport-width, 100%);
    height: var(--chat-viewport-height, 100%);
    max-width: calc(100% - var(--chat-viewport-left, 0px));
    max-height: calc(100% - var(--chat-viewport-top, 0px));
    overflow: clip;
  }

  .chat-shell {
    inset: var(--chat-gutter);
    width: auto;
    grid-template-columns: minmax(0, 1fr);
    overflow: clip;
    background: var(--panel);
    backdrop-filter: none;
  }

  .assistant-panel-enter-from .chat-shell,
  .assistant-panel-leave-to .chat-shell {
    transform: none;
  }

  .chat-history {
    position: absolute;
    z-index: 2;
    inset: 0 auto 0 0;
    width: min(310px, calc(100% - 32px));
    background: var(--bg-secondary);
    box-shadow: 12px 0 35px color-mix(in srgb, var(--shadow-color) 17%, transparent);
    transform: translateX(-110%);
    transition: transform 0.2s ease;
  }

  .chat-shell.show-history .chat-history {
    transform: translateX(0);
  }

  .chat-history-toggle,
  .chat-icon.chat-history-close {
    display: grid;
  }

  .chat-history-scrim {
    display: block;
    position: absolute;
    z-index: 1;
    inset: 0;
    width: 100%;
    background: color-mix(in srgb, var(--backdrop) 25%, transparent);
  }
}

@media (width <= 640px) {
  .chat-layer {
    --chat-gutter: 7px;
  }

  .chat-shell {
    border-radius: 18px;
  }

  .chat-head {
    padding: 12px;
  }

  .chat-messages {
    min-width: 0;
    padding: 13px;
  }

  .chat-footer {
    min-width: 0;
    padding: 9px;
  }
}

.ai-new-chat-form {
  display: grid;
  gap: 14px;
}

.ai-resource-loading {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--muted);
  font-size: 0.85rem;
  padding: 8px 0;
}

.ai-no-resources {
  color: var(--muted);
  font-size: 0.85rem;
  margin: 4px 0 0;
}

.ai-resource-search {
  margin: 6px 0 0;
}

.ai-resource-count {
  color: var(--muted);
  font-size: 0.75rem;
}

.ai-resource-list {
  display: grid;
  gap: 8px;
  max-height: 310px;
  overflow-y: auto;
  padding: 2px;
}

.ai-resource-option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
  padding: 12px 14px;
  text-align: left;
  color: var(--text);
}

.ai-resource-option.selected {
  border-color: var(--brand-primary);
  background: color-mix(in srgb, var(--brand-primary) 9%, var(--panel));
}

.ai-resource-option > .material-symbols-rounded {
  color: var(--brand-primary);
}

.ai-resource-copy {
  display: grid;
  min-width: 0;
  gap: 2px;
}

.ai-resource-copy strong {
  overflow-wrap: anywhere;
}

.ai-resource-copy small {
  color: var(--muted);
  font-size: 0.74rem;
  overflow-wrap: anywhere;
}

.ai-resource-pagination {
  margin-top: 4px;
}

.field-hint {
  display: block;
  margin-top: 4px;
  color: var(--muted);
  font-size: 0.75rem;
}

@media (prefers-reduced-motion: reduce) {
  .assistant-panel-enter-active,
  .assistant-panel-leave-active,
  .chat-history {
    transition: none;
  }

  .chat-thinking-dots i {
    animation: none;
  }
}
</style>
