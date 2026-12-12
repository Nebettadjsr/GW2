export type FeedbackKind = 'BUG' | 'WRONG_ITEM_DATA' | 'IDEA' | 'OTHER'
export type FeedbackDeletedBy = 'USER' | 'OPERATOR' | 'ACCOUNT_DELETED'

export const KIND_LABELS: Record<FeedbackKind, string> = {
  BUG: 'Bug',
  WRONG_ITEM_DATA: 'Wrong item data',
  IDEA: 'Idea / wish',
  OTHER: 'Other'
}

export const KINDS = Object.keys(KIND_LABELS) as FeedbackKind[]

export const DELETED_BY_LABELS: Record<FeedbackDeletedBy, string> = {
  USER: 'Deleted by you',
  OPERATOR: 'Deleted by the operator',
  ACCOUNT_DELETED: 'Deleted (account data removed)'
}

/** The operator's wording of who deleted a ticket. */
export const OPERATOR_DELETED_BY_LABELS: Record<FeedbackDeletedBy, string> = {
  USER: 'Deleted by user',
  OPERATOR: 'Deleted by you',
  ACCOUNT_DELETED: 'Deleted (account data removed)'
}

export function operatorDeletedByLabel(deletedBy: string | null): string {
  return OPERATOR_DELETED_BY_LABELS[deletedBy as FeedbackDeletedBy] ?? 'Deleted'
}

export function kindLabel(kind: string): string {
  return KIND_LABELS[kind as FeedbackKind] ?? kind
}

export function deletedByLabel(deletedBy: string | null): string {
  return DELETED_BY_LABELS[deletedBy as FeedbackDeletedBy] ?? 'Deleted'
}

export function statusLabel(status: string): string {
  return status === 'OPEN' ? 'Open' : 'Closed'
}
