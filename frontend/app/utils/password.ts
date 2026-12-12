export const PASSWORD_MIN_LENGTH = 6
export const PASSWORD_MAX_LENGTH = 32

export function isValidPassword(value: string): boolean {
  return (
    value.length >= PASSWORD_MIN_LENGTH &&
    value.length <= PASSWORD_MAX_LENGTH &&
    /\p{L}/u.test(value) &&
    /[0-9]/.test(value)
  )
}
