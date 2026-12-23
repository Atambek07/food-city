/** `?next=` после входа: только свой путь (`/x`, не `//x` и не `/\x`) и не сама страница входа. */
export function safeNext(next: string | null): string | null {
  return next && /^\/(?![/\\])/.test(next) && !next.startsWith('/staff/login') ? next : null
}
