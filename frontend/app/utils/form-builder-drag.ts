import type { InjectionKey, Ref } from 'vue'

import type { FormNodeType } from '~/types/forms'

export type FormBuilderDragItem =
  | {
      kind: 'property'
      propertyIri: string

      applicableClassIris?: string[]
    }
  | {
      kind: 'structure'
      nodeType: Extract<FormNodeType, 'TAB' | 'SECTION' | 'GROUP'>
    }
  | {
      kind: 'node'
      nodeKey: string
      nodeType: FormNodeType
    }

export const FORM_BUILDER_DRAG_START = 'idtc:form-builder-drag-start'
export const FORM_BUILDER_DRAG_END = 'idtc:form-builder-drag-end'

export const FormBuilderDragContext: InjectionKey<Ref<FormBuilderDragItem | null>> =
  Symbol('FormBuilderDragContext')

export function announceFormBuilderDragStart(item: FormBuilderDragItem): void {
  if (typeof window === 'undefined') {
    return
  }
  window.dispatchEvent(
    new CustomEvent<FormBuilderDragItem>(FORM_BUILDER_DRAG_START, {
      detail: item,
    }),
  )
}

export function announceFormBuilderDragEnd(): void {
  if (typeof window === 'undefined') {
    return
  }
  window.dispatchEvent(new Event(FORM_BUILDER_DRAG_END))
}

export function dragItemFromTransfer(transfer: DataTransfer | null): FormBuilderDragItem | null {
  if (!transfer) {
    return null
  }
  const propertyIri = transfer.getData('text/form-property-iri')
  if (propertyIri) {
    const serializedClasses = transfer.getData('text/form-property-classes')
    let applicableClassIris: string[] | undefined
    if (serializedClasses) {
      try {
        const parsed = JSON.parse(serializedClasses)
        if (Array.isArray(parsed)) {
          applicableClassIris = parsed.filter((item): item is string => typeof item === 'string')
        }
      } catch {
        //la IRI permite validar aunque el navegador haya quitado los metadatos del arrastre;
      }
    }
    return { kind: 'property', propertyIri, applicableClassIris }
  }

  const nodeType = transfer.getData('text/form-node-type') as Extract<
    FormNodeType,
    'TAB' | 'SECTION' | 'GROUP'
  >
  if (nodeType === 'TAB' || nodeType === 'SECTION' || nodeType === 'GROUP') {
    return { kind: 'structure', nodeType }
  }

  const nodeKey = transfer.getData('text/form-node-key')
  if (!nodeKey) {
    return null
  }
  const types = transfer.types
  const type = (['TAB', 'SECTION', 'GROUP', 'PROPERTY', 'RELATION'] as const).find((candidate) =>
    types.includes(`application/x-idtc-${candidate.toLocaleLowerCase()}`),
  )
  if (type) {
    return { kind: 'node', nodeKey, nodeType: type }
  }
  return null
}

export function isContainerDragTarget(type: FormNodeType): boolean {
  return ['TAB', 'SECTION', 'GROUP', 'RELATION'].includes(type)
}

export function isSameOrDescendantOfDraggedNode(
  target: HTMLElement | null,
  item: FormBuilderDragItem | null,
): boolean {
  if (!target || item?.kind !== 'node' || typeof document === 'undefined') {
    return false
  }
  const source = [...document.querySelectorAll<HTMLElement>('[data-form-node-key]')].find(
    (element) => element.dataset.formNodeKey === item.nodeKey,
  )
  return Boolean(source?.contains(target))
}
