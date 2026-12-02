<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'
import { destinationOf, type DestinationId } from '../shell/destinations'
import './guide.css'
import HowToShot from './HowToShot.vue'

/*
 * DRAFT for the owner's review (branch ui-review-howto). Chapters follow the player's problems in
 * the order of docs/PLAYER_AND_PAGE_PURPOSE.md; the layout reuses the beginner guide's chapter
 * pattern so both tabs read and work alike.
 */
const emit = defineEmits<{ navigate: [id: DestinationId] }>()

const CHAPTERS = [
  { id: 'gold', label: 'I need gold now' },
  { id: 'storage', label: 'My storage is full' },
  { id: 'legendary', label: 'My first legendary' },
  { id: 'protect', label: 'Set aside what I’m saving' },
  { id: 'luck', label: 'Luck from Ectos' },
  { id: 'discovery', label: 'New recipes worth learning' }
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
      <p class="howto__eyebrow">How to use this app · one question, one page</p>
      <h2 id="howto-heading">What do you want to do today?</h2>
      <p>Pick your problem. Each chapter shows the page that answers it, the three settings that matter
        and what to read in the result.</p>
      <p class="howto__side-note"><strong>Before the first visit:</strong> the tools read your account
        through a read-only GW2 API key. Connect it once in
        <a :href="hrefOf('synchronization')" @click="open($event, 'synchronization')">System Status</a>.</p>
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
        <header class="howto__article-heading">
          <h3 id="howto-gold-title">Buy, craft, sell: gold in half an hour</h3>
          <p>A Gem Store sale and not enough gold? Buy materials for about 10 gold, craft for a few minutes, sell for more.</p>
        </header>
        <div class="howto__overview">
          <div>
            <ol class="howto__steps">
              <li><strong>Untick “Use own materials”, tick “Allow buying”.</strong></li>
              <li><strong>Set “Max buy” to what you can spend.</strong></li>
              <li><strong>Sort by “Total profit” and open the top recipe.</strong></li>
            </ol>
            <ul class="howto__notes">
              <li>Profit is after the Trading Post’s fees.</li>
              <li>The opened recipe lists what to buy and the crafting steps, in order.</li>
              <li>“Craftable” already counts your disciplines and levels.</li>
            </ul>
          </div>
          <a class="howto__go" :href="hrefOf('crafting')" @click="open($event, 'crafting')">Open Crafting Profit <span aria-hidden="true">→</span></a>
        </div>
        <HowToShot name="profit-quick-gold" />
        <HowToShot name="profit-detail" />
        <p class="howto__side-note"><strong>Real TP prices:</strong> Crafting Profit plans only as many crafts as stay profitable.</p>
      </article>

      <article v-show="selected === 'storage'" id="howto-storage" class="howto__article" aria-labelledby="howto-storage-title">
        <header class="howto__article-heading">
          <h3 id="howto-storage-title">Junk or gold? Find out what a full stack can become</h3>
          <p>3,000 Bloodstone Dust and no idea what for? Let Crafting Profit look for recipes that use what you already own.</p>
        </header>
        <div class="howto__overview">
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
          <a class="howto__go" :href="hrefOf('materials')" @click="open($event, 'materials')">Open Materials <span aria-hidden="true">→</span></a>
        </div>
        <div class="howto__pair">
          <HowToShot name="materials-menu" />
          <HowToShot name="profit-own-materials" />
        </div>
      </article>

      <article v-show="selected === 'legendary'" id="howto-legendary" class="howto__article" aria-labelledby="howto-legendary-title">
        <header class="howto__article-heading">
          <h3 id="howto-legendary-title">Your legendary: what’s missing and what the rest costs</h3>
          <p>Weeks of saving are easier when you see the progress. Mystic Forge plans one project with what you already own.</p>
        </header>
        <div class="howto__overview">
          <div>
            <ol class="howto__steps">
              <li><strong>Search the recipe, or a part like “Gift of Battle”.</strong></li>
              <li><strong>Open it and set “Use own materials” to Yes.</strong></li>
              <li><strong>Work down Shopping and the crafting steps.</strong></li>
            </ol>
            <ul class="howto__notes">
              <li>Progress bars show how much of each material you already have.</li>
              <li>Steps say where to go: vendor, currency and waypoint.</li>
              <li>Your settings are remembered for every recipe.</li>
            </ul>
          </div>
          <a class="howto__go" :href="hrefOf('forge')" @click="open($event, 'forge')">Open Mystic Forge <span aria-hidden="true">→</span></a>
        </div>
        <HowToShot name="forge-search" />
        <HowToShot name="forge-project" />
      </article>

      <article v-show="selected === 'protect'" id="howto-protect" class="howto__article" aria-labelledby="howto-protect-title">
        <header class="howto__article-heading">
          <h3 id="howto-protect-title">Set aside what I’m saving</h3>
          <p>Your legendary needs 250 Globs of Ectoplasm? Set them aside, and Crafting Profit leaves them alone.</p>
        </header>
        <div class="howto__overview">
          <div>
            <ol class="howto__steps">
              <li><strong>Click an item in Bank, Materials or a character’s inventory.</strong></li>
              <li><strong>Right-click → “Set aside…” to set aside only part, e.g. 250.</strong></li>
              <li><strong>In Crafting Profit, tick “Exclude set-aside items”.</strong></li>
            </ol>
            <ul class="howto__notes">
              <li>A yellow frame marks set-aside stacks. Changes save at once.</li>
              <li>Everything above the set-aside quantity can still be used.</li>
              <li>With “Allow buying” on, the calculation buys a replacement instead.</li>
            </ul>
          </div>
          <a class="howto__go" :href="hrefOf('bank')" @click="open($event, 'bank')">Open Bank <span aria-hidden="true">→</span></a>
        </div>
        <div class="howto__pair">
          <HowToShot name="bank-protect" />
          <HowToShot name="profit-respect" />
        </div>
      </article>

      <article v-show="selected === 'luck'" id="howto-luck" class="howto__article" aria-labelledby="howto-luck-title">
        <header class="howto__article-heading">
          <h3 id="howto-luck-title">What does 1% Magic Find really cost?</h3>
          <p>Salvaging Ectos gives Luck; selling the Crystalline Dust brings part of the price back.</p>
        </header>
        <div class="howto__overview">
          <div>
            <ol class="howto__steps">
              <li><strong>Pick your salvage kit.</strong></li>
              <li><strong>Choose how Ectos are valued and how you sell the Dust.</strong></li>
              <li><strong>Read “Cost per 1,000 Luck” and your next +1%.</strong></li>
            </ol>
            <ul class="howto__notes">
              <li>Already own the Ectos? They still have market value, so they count as a cost.</li>
              <li>Dust value is after the Trading Post’s 15% fees.</li>
            </ul>
          </div>
          <a class="howto__go" :href="hrefOf('ecto')" @click="open($event, 'ecto')">Open Ecto Salvage <span aria-hidden="true">→</span></a>
        </div>
        <HowToShot name="ecto-result" />
        <p class="howto__side-note">Only Luck-based Magic Find is shown. Your in-game total includes other bonuses.</p>
      </article>

      <article v-show="selected === 'discovery'" id="howto-discovery" class="howto__article" aria-labelledby="howto-discovery-title">
        <header class="howto__article-heading">
          <h3 id="howto-discovery-title">Learn recipes that pay off later</h3>
          <p>Discovery is an investment, not quick gold: craft a recipe once to unlock it, then use it in Crafting Profit.</p>
        </header>
        <div class="howto__overview">
          <div>
            <ol class="howto__steps">
              <li><strong>Choose a character and discipline.</strong></li>
              <li><strong>Sort by Profit or Level.</strong></li>
              <li><strong>Open a recipe for the one discovery attempt.</strong></li>
            </ol>
            <ul class="howto__notes">
              <li>Only recipes this character does not know yet are listed.</li>
              <li>Levelling a discipline? Discoveries give extra experience.</li>
            </ul>
          </div>
          <a class="howto__go" :href="hrefOf('discovery')" @click="open($event, 'discovery')">Open Crafting Discovery <span aria-hidden="true">→</span></a>
        </div>
        <HowToShot name="discovery-list" />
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
.howto__pair { display: grid; grid-template-columns: minmax(0, 2fr) minmax(0, 3fr); gap: var(--space-5); align-items: start; }
@media (max-width: 48rem) {
  .howto__overview, .howto__pair { grid-template-columns: minmax(0, 1fr); }
}
</style>
