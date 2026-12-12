import { watch } from 'vue'

/** The longest an automatic read waits for a tracked task; a task still running then no longer holds it back. */
export const IDLE_WAIT_BOUND_MS = 300_000

/**
 * Resolves once the operation tracks no unfinished task, at once when it already is idle, and after
 * `boundMs` at the latest. Used so that a screen does not start a refresh next to a task that the
 * shell already follows, which would only post a second request.
 */
export function waitUntilIdle(operation: { readonly isBusy: boolean }, boundMs = IDLE_WAIT_BOUND_MS): Promise<void> {
  if (!operation.isBusy) return Promise.resolve()
  return new Promise<void>((resolve) => {
    let stop = (): void => {}
    const timer = setTimeout(() => finish(), boundMs)
    function finish(): void {
      stop()
      clearTimeout(timer)
      resolve()
    }
    stop = watch(() => operation.isBusy, (busy) => { if (!busy) finish() })
  })
}
