<script setup lang="ts">
import type { ForgeAcquisition } from '@/api/types'
import { computed } from 'vue'
import ForgeAcquisitionIcon from './ForgeAcquisitionIcon.vue'
import { costVendor, originText, vendorEntries } from './forgeVendors'

// Display only: how an ingredient without a recipe is obtained, laid out like the wiki's acquisition cell.
const props = defineProps<{ entries: ForgeAcquisition[]; wikiUrl?: string | null }>()
const vendors = computed(() => vendorEntries(props.entries))
const costEntry = computed(() => costVendor(vendors.value))
// Several vendors share one line at the position of the first.
const shown = computed(() => props.entries.filter(entry => entry.kind !== 'VENDOR' || entry === vendors.value[0]))
</script>

<template>
  <ul class="acquisition-list" data-test="forge-acquisition">
    <li v-for="(entry, index) in shown" :key="index" class="acquisition-entry" :data-kind="entry.kind">
      <template v-if="entry.kind === 'ACHIEVEMENT'">
        <div v-if="entry.category" class="acquisition-line">
          <ForgeAcquisitionIcon :src="entry.category.icon" />
          <a :href="entry.category.link" target="_blank" rel="noopener noreferrer">{{ entry.category.name }}</a>
          <span>:</span>
          <a :href="entry.link" target="_blank" rel="noopener noreferrer">{{ entry.name }}</a>
        </div>
        <div v-else class="acquisition-line"><a :href="entry.link" target="_blank" rel="noopener noreferrer">{{ entry.name }}</a></div>
        <div v-if="entry.requirements.length" class="acquisition-line acquisition-requires">
          <span>Requires</span>
          <span v-for="(req, i) in entry.requirements" :key="i" class="acquisition-part">
            <ForgeAcquisitionIcon :src="req.icon" />
            <span class="numeric">{{ req.count.toLocaleString() }}</span>
            <a :href="req.link" target="_blank" rel="noopener noreferrer">{{ req.name }}</a>
          </span>
        </div>
        <div v-if="entry.prerequisite" class="acquisition-line">
          <span>Unlocked after completing</span>
          <ForgeAcquisitionIcon :src="entry.prerequisite.icon" />
          <a :href="entry.prerequisite.link" target="_blank" rel="noopener noreferrer">{{ entry.prerequisite.name }}</a>
        </div>
      </template>
      <div v-else-if="entry.kind === 'VENDOR'" class="acquisition-line">
        <a v-if="vendors.length > 1 && wikiUrl" :href="wikiUrl" target="_blank" rel="noopener noreferrer">Various vendors</a>
        <span v-else-if="vendors.length > 1">Various vendors</span>
        <a v-else :href="entry.link" target="_blank" rel="noopener noreferrer">{{ entry.name }}</a>
        <span v-for="(cost, i) in costEntry?.cost ?? []" :key="i" class="acquisition-part">
          <ForgeAcquisitionIcon :src="cost.icon" />
          <span class="numeric">{{ cost.count.toLocaleString() }}</span>
          <a :href="cost.link" target="_blank" rel="noopener noreferrer">{{ cost.name }}</a>
        </span>
      </div>
      <div v-else-if="entry.kind === 'CRAFTING'" class="acquisition-line">
        <ForgeAcquisitionIcon v-for="(discipline, i) in entry.disciplines" :key="i" :src="discipline.icon" />
        <span v-if="entry.level !== null" class="numeric">{{ entry.level }} crafting</span>
      </div>
      <div v-else-if="originText(entry)" class="acquisition-line">
        <a :href="entry.link" target="_blank" rel="noopener noreferrer" :class="{ 'acquisition-discontinued': originText(entry)?.muted }" :title="originText(entry)?.title" data-test="forge-acquisition-origin">{{ originText(entry)?.text }}</a>
      </div>
      <div v-else class="acquisition-line">
        <span>?</span>
        <a :href="entry.link" target="_blank" rel="noopener noreferrer">{{ entry.name }}</a>
      </div>
    </li>
  </ul>
</template>

<style scoped>
.acquisition-list { display: grid; gap: var(--space-2); list-style: none; padding: 0; margin: 0; }
.acquisition-line { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-1); line-height: 1.35; min-width: 0; }
.acquisition-discontinued { color: var(--color-muted); }
.acquisition-part { display: inline-flex; align-items: center; gap: var(--space-1); }
</style>
