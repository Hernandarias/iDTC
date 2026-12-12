import type { ComputedRef, InjectionKey, Ref } from 'vue'

import type { AssistantAcademicContext } from '~/types/ai'

type AssistantContext = Omit<AssistantAcademicContext, 'locale'> | undefined

interface TeacherAssistantRegistration {
  academicContext: Readonly<Ref<AssistantContext>> | ComputedRef<AssistantContext>
  beforeQuery?: () => Promise<boolean>
}

export interface AssistantLaunchRequest {
  id: number
  developmentId: string
  message: string
  displayMessage?: string
}

interface TeacherAssistantController {
  launchRequest: Readonly<Ref<AssistantLaunchRequest | null>>
  startDevelopmentChat: (developmentId: string, message: string, displayMessage?: string) => void
  registration: Readonly<Ref<TeacherAssistantRegistration | null>>
  register: (registration: TeacherAssistantRegistration) => void
}

const teacherAssistantKey: InjectionKey<TeacherAssistantController> = Symbol('teacher-assistant')

export function provideTeacherAssistant(): TeacherAssistantController {
  const registration = shallowRef<TeacherAssistantRegistration | null>(null)
  const launchRequest = shallowRef<AssistantLaunchRequest | null>(null)
  let requestId = 0
  function startDevelopmentChat(developmentId: string, message: string, displayMessage?: string): void {
    launchRequest.value = { id: ++requestId, developmentId, message, displayMessage }
  }

  function register(nextRegistration: TeacherAssistantRegistration): void {
    registration.value = nextRegistration
    onScopeDispose(() => {
      if (registration.value === nextRegistration) {
        registration.value = null
      }
    })
  }

  const controller: TeacherAssistantController = {
    registration,
    register,
    launchRequest,
    startDevelopmentChat,
  }
  provide(teacherAssistantKey, controller)
  return controller
}

export function useTeacherAssistant(): TeacherAssistantController {
  const controller = inject(teacherAssistantKey)
  if (!controller) {
    throw new Error('La asistencia docente requiere el layout teacher')
  }
  return controller
}
