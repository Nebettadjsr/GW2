import { ref } from 'vue'
import { registerDeletionCleanup } from '@/api/accountSession'
import { feedbackApi, ownerFeedbackApi } from './feedbackApi'

/** Number of tickets with a new operator answer; fetched on demand only, never by a timer. */
export const feedbackUnread = ref(0)

/** Set by the account screen while the owner layout shows: the header then counts the operator's unread tickets. */
export const ownerFeedback = ref(false)

export async function refreshUnread(): Promise<void> {
  try {
    feedbackUnread.value = (await (ownerFeedback.value ? ownerFeedbackApi : feedbackApi).unread()).count
  } catch {
    // The overlay is a convenience: a failed read leaves the last known count.
  }
}

registerDeletionCleanup(() => { feedbackUnread.value = 0; ownerFeedback.value = false })
