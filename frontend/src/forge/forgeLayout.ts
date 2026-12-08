import type { ForgeRecipeRow } from '@/api/types'

/** Compact detail: by detailLayout, falling back to the Materials category for older cached responses. */
export function isCompactDetail(row: Pick<ForgeRecipeRow, 'detailLayout' | 'category'>): boolean {
  return row.detailLayout === undefined
    ? row.category === 'MATERIALS'
    : row.detailLayout === 'COMPACT' || row.detailLayout === 'COMPACT_WITH_STEP'
}
