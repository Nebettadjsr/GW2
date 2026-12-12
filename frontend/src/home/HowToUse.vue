<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'
import { destinationOf, type DestinationId } from '../shell/destinations'
import './guide.css'
import HowToShot from './HowToShot.vue'

/*
 * Chapters follow the player's problems in
 * the order of docs/PLAYER_AND_PAGE_PURPOSE.md; the layout reuses the beginner guide's chapter
 * pattern so both tabs read and work alike.
 */
const emit = defineEmits<{ navigate: [id: DestinationId] }>()

const CHAPTERS = [
  { id: 'gold', label: 'I need gold now' },
  { id: 'storage', label: 'My storage is full' },
  { id: 'protect', label: 'Exclude what I’m saving' }
] as const
type ChapterId = typeof CHAPTERS[number]['id']
const selected = ref<ChapterId>('gold')
const currentIndex = computed(() => CHAPTERS.findIndex(chapter => chapter.id === selected.value))
const readingRegion = ref<HTMLElement>()

async function advance(): Promise<void> {
  selected.value = CHAPTERS[(currentIndex.value + 1) % CHAPTERS.length]!.id
  await nextTick()
  readingRegion.value?.focus({ preventScroll: true })
  readingRegion.value?.scrollIntoView({ block: 'start' })
}

function hrefOf(id: DestinationId): string {
  return `/${destinationOf(id).path}`
}

function open(event: MouseEvent, id: DestinationId): void {
  if (event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return
  event.preventDefault()
  emit('navigate', id)
}
</script>

<template>
  <section class="howto" aria-labelledby="howto-heading" data-test="howto">
    <header class="howto__intro">
      <h2 id="howto-heading">Pick your problem</h2>
    </header>

    <nav class="howto__chapters" aria-label="How-to chapters">
      <button v-for="(chapter, index) in CHAPTERS" :key="chapter.id" type="button"
        :aria-pressed="selected === chapter.id" :aria-controls="'howto-' + chapter.id"
        @click="selected = chapter.id">
        <span class="howto__chapter-number" aria-hidden="true">0{{ index + 1 }}</span>
        <strong>{{ chapter.label }}</strong>
      </button>
    </nav>
    <label class="howto__picker">Choose a chapter
      <select v-model="selected">
        <option v-for="(chapter, index) in CHAPTERS" :key="chapter.id" :value="chapter.id">{{ index + 1 }}. {{ chapter.label }}</option>
      </select>
    </label>

    <div ref="readingRegion" class="howto__reading" role="region"
      :aria-labelledby="'howto-' + selected + '-title'" tabindex="-1">

      <article v-show="selected === 'gold'" id="howto-gold" class="howto__article" aria-labelledby="howto-gold-title">
        <header class="howto__article-heading howto__article-heading--go">
          <h3 id="howto-gold-title">Buy, craft, sell: how to read Crafting Profit</h3>
          <a class="howto__go" :href="hrefOf('crafting')" @click="open($event, 'crafting')">Open Crafting Profit <span aria-hidden="true">→</span></a>
        </header>
                <div class="howto-calc" data-test="howto-calculation">
          <span class="howto-calc__tag">Example in the app</span>
          <div class="howto-calc__row">
            <div class="howto-calc__frame">
              <HowToShot name="profit-calculation">
                <span class="howto-calc__mark howto-calc__mark--1"></span>
                <span class="howto-calc__mark howto-calc__mark--2"></span>
                <span class="howto-calc__mark howto-calc__mark--3"></span>
              </HowToShot>
            </div>
            <div class="howto-calc__steps">
              <section class="howto-calc__step howto-calc__step--1">
                <h4>What you get</h4>
                <p>The gold you see on the TP when you sell these 4 Rods.</p>
              </section>
              <section class="howto-calc__step howto-calc__step--2">
                <h4>What you put in</h4>
                <p>What the materials in these Rods are worth: your own ones and the ones you buy.</p>
              </section>
              <section class="howto-calc__step howto-calc__step--3">
                <h4>What you gain</h4>
                <p>The profit that is left after the 15% TP fees.</p>
              </section>
            </div>
          </div>
        </div>
        <div class="howto-calc howto-calc--list" data-test="howto-list">
          <span class="howto-calc__tag">Example in the app · sorted by Profit</span>
          <div class="howto-calc__row">
            <div class="howto-calc__frame">
              <HowToShot name="profit-list">
                <span class="howto-calc__mark howto-calc__mark--profit-col"></span>
              </HowToShot>
            </div>
            <div class="howto-calc__tips">
              <h4>Sort by what matters to you</h4>
              <dl>
                <dt>Sell value</dt><dd>turns the most stock into gold</dd>
                <dt>Profit</dt><dd>the biggest gain in total</dd>
                <dt>ROI</dt><dd>the best gain per gold spent (Return On Investment)</dd>
              </dl>
            </div>
          </div>
        </div>
      </article>

      <article v-show="selected === 'storage'" id="howto-storage" class="howto__article" aria-labelledby="howto-storage-title">
        <header class="howto__article-heading howto__article-heading--go">
          <h3 id="howto-storage-title">Junk or gold? Find out what a full stack can become</h3>
          <a class="howto__go" :href="hrefOf('materials')" @click="open($event, 'materials')">Open Materials <span aria-hidden="true">→</span></a>
          <p>3,000 Bloodstone Dust and no idea what for? Let Crafting Profit look for recipes that use what you already own.</p>
        </header>
        <div class="howto__overview howto__overview--shot">
          <div>
            <ol class="howto__steps">
              <li><strong>Right-click the stack in Materials or Bank.</strong></li>
              <li><strong>Choose “Open Crafting Profit”.</strong></li>
              <li><strong>Keep “Use own materials” on, “Allow buying” off.</strong></li>
            </ol>
            <ul class="howto__notes">
              <li>The search is filled with your material, so only recipes using it are listed.</li>
              <li>Nothing profitable? Selling the material may simply be the best answer.</li>
            </ul>
          </div>
          <HowToShot name="materials-menu" />
        </div>
        <HowToShot name="profit-own-materials" />
      </article>

      <article v-show="selected === 'protect'" id="howto-protect" class="howto__article" aria-labelledby="howto-protect-title">
        <header class="howto__article-heading howto__article-heading--go">
          <h3 id="howto-protect-title">Exclude items I’m saving with “Set aside”</h3>
          <a class="howto__go" :href="hrefOf('materials')" @click="open($event, 'materials')">Open Materials <span aria-hidden="true">→</span></a>
          <p>Your legendary needs 250 Globs of Ectoplasm? Set them aside, and Crafting Profit leaves them alone.</p>
        </header>
        <div class="howto__overview howto__overview--shot">
          <div>
            <ol class="howto__steps">
              <li><strong>Click an item in Bank, Materials or a character’s inventory.</strong></li>
              <li><strong>Right-click → “Set aside…” to set aside only part, e.g. 250.</strong></li>
              <li><strong>In Crafting Profit, tick “Exclude set-aside items”.</strong></li>
            </ol>
            <ul class="howto__notes">
              <li>A blue frame marks full set-aside stacks.</li>
              <li>A yellow frame marks partially set-aside stacks.</li>
              <li>Changes save at once. Everything above the set-aside quantity can still be used.</li>
              <li>With “Allow buying” on, the calculation buys a replacement instead.</li>
            </ul>
          </div>
          <figure class="howto__captioned">
            <figcaption>In Profit calculation</figcaption>
            <HowToShot name="profit-exclude-hover" />
          </figure>
        </div>
        <HowToShot name="materials-set-aside" />
      </article>

    </div>
    <footer class="howto__next"><span>{{ currentIndex + 1 }} of {{ CHAPTERS.length }}</span><button type="button" @click="advance"><template v-if="currentIndex < CHAPTERS.length - 1">Next: {{ CHAPTERS[currentIndex + 1]!.label }} <span aria-hidden="true">→</span></template><template v-else>Back to the first chapter <span aria-hidden="true">↑</span></template></button></footer>
  </section>
</template>

<style scoped>
.howto__overview { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: var(--space-6); align-items: start; }
.howto__steps { display: grid; gap: var(--space-2); margin-block: 0 var(--space-5); padding-left: var(--space-6); border-left: 3px solid var(--color-highlight); font-size: var(--text-lg); line-height: 1.5; }
.howto__steps li { padding-left: var(--space-1); }
.howto__steps li::marker { color: var(--color-highlight); font-weight: 600; }
.howto__notes { display: grid; gap: var(--space-2); margin: 0; padding-left: var(--space-5); line-height: 1.7; }
.howto__go { align-self: start; padding: var(--space-3) var(--space-4); border: 1px solid var(--color-highlight); border-radius: var(--radius-control); color: var(--color-text); font-weight: 600; text-decoration: none; white-space: nowrap; }
.howto__go:hover, .howto__go:focus-visible { background: var(--color-raised); }
.howto__article-heading--go { display: grid; grid-template-columns: 1fr auto; column-gap: var(--space-4); align-items: center; }
.howto__article-heading--go > p { grid-column: 1 / -1; }
.howto__overview--shot { grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); }
.howto__overview--shot .howto-shot { margin-top: 0; }
.howto__notes--below-shot { margin-top: var(--space-6); }
.howto__captioned { margin: 0; }
.howto__captioned figcaption { color: var(--color-muted); font-size: var(--text-sm); margin-bottom: var(--space-2); }
.howto__captioned .howto-shot { margin-top: 0; }
.howto__compare { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-4); align-items: start; margin-top: var(--space-5); }
.howto__compare h4 { margin: 0; }
.howto__pair { display: grid; grid-template-columns: minmax(0, 2fr) minmax(0, 3fr); gap: var(--space-5); align-items: start; }
@media (max-width: 48rem) {
  .howto__overview, .howto__pair, .howto__compare, .howto__article-heading--go { grid-template-columns: minmax(0, 1fr); }
  .howto__article-heading--go .howto__go { justify-self: start; }
}

/* Chapter 01 (owner, 2026-12-12): a marked example screenshot (60 %) with a short note beside each marked part (40 %). */
.howto-calc { margin-top: var(--space-5); }
.howto-calc__tag { display: block; margin-bottom: var(--space-4); color: var(--color-muted); font-size: var(--text-sm); text-transform: uppercase; letter-spacing: 0.08em; }
.howto-calc__row { display: grid; grid-template-columns: minmax(0, 3fr) minmax(0, 2fr); gap: var(--space-6, 2rem); }
.howto-calc__frame { margin: 0 0 0 12px; }
/* The picture sits in a soft highlight ring with a shadow, so it reads as an example, not as the page itself. */
.howto-calc__frame :deep(.howto-shot) { margin: 0; border-radius: var(--radius-control);
  box-shadow: 0 0 0 12px color-mix(in srgb, var(--color-highlight) 10%, transparent), 0 10px 30px rgb(0 0 0 / 45%); }
.howto-calc__mark { position: absolute; left: 1.5%; right: 1.5%; border: 2px solid var(--color-highlight); border-radius: 6px; pointer-events: none; }
.howto-calc__mark--1 { top: 35.5%; height: 22.5%; }
.howto-calc__mark--2 { top: 60%; height: 21%; }
.howto-calc__mark--3 { top: 81.5%; height: 13%; }
/* Each note sits at the height of its marked group. */
.howto-calc__steps { position: relative; max-width: 22rem; }
.howto-calc__step { position: absolute; left: 0; right: 0; transform: translateY(-50%); }
.howto-calc__step--1 { top: 46.75%; }
.howto-calc__step--2 { top: 70.5%; }
.howto-calc__step--3 { top: 88%; }
/* Elegant hairlines between the notes, at the boundary of the marked groups. */
.howto-calc__steps::before, .howto-calc__steps::after { content: ""; position: absolute; left: 0; right: 0; height: 1px;
  background: linear-gradient(90deg, transparent, var(--color-border) 15%, var(--color-border) 85%, transparent); }
.howto-calc__steps::before { top: 59%; }
.howto-calc__steps::after { top: 81.25%; }
.howto-calc__step h4 { margin: 0 0 var(--space-1, 0.25rem); }
.howto-calc__step p { margin: 0; font-size: var(--text-sm); line-height: 1.45; }
.howto-calc--list { margin-top: var(--space-6, 2rem); }
.howto-calc__mark--profit-col { top: 1%; bottom: 1%; left: 80.6%; right: 6.8%; }
.howto-calc__tips { align-self: center; max-width: 22rem; }
.howto-calc__tips h4 { margin: 0 0 var(--space-3); }
.howto-calc__tips dl { margin: 0; }
.howto-calc__tips dt { font-weight: 600; }
.howto-calc__tips dd { margin: 0 0 var(--space-3); font-size: var(--text-sm); }
.howto-calc__tips dd + dt { padding-top: var(--space-3); border-top: 1px solid var(--color-border); }
@media (max-width: 60rem) {
  .howto-calc__row { grid-template-columns: minmax(0, 1fr); }
  .howto-calc__steps { display: grid; gap: var(--space-4); max-width: none; }
  .howto-calc__step { position: static; transform: none; }
  .howto-calc__step + .howto-calc__step { padding-top: var(--space-4); border-top: 1px solid var(--color-border); }
  .howto-calc__steps::before, .howto-calc__steps::after { display: none; }
}
</style>
