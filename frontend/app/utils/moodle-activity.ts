export function moodleActivityReference(id: string): string {
  const moduleId = id.match(/^activities\/[a-z]+_(\d+)$/)?.[1]
  if (moduleId) {
    return ` · Moodle #${moduleId}`
  }
  return ''
}
