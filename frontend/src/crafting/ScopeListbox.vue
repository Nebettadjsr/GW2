<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, useId, watch } from 'vue'

/** One entry of the shared character/discipline selector. `parts` is set for a character discipline. */
export interface ScopeListboxOption {
  id: string
  label: string
  parts?: { discipline: string; rating: number; characterName: string; active: boolean }
}

/**
 * The shared character/discipline dropdown of Crafting Discovery and Crafting Profit (UI_SPEC 12):
 * an own list instead of a native select, so entries can line up as columns (discipline, level,
 * character name, "(active)") and an inactive discipline can be dimmed while staying selectable.
 * It only reports the chosen entry id; the owning screen keeps building the scope from it.
 */
const props = defineProps<{
  label: string
  testId: string
  options: readonly ScopeListboxOption[]
  selectedId: string | null
}>()

const emit = defineEmits<{ select: [scopeOptionId: string] }>()

const uid = useId()
const listId = `${uid}-list`
const labelId = `${uid}-label`
const valueId = `${uid}-value`
const open = ref(false)
const activeIndex = ref(0)
const root = ref<HTMLElement | null>(null)
const trigger = ref<HTMLButtonElement | null>(null)
const list = ref<HTMLElement | null>(null)
/** Pixels the popup is moved left so a wide list stays inside the viewport. */
const shiftX = ref(0)
let typed = ''
let typedAt = 0

const selected = computed(() => props.options.find((option) => option.id === props.selectedId) ?? null)

function optionDomId(index: number): string {
  return `${uid}-opt-${index}`
}

/** The accessible name spells out the state the dimming and "(active)" show visually. */
function accessibleName(option: ScopeListboxOption): string {
  const parts = option.parts
  if (parts === undefined) return option.label
  return `${parts.discipline} level ${parts.rating}, ${parts.characterName}, ${parts.active ? 'active' : 'inactive'}`
}

async function openList(): Promise<void> {
  if (props.options.length === 0) return
  const index = props.options.findIndex((option) => option.id === props.selectedId)
  activeIndex.value = index < 0 ? 0 : index
  shiftX.value = 0
  open.value = true
  await nextTick()
  list.value?.focus()
  // A fresh list starts at scroll position zero; bring the selected entry into view without selecting.
  scrollActiveIntoView()
  // The popup may be wider than its trigger; keep it anchored at the trigger but never off-screen.
  const rect = list.value?.getBoundingClientRect()
  if (rect !== undefined && rect.width > 0) {
    const overflow = rect.right - (window.innerWidth - 8)
    if (overflow > 0) shiftX.value = Math.min(overflow, Math.max(rect.left - 8, 0))
  }
}

function close(returnFocus: boolean): void {
  if (!open.value) return
  open.value = false
  if (returnFocus) void nextTick(() => trigger.value?.focus())
}

function choose(index: number): void {
  const option = props.options[index]
  if (option === undefined) return
  close(true)
  if (option.id !== props.selectedId) emit('select', option.id)
}

function move(index: number): void {
  activeIndex.value = Math.min(Math.max(index, 0), props.options.length - 1)
  void nextTick(scrollActiveIntoView)
}

function scrollActiveIntoView(): void {
  document.getElementById(optionDomId(activeIndex.value))?.scrollIntoView?.({ block: 'nearest' })
}

function onTriggerKey(event: KeyboardEvent): void {
  if (['ArrowDown', 'ArrowUp', 'Enter', ' '].includes(event.key)) {
    event.preventDefault()
    void openList()
  }
}

function onListKey(event: KeyboardEvent): void {
  switch (event.key) {
    case 'ArrowDown': event.preventDefault(); move(activeIndex.value + 1); return
    case 'ArrowUp': event.preventDefault(); move(activeIndex.value - 1); return
    case 'Home': event.preventDefault(); move(0); return
    case 'End': event.preventDefault(); move(props.options.length - 1); return
    case 'Enter': case ' ': event.preventDefault(); choose(activeIndex.value); return
    case 'Escape': event.preventDefault(); close(true); return
    case 'Tab': close(false); return
  }
  if (event.key.length === 1 && !event.ctrlKey && !event.metaKey && !event.altKey) {
    const now = Date.now()
    typed = now - typedAt > 700 ? event.key.toLowerCase() : typed + event.key.toLowerCase()
    typedAt = now
    const count = props.options.length
    // A repeated single letter cycles through the entries starting with it.
    const start = typed.length === 1 ? activeIndex.value + 1 : activeIndex.value
    for (let step = 0; step < count; step++) {
      const index = (start + step) % count
      if (props.options[index]!.label.toLowerCase().startsWith(typed)) { move(index); return }
    }
  }
}

function onDocumentPointer(event: Event): void {
  const target = event.target
  if (open.value && target instanceof Node && root.value !== null && !root.value.contains(target)) close(true)
}

watch(open, (isOpen) => {
  if (isOpen) document.addEventListener('mousedown', onDocumentPointer)
  else document.removeEventListener('mousedown', onDocumentPointer)
})
onBeforeUnmount(() => document.removeEventListener('mousedown', onDocumentPointer))
</script>

<template>
  <div ref="root" class="scope">
    <span :id="labelId">{{ label }}</span>
    <div class="scope-box">
      <button
        ref="trigger"
        type="button"
        class="scope-trigger"
        :data-test="testId"
        :data-value="selectedId ?? ''"
        aria-haspopup="listbox"
        :aria-expanded="open"
        :aria-controls="open ? listId : undefined"
        :aria-labelledby="`${labelId} ${valueId}`"
        :title="selected ? accessibleName(selected) : undefined"
        :disabled="options.length === 0"
        @click="open ? close(true) : openList()"
        @keydown="onTriggerKey"
      >
        <span :id="valueId" class="scope-value">
        <span v-if="selected?.parts" class="scope-row scope-row--trigger" :class="{ 'scope-row--inactive': !selected.parts.active }">
          <span>{{ selected.parts.discipline }}</span>
          <span class="scope-level">lvl {{ selected.parts.rating }}</span>
          <span :title="selected.parts.characterName">{{ selected.parts.characterName }}</span>
          <span class="scope-active">{{ selected.parts.active ? '(active)' : '' }}</span>
        </span>
        <span v-else class="scope-plain">{{ selected?.label ?? '' }}</span>
        </span>
        <span class="scope-caret" aria-hidden="true">▾</span>
      </button>
      <ul
        v-if="open"
        :id="listId"
        ref="list"
        class="scope-list"
        role="listbox"
        tabindex="-1"
        :aria-labelledby="labelId"
        :aria-activedescendant="optionDomId(activeIndex)"
        :data-test="`${testId}-list`"
        :style="shiftX > 0 ? { transform: `translateX(-${shiftX}px)` } : undefined"
        @keydown="onListKey"
      >
        <li
          v-for="(option, index) in options"
          :id="optionDomId(index)"
          :key="option.id"
          role="option"
          class="scope-option"
          :class="{
            'scope-option--active': index === activeIndex,
            'scope-option--inactive': option.parts !== undefined && !option.parts.active
          }"
          :aria-selected="option.id === selectedId"
          :aria-label="accessibleName(option)"
          :data-scope-option-id="option.id"
          @click="choose(index)"
          @mousemove="activeIndex = index"
        >
          <span v-if="option.parts" class="scope-row">
            <span>{{ option.parts.discipline }}</span>
            <span class="scope-level">lvl {{ option.parts.rating }}</span>
            <span :title="option.parts.characterName">{{ option.parts.characterName }}</span>
            <span class="scope-active">{{ option.parts.active ? '(active)' : '' }}</span>
          </span>
          <span v-else class="scope-plain">{{ option.label }}</span>
        </li>
      </ul>
    </div>
  </div>
</template>

<style scoped>
.scope { display: flex; flex-direction: column; gap: var(--space-1); min-width: 0; }
.scope-box { position: relative; width: 22rem; max-width: 100%; }
.scope-trigger {
  display: flex; align-items: center; justify-content: space-between; gap: var(--space-2);
  width: 100%; box-sizing: border-box; text-align: left;
}
.scope-list {
  position: absolute; z-index: 20; left: 0; top: 100%; box-sizing: border-box;
  /* Wider than a narrow trigger so character names stay readable; anchored at its left edge. */
  width: max(100%, 31rem); max-width: calc(100vw - 1rem);
  max-height: 20rem; overflow-y: auto; margin: 2px 0 0; padding: var(--space-1);
  list-style: none; background: var(--color-surface, var(--color-bg, #111));
  border: 1px solid var(--color-border); border-radius: 6px;
}
.scope-option { padding: var(--space-1) var(--space-2); border-radius: 4px; cursor: pointer; }
.scope-option--active { background: var(--color-border); }
.scope-option[aria-selected='true'] { font-weight: 600; }
/* Dimmed like in the game, but still readable and selectable. */
.scope-option--inactive, .scope-row--inactive { opacity: 0.6; }
.scope-row {
  display: grid; grid-template-columns: 7.5rem 4.5rem minmax(9rem, 1fr) 4.5rem; gap: var(--space-2);
  align-items: baseline; flex: 1 1 auto; min-width: 0;
}
.scope-row--trigger { grid-template-columns: 5.5rem 3rem minmax(3.5rem, 1fr) auto; gap: var(--space-1); }
.scope-value { flex: 1 1 auto; min-width: 0; display: flex; }
.scope-row > span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.scope-level { text-align: right; font-variant-numeric: tabular-nums; }
.scope-active { color: var(--color-muted); font-size: var(--text-sm); }
.scope-plain { flex: 1 1 auto; }
</style>
