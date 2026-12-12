import { isProxy, toRaw } from 'vue'

//copia datos reactivos sin conservar los proxies de vue
export function clonePlain<T>(value: T): T {
  return cloneValue(value, new WeakMap<object, unknown>())
}

function cloneValue<T>(value: T, seen: WeakMap<object, unknown>): T {
  if (value === null || typeof value !== 'object') {
    return value
  }

  let source: T = value
  if (isProxy(value)) {
    source = toRaw(value) as T
  }
  const sourceObject = source as object
  const existing = seen.get(sourceObject)
  if (existing !== undefined) {
    return existing as T
  }

  if (source instanceof Date) {
    return new Date(source.getTime()) as T
  }

  if (source instanceof Set) {
    const copy = new Set<unknown>()
    seen.set(sourceObject, copy)
    for (const item of source) {
      copy.add(cloneValue(item, seen))
    }
    return copy as T
  }

  if (source instanceof Map) {
    const copy = new Map<unknown, unknown>()
    seen.set(sourceObject, copy)
    for (const [key, item] of source) {
      copy.set(cloneValue(key, seen), cloneValue(item, seen))
    }
    return copy as T
  }

  if (Array.isArray(source)) {
    const copy: unknown[] = []
    seen.set(sourceObject, copy)
    for (const item of source) {
      copy.push(cloneValue(item, seen))
    }
    return copy as T
  }

  const copy: Record<string, unknown> = {}
  seen.set(sourceObject, copy)
  for (const [key, item] of Object.entries(sourceObject)) {
    copy[key] = cloneValue(item, seen)
  }
  return copy as T
}
