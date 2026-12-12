import { ref } from 'vue'
import { registerDeletionCleanup } from '@/api/accountSession'
import { feedbackApi } from './feedbackApi'

/** Number of tickets with a new operator answer; fetched on demand only, never by a timer. */
export const feedbackUnread = ref(0)

export async function refreshUnread(): Promise<void> {
  try {
    feedbackUnread.value = (await feedbackApi.unread()).count
  } catch {
    // The overlay is a convenience: a failed read leaves the last known count.
  }
}

registerDeletionCleanup(() => { feedbackUnread.value = 0 })
