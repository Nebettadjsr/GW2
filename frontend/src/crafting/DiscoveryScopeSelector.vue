<script setup lang="ts">
import { computed } from 'vue'
import ScopeListbox from './ScopeListbox.vue'
import type { DiscoveryScopeOption } from './discoveryScopeOptions'

const props = defineProps<{
  options: readonly DiscoveryScopeOption[]
  selectedId: string | null
}>()

const emit = defineEmits<{ select: [scopeOptionId: string] }>()

const entries = computed(() => props.options.map((option) => ({ id: option.id, label: option.label, parts: option.parts })))
</script>

<template>
  <ScopeListbox
    label="Character / discipline"
    test-id="discovery-scope-selector"
    :options="entries"
    :selected-id="selectedId"
    @select="emit('select', $event)"
  />
</template>
