<script setup lang="ts">
import { computed } from 'vue'
import ScopeListbox from './ScopeListbox.vue'
import type { ScopeOption } from './scopeOptions'

/**
 * Crafting Profit's sole calculation-scope control (DOMAIN_SPEC 2.2.1). Its entries come from the
 * backend selector route; this component neither builds nor filters them.
 *
 * It stays usable while a calculation is in flight: a backend calculation can take seconds, and
 * locking the selection for its duration would both strand the user and make the screen's
 * superseded-response handling unreachable. Only a selector that has no entries yet is disabled.
 */
const props = defineProps<{
  options: readonly ScopeOption[]
  selectedId: string | null
}>()

const emit = defineEmits<{ select: [scopeOptionId: string] }>()

const entries = computed(() => props.options.map((option) => ({ id: option.id, label: option.label, parts: option.parts })))
</script>

<template>
  <ScopeListbox
    label="Discipline"
    test-id="scope-selector"
    :options="entries"
    :selected-id="selectedId"
    @select="emit('select', $event)"
  />
</template>
