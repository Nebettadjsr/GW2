import { deleteNoContent, getBlob, getJson, postForm, postJson } from '@/api/http'
import type { FeedbackKind } from './feedbackLabels'

export interface FeedbackImage { id: string; width: number; height: number }

export interface FeedbackMessage {
  id: string
  author: 'USER' | 'OPERATOR' | 'SYSTEM'
  text: string
  systemEvent: string | null
  createdAt: string
  images: FeedbackImage[]
}

/** A list entry; a tombstone (status DELETED) carries no kind or title. */
export interface FeedbackSummary {
  id: string
  number: number
  status: 'OPEN' | 'CLOSED' | 'DELETED'
  deletedBy: string | null
  lastMessageAt: string
  kind?: FeedbackKind
  title?: string
  replyInGame?: boolean
  unread?: boolean
}

export interface FeedbackDetail extends FeedbackSummary {
  createdAt?: string
  messages?: FeedbackMessage[]
}

export interface NewTicket {
  kind: FeedbackKind
  title: string
  text: string
  replyInGame: boolean
  consent: boolean
  clientInfo: string
}

const BASE = '/account/feedback'

export const feedbackApi = {
  list: () => getJson<FeedbackSummary[]>(`${BASE}/tickets`),
  read: (id: string) => getJson<FeedbackDetail>(`${BASE}/tickets/${id}`),
  create: (ticket: NewTicket) => postJson<FeedbackDetail>(`${BASE}/tickets`, ticket),
  reply: (id: string, text: string) => postJson<FeedbackMessage>(`${BASE}/tickets/${id}/messages`, { text }),
  attach: (ticketId: string, messageId: string, file: Blob) => {
    const form = new FormData()
    form.append('image', file)
    return postForm<{ id: string }>(`${BASE}/tickets/${ticketId}/messages/${messageId}/images`, form)
  },
  image: (id: string, signal?: AbortSignal) => getBlob(`${BASE}/images/${id}`, signal),
  remove: (id: string) => deleteNoContent(`${BASE}/tickets/${id}`),
  unread: () => getJson<{ count: number }>(`${BASE}/unread`)
}
