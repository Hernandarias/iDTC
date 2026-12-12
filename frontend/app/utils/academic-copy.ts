export function academicCopyName(sourceName: string, format: (name: string) => string): string {
  let generated = format(sourceName)
  const characters = Array.from(sourceName)
  while (generated.length > 200 && characters.length) {
    characters.pop()
    generated = format(characters.join(''))
  }
  return generated.slice(0, 200)
}
