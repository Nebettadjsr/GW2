<script setup lang="ts" generic="K extends string">
import { ariaSort, type MarketColumn, type SortDirection } from './marketTable'

/** The sortable header row both lists share; `testPrefix` keeps each page's `…sort-<key>` hooks. */
const props = defineProps<{
  columns: readonly MarketColumn<K>[]
  sortKey: K
  sortDirection: SortDirection
  testPrefix: string
}>()

defineEmits<{ sort: [key: K] }>()

// Literal hook names, so the smoke-script hook check can find them in the source.
function sortHook(key: K): string {
  return props.testPrefix === '' ? `sort-${key}` : `discovery-sort-${key}`
}
</script>

<template>
  <thead>
    <tr>
      <th
        v-for="column in columns"
        :key="column.key"
        :class="{ numeric: column.numeric, sorted: column.key === sortKey }"
        :aria-sort="ariaSort(column.key, sortKey, sortDirection)"
        scope="col"
      >
        <button type="button" :data-test="sortHook(column.key)" @click="$emit('sort', column.key)">
          <span class="column-label">
            {{ column.label }}
            <span v-if="column.note !== undefined" class="column-note">{{ column.note }}</span>
          </span>
          <span v-if="column.key === sortKey" class="sort-marker" aria-hidden="true">
            {{ sortDirection === 'asc' ? '▲' : '▼' }}
          </span>
        </button>
      </th>
    </tr>
  </thead>
</template>
