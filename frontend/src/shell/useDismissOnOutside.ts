import { onBeforeUnmount, watch, type Ref } from 'vue'

/**
 * While `open` is true, closes an info panel on Escape and on a pointer press outside `root`
 * (UI_SPEC section 11 "Popups"). A press inside `root` never closes it. `onClose` receives whether
 * focus should return to the trigger (Escape) or stay where the user clicked (outside press).
 */
export function useDismissOnOutside(
  open: Ref<boolean>,
  root: Ref<HTMLElement | null>,
  onClose: (reason: 'escape' | 'outside') => void
): void {
  function onKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape') onClose('escape')
  }
  function onPointerDown(event: Event): void {
    const target = event.target
    if (target instanceof Node && root.value?.contains(target)) return
    onClose('outside')
  }
  function stop(): void {
    document.removeEventListener('keydown', onKeydown)
    document.removeEventListener('pointerdown', onPointerDown, true)
  }
  watch(
    open,
    (isOpen) => {
      stop()
      if (!isOpen) return
      document.addEventListener('keydown', onKeydown)
      document.addEventListener('pointerdown', onPointerDown, true)
    },
    { immediate: true }
  )
  onBeforeUnmount(stop)
}
