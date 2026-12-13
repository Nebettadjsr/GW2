<script setup lang="ts">
import { computed, nextTick, onUnmounted, ref } from 'vue'
import './guide.css'
import GuideScreenshot from './GuideScreenshot.vue'
import copperFedIcon from './images/copper-fed.webp?no-inline'
import runecraftersIcon from './images/runecrafters.webp?no-inline'
import silverFedIcon from './images/silver-fed.webp?no-inline'

const HABITS = [
  { id: 'loot', label: 'Unidentified gear & salvaging' },
  { id: 'gathering', label: 'Volatile Magic & Crafting Materials' },
  { id: 'vault', label: 'Wizard’s Vault' }
] as const
type HabitId = typeof HABITS[number]['id']
const selected = ref<HabitId>('loot')
const currentIndex = computed(() => HABITS.findIndex(habit => habit.id === selected.value))
const readingRegion = ref<HTMLElement>()
const DRAGONFALL_WAYPOINT = '[&BN4LAAA=]'
const waypointCopyStatus = ref('')
let waypointFeedbackTimer: ReturnType<typeof setTimeout> | undefined
onUnmounted(() => clearTimeout(waypointFeedbackTimer))

async function copyDragonfallWaypoint(): Promise<void> {
  clearTimeout(waypointFeedbackTimer)
  try {
    await navigator.clipboard.writeText(DRAGONFALL_WAYPOINT)
    waypointCopyStatus.value = 'Copied'
  } catch {
    waypointCopyStatus.value = `Copy manually: ${DRAGONFALL_WAYPOINT}`
  }
  waypointFeedbackTimer = setTimeout(() => { waypointCopyStatus.value = '' }, 2000)
}

async function advanceHabit(): Promise<void> {
  selected.value = HABITS[(currentIndex.value + 1) % HABITS.length]!.id
  await nextTick()
  readingRegion.value?.focus({ preventScroll: true })
  readingRegion.value?.scrollIntoView({ block: 'start' })
}
</script>

<template>
  <section class="beginner" aria-labelledby="beginner-heading">
    <header class="beginner__intro">
      <h2 id="beginner-heading">Gold tips for Guild Wars 2</h2>
    </header>

    <nav class="beginner__chapters" aria-label="Beginner guide chapters">
      <button v-for="(habit, index) in HABITS" :key="habit.id" type="button"
        :aria-pressed="selected === habit.id" :aria-controls="'beginner-' + habit.id"
        @click="selected = habit.id">
        <span class="beginner__chapter-number" aria-hidden="true">0{{ index + 1 }}</span>
        <strong>{{ habit.label }}</strong>
      </button>
    </nav>
    <label class="beginner__picker">Explore the tips
      <select v-model="selected">
        <option v-for="(habit, index) in HABITS" :key="habit.id" :value="habit.id">{{ index + 1 }}. {{ habit.label }}</option>
      </select>
    </label>

    <div ref="readingRegion" class="beginner__reading" role="region"
      :aria-labelledby="'beginner-' + selected + '-title'" tabindex="-1">
      <article v-show="selected === 'loot'" id="beginner-loot" class="beginner__article" aria-labelledby="beginner-loot-title">
        <header class="beginner__article-heading">
          <h3 id="beginner-loot-title">Making gold from unidentified gear</h3>
        </header>

        <div class="beginner__gear-overview">
          <div class="beginner__gear-copy">
            <p>You don’t make gold from the gear directly! It’s what you can get out of it that helps your account progress.</p>
            <ol class="beginner__gear-steps">
              <li><strong>Identify first.</strong></li>
              <li><strong>Check for anything valuable.</strong></li>
              <li><strong>Then salvage.</strong></li>
            </ol>
            <ul class="beginner__gear-notes">
              <li>You can get Luck, Lucent Motes, Charms, Symbols and ectos.</li>
              <li>Identifying gives each piece a chance to turn into higher-rarity equipment, sometimes an exotic.</li>
              <li>Have a quick look at Trading Post prices before salvaging rare or exotic gear. My rule of thumb: if it’s worth less than an ecto, I salvage it and hope for at least one ecto.</li>
              <li>For very expensive drops, check whether retrieving the rune or sigil is worth it, assuming you have the right tool at hand.</li>
            </ul>
            <p class="beginner__side-note">If you’re lucky, a level 68+ rare or exotic item can give you up to three ectos.</p>
          </div>
          <div class="beginner__image-pair">
            <GuideScreenshot name="identify-gear" hide-caption />
            <GuideScreenshot name="salvage-gear" hide-caption />
          </div>
        </div>
        <p class="beginner__video"><a href="https://www.youtube.com/watch?v=A0afyNFGPY8" target="_blank" rel="noopener noreferrer"><svg class="beginner__video-icon" viewBox="0 0 28 20" width="28" height="20" aria-hidden="true" focusable="false"><rect width="28" height="20" rx="5" fill="#FF0000"/><path d="M11 5.5v9l8-4.5z" fill="#FFFFFF"/></svg> Easier to see in game: Guild MM shows how the salvage kits work <span class="beginner__video-site">YouTube ↗</span></a></p>
        <section class="beginner__section">
          <h4>Pro tip: Right-click for bulk actions</h4>
          <div class="beginner__side-note">
            <p>Keep an eye on your bag space and use <strong>Alt + drag and drop</strong> to split stacks.</p>
            <p>Items in an <strong>Invisible Bag</strong> won’t be salvaged by this bulk action, so keep one for all the goodies you want to keep safe.</p>
          </div>
        </section>

        <section class="beginner__section">
          <h4>The salvage kits I recommend saving for</h4>
          <div class="beginner__kit-list">
            <div>
              <span>Blue gear & below</span>
              <div class="beginner__kit-name">
                <img :src="copperFedIcon" alt="" width="36" height="36" loading="lazy" decoding="async" />
                <strong>Copper-Fed</strong>
              </div>
              <p class="beginner__kit-cost">3 copper per use</p>
              <p>It saves a negligible amount of gold per use compared with basic kits. Its main value is inventory management and convenience.</p>
            </div>
            <div>
              <span>Green gear</span>
              <div class="beginner__kit-name">
                <img :src="runecraftersIcon" alt="" width="36" height="36" loading="lazy" decoding="async" />
                <strong>Runecrafter’s</strong>
              </div>
              <p class="beginner__kit-cost">30 copper per use</p>
              <p>Guarantees that slotted runes and sigils are salvaged into materials such as Lucent Motes, Charms and Symbols. It does not return the upgrades intact.</p>
              <p>On rare or exotic gear, the chance of receiving an ecto is slightly lower than with Silver-Fed.</p>
            </div>
            <div>
              <span>Yellow / rare gear</span>
              <div class="beginner__kit-name">
                <img :src="silverFedIcon" alt="" width="36" height="36" loading="lazy" decoding="async" />
                <strong>Silver-Fed</strong>
              </div>
              <p class="beginner__kit-cost">60 copper per use</p>
              <p>A higher cost per use, but a better chance of rare materials than Copper-Fed or Runecrafter’s. Consider it a convenience item: it costs significantly more per use than a Mystic Salvage Kit crafted with Mystic Forge Stones.</p>
            </div>
          </div>
          <p><strong>Those three kits in shared inventory slots</strong> are a convenience goal I’d recommend.</p>
          <p class="beginner__side-note">Regular kits work while saving up. A Master’s or Mystic Salvage Kit is a useful option for rares. Watch Gem Store sales and the gold-to-Gems rate before buying the unlimited ones.</p>
        </section>

        <section class="beginner__section beginner__illustrated">
          <div>
            <h4>Luck & Magic Find</h4>
            <p>Salvaging leaves you with Essence of Luck as well as materials. Consuming it builds account-wide Magic Find.</p>
            <p><strong>More Luck → higher Magic Find → better chances of rare drops.</strong> It’s an ongoing updraft!</p>
            <p class="beginner__side-note">Magic Find affects eligible drops from enemies, not the result of identifying gear.</p>
          </div>
          <GuideScreenshot name="consume-luck" />
        </section>
        <footer class="beginner__sources">
          <span>For the details on the GW2 Wiki</span>
          <a href="https://wiki.guildwars2.com/wiki/Unidentified_Gear" target="_blank" rel="noopener noreferrer">Unidentified gear ↗</a>
          <a href="https://wiki.guildwars2.com/wiki/Salvage_kit" target="_blank" rel="noopener noreferrer">Salvage kits ↗</a>
          <a href="https://wiki.guildwars2.com/wiki/Glob_of_Ectoplasm" target="_blank" rel="noopener noreferrer">Ectoplasm ↗</a>
          <a href="https://wiki.guildwars2.com/wiki/Magic_Find" target="_blank" rel="noopener noreferrer">Magic Find ↗</a>
          <a href="https://www.youtube.com/watch?v=A0afyNFGPY8" target="_blank" rel="noopener noreferrer">Video: salvage kits (Guild MM, YouTube) ↗</a>
        </footer>
      </article>
      <article v-show="selected === 'gathering'" id="beginner-gathering" class="beginner__article" aria-labelledby="beginner-gathering-title">
        <header class="beginner__article-heading">
          <h3 id="beginner-gathering-title">Volatile Magic & crafting materials — your side gig for gold</h3>
          <p>Some things are almost as good as gold!</p>
        </header>

        <div class="beginner__shipment-example">
          <div class="beginner__shipment-overview">
            <div class="beginner__shipment-process">
              <p>The process in a nutshell:</p>
              <ol class="beginner__shipment-steps">
                <li><strong>Gather Volatile Magic</strong></li>
                <li><strong>Trade for Trophy Shipments</strong></li>
                <li><strong>Sell crafting materials</strong></li>
              </ol>
            </div>
            <GuideScreenshot name="trophy-shipments" hide-caption />
          </div>

          <div class="beginner__shipment-sale">
            <ul class="beginner__shipment-notes">
              <li>In this example, I bought four Trophy Shipments.</li>
              <li>They cost 1,000 Volatile Magic and 4 gold.</li>
              <li>I sold the materials instantly on the Trading Post and received roughly twice the gold I spent.</li>
              <li>Usually its even safe to list the materials for more profit since these items have a high trade volume.</li>
            </ul>
            <GuideScreenshot name="trophy-sale" hide-caption />
          </div>

          <GuideScreenshot name="trophy-materials" hide-caption />
        </div>
        <p class="beginner__video"><a href="https://www.youtube.com/watch?v=nT3L1V-IY5A" target="_blank" rel="noopener noreferrer"><svg class="beginner__video-icon" viewBox="0 0 28 20" width="28" height="20" aria-hidden="true" focusable="false"><rect width="28" height="20" rx="5" fill="#FF0000"/><path d="M11 5.5v9l8-4.5z" fill="#FFFFFF"/></svg> Easier to see in game: Guild MM shows how to turn Volatile Magic into gold <span class="beginner__video-site">YouTube ↗</span></a></p>

        <section class="beginner__magic-overview" aria-labelledby="beginner-magic-title">
          <div>
            <h4 id="beginner-magic-title">How I like to gather Volatile Magic</h4>
            <p>Personally, I like using my <a class="beginner__tool-link" href="https://wiki.guildwars2.com/wiki/Gathering_tool#Unlimited_Gathering_Tools" target="_blank" rel="noopener noreferrer">infinite gathering tools</a> with a glyph that gives me Volatile Magic whenever I gather, whether I’m playing WvW or PvE. For me, the bonus magic is the main reason to gather.</p>
            <p>There are even farming guides that list waypoints near large groups of gathering nodes. Try <a href="https://www.true-farming.com/garden" target="_blank" rel="noopener noreferrer">True Farming’s garden guide</a> if you like this approach.</p>
            <p>If you’re more into Meta Events and battle, I recommend Dragonfall Map.
              <span class="beginner__waypoint">
                <a href="https://wiki.guildwars2.com/wiki/Pact_Command" target="_blank" rel="noopener noreferrer">Pact Command Waypoint</a>
                <button type="button" class="beginner__chat-code" title="Copy waypoint chat code" aria-label="Copy Pact Command Waypoint chat code" @click="copyDragonfallWaypoint">{{ DRAGONFALL_WAYPOINT }}</button>
                <span v-if="waypointCopyStatus" class="beginner__waypoint-status" role="status">{{ waypointCopyStatus }}</span>
              </span>
            </p>
            <GuideScreenshot name="dragonfall-map"  hide-caption  />
          </div>
          <GuideScreenshot name="gathering-magic" class="beginner__gathering-image" hide-caption sizes="15rem" />

        </section>
      </article>

      <article v-show="selected === 'vault'" id="beginner-vault" class="beginner__article" aria-labelledby="beginner-vault-title">
        <header class="beginner__article-heading">
          <h3 id="beginner-vault-title">Wizard’s Vault: Astral Acclaim is almost gold</h3>
        </header>
        <p>Acclaim comes in just by playing.</p>
        <div class="beginner__vault-hero"><GuideScreenshot name="vault-rewards" hide-caption /></div>
        <div class="beginner__value-grid">
          <section class="beginner__value-box" aria-labelledby="vault-sellable">
            <h4 id="vault-sellable">Sellable gold</h4>
            <dl class="beginner__gold-list">
              <dt>60 Mystic Coins</dt><dd>≈ 100 gold</dd>
              <dt>100 Bags of Coins</dt><dd>100 gold</dd>
              <dt>150 Laurels → crafting materials</dt><dd>≈ 100 gold</dd>
              <dt class="beginner__gold-sum">Sellable</dt><dd class="beginner__gold-sum">≈ 300 gold</dd>
            </dl>
          </section>
          <section class="beginner__value-box" aria-labelledby="vault-crafting">
            <h4 id="vault-crafting">Crafting value <span>not sellable</span></h4>
            <dl class="beginner__gold-list">
              <dt>20 Mystic Clovers</dt><dd>≈ 150 gold</dd>
              <dt>4 Vision Crystals</dt><dd>≈ 60 gold</dd>
              <dt>20 Obsidian Shards</dt><dd>≈ 35 gold</dd>
              <dt class="beginner__gold-sum">Crafting value</dt><dd class="beginner__gold-sum">≈ 245 gold</dd>
            </dl>
          </section>
          <p class="beginner__value-box beginner__value-total"><span>Value gained per season</span> <strong>≈ 550 gold</strong></p>
          <section class="beginner__value-box beginner__value-wide" aria-labelledby="vault-leftover">
            <h4 id="vault-leftover">Acclaim left over? These two never run out</h4>
            <dl class="beginner__gold-list">
              <dt>Wizard’s Box of Crafting Materials <span class="beginner__gold-muted">≈ 75 silver each</span></dt><dd class="beginner__gold-muted">50 Acclaim</dd>
              <dt>Legendary Essence of Luck <span class="beginner__gold-muted">more Magic Find, good for beginners</span></dt><dd class="beginner__gold-muted">20 Acclaim</dd>
            </dl>
          </section>
        </div>
        <p class="beginner__shot-small">Trading Post and crafting prices, December 2026. They change.</p>
        <div class="beginner__shot-row">
          <GuideScreenshot name="vault-objectives" hide-caption sizes="(max-width: 60rem) 100vw, 55vw" />
          <div class="beginner__shot-notes">
            <h4>Pick your modes</h4>
            <p>Daily and Weekly: what you play anyway.</p>
          </div>
        </div>
        <div class="beginner__shot-row">
          <GuideScreenshot name="laurel-merchant" hide-caption sizes="(max-width: 60rem) 100vw, 55vw" />
          <div class="beginner__shot-notes">
            <h4>Laurels can become crafting materials</h4>
            <p><a href="https://wiki.guildwars2.com/wiki/Crafting_Bag" target="_blank" rel="noopener noreferrer">Compare all six Crafting Bags on the wiki ↗</a></p>
            <dl class="beginner__gold-list beginner__bag-calc">
              <dt>T3 bag</dt><dd>≈ 79s</dd>
              <dt>T4 bag</dt><dd>≈ 77s</dd>
              <dt>T6 bag</dt><dd>≈ 71s</dd>
              <dt class="beginner__gold-sum">100 Laurels → 100 bags</dt><dd class="beginner__gold-sum">≈ 77 gold</dd>
            </dl>
            <p class="beginner__shot-small">TP sell, 13 Dec 2026. Just from Laurels.</p>
          </div>
        </div>
        <footer class="beginner__sources">
          <span>For the details on the GW2 Wiki</span>
          <a href="https://wiki.guildwars2.com/wiki/Wizard%27s_Vault" target="_blank" rel="noopener noreferrer">Wizard’s Vault ↗</a>
          <a href="https://wiki.guildwars2.com/wiki/Laurel_Merchant" target="_blank" rel="noopener noreferrer">Laurel Merchant ↗</a>
          <a href="https://wiki.guildwars2.com/wiki/Crafting_Bag" target="_blank" rel="noopener noreferrer">Crafting Bags ↗</a>
        </footer>
      </article>

    </div>

    <footer class="beginner__next"><span>{{ currentIndex + 1 }} of {{ HABITS.length }}</span><button type="button" @click="advanceHabit"><template v-if="currentIndex < HABITS.length - 1">Next: {{ HABITS[currentIndex + 1]!.label }} <span aria-hidden="true">→</span></template><template v-else>Back to gold from loot <span aria-hidden="true">↑</span></template></button></footer>
  </section>
</template>

<style scoped>
.beginner__article h4 { color: var(--color-highlight); margin: 0 0 var(--space-3); font-size: var(--text-lg); line-height: 1.4; }
.beginner__article p + p { margin-top: var(--space-3); }
.beginner__gear-notes, .beginner__shipment-notes { display: grid; gap: var(--space-2); margin: 0; padding-left: var(--space-5); line-height: 1.7; }
.beginner__gear-steps, .beginner__shipment-steps { display: grid; gap: var(--space-2); margin-block: var(--space-5); padding-left: var(--space-6); border-left: 3px solid var(--color-highlight); font-size: var(--text-lg); line-height: 1.5; }
.beginner__gear-steps li, .beginner__shipment-steps li { padding-left: var(--space-1); }
.beginner__gear-steps li::marker, .beginner__shipment-steps li::marker { color: var(--color-highlight); font-weight: 600; }
.beginner__section { margin-top: var(--space-6); }
.beginner__image-pair { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-5); align-items: start; }
.beginner__gear-overview, .beginner__shipment-sale { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 18rem); gap: var(--space-6); align-items: start; }
.beginner__gear-overview .beginner__image-pair { grid-template-columns: minmax(0, 1fr); gap: var(--space-4); }
.beginner__gear-overview .guide-screenshot, .beginner__shipment-sale .guide-screenshot { margin: 0; }
.beginner__shipment-example { display: grid; gap: var(--space-5); margin-bottom: var(--space-6); }
.beginner__shipment-example > .guide-screenshot { margin: 0; }
.beginner__shipment-overview { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 2fr); gap: var(--space-6); align-items: start; }
.beginner__shipment-overview .guide-screenshot { min-width: 0; margin: 0; }
.beginner__magic-overview { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 15rem); gap: var(--space-6); align-items: start; margin-bottom: var(--space-6); }
.beginner__magic-overview .guide-screenshot { min-width: 0; margin: 0; }
.beginner__tool-link { color: var(--color-highlight); }
.beginner__waypoint { display: inline-flex; flex-wrap: wrap; align-items: center; gap: var(--space-2); max-width: 100%; }
.beginner__chat-code { padding: 0 var(--space-1); min-height: 0; background: transparent; border: 1px solid transparent; border-radius: var(--radius-control); color: var(--color-secondary); font-family: monospace; font-size: inherit; line-height: inherit; white-space: nowrap; cursor: pointer; }
.beginner__chat-code:hover, .beginner__chat-code:focus-visible { border-color: var(--color-border); background: var(--color-raised); }
.beginner__waypoint-status { color: var(--color-muted); }
.beginner__dragonfall-image { grid-column: 1 / -1; width: 40%; }
.beginner__kit-list { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: var(--space-4); margin-block: var(--space-4); }
.beginner__kit-list > div { border-top: 1px solid var(--color-border); padding-top: var(--space-3); }
.beginner__kit-list span { display: block; margin-bottom: var(--space-2); color: var(--color-muted); font-size: var(--text-sm); }
.beginner__kit-list strong { font-size: var(--text-lg); }
.beginner__vault-hero { margin-top: var(--space-5); }
.beginner__vault-hero :deep(.guide-screenshot) { margin: 0; max-width: none !important; }
.beginner__value-grid { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: var(--space-4); margin-top: var(--space-5); }
.beginner__value-box { margin: 0; padding: var(--space-4) var(--space-5); border: 1px solid var(--color-border); border-radius: var(--radius-panel); background: var(--color-surface); }
.beginner__value-box h4 { margin: 0 0 var(--space-3); }
.beginner__value-box h4 span { color: var(--color-muted); font-size: var(--text-sm); font-weight: 400; }
.beginner__value-total, .beginner__value-wide { grid-column: 1 / -1; }
.beginner__value-total { display: flex; justify-content: space-between; align-items: baseline; font-size: var(--text-lg); font-weight: 700; }
.beginner__value-total strong { color: var(--color-success); font-size: 1.6rem; }
.beginner__bag-calc { margin-top: var(--space-3); }
.beginner__shot-row { display: grid; grid-template-columns: minmax(0, 3fr) minmax(0, 2fr); gap: var(--space-6); align-items: center; margin-top: var(--space-6); }
.beginner__shot-row :deep(.guide-screenshot) { margin: 0 0 0 12px; max-width: none !important; border-radius: var(--radius-control);
  box-shadow: 0 0 0 12px color-mix(in srgb, var(--color-highlight) 10%, transparent), 0 10px 30px rgb(0 0 0 / 45%); }
.beginner__shot-notes { max-width: 22rem; }
.beginner__shot-notes p { margin: 0; }
.beginner__shot-small { margin-top: var(--space-2) !important; color: var(--color-muted); font-size: var(--text-sm); }
.beginner__gold-list { display: grid; grid-template-columns: 1fr auto; gap: var(--space-2) var(--space-4); margin: 0; }
.beginner__gold-list dd { margin: 0; text-align: right; font-weight: 600; color: var(--color-success); font-variant-numeric: tabular-nums; }
.beginner__gold-list .beginner__gold-sum { padding-top: var(--space-2); border-top: 1px solid var(--color-border); }
.beginner__gold-list .beginner__gold-total { padding-top: var(--space-2); border-top: 2px solid var(--color-border); font-weight: 700; }
.beginner__gold-list .beginner__gold-muted { color: var(--color-muted); font-weight: 400; }
.beginner__gold-group { margin: var(--space-4) 0 var(--space-2); color: var(--color-muted); font-size: var(--text-sm); font-weight: 600; text-transform: uppercase; letter-spacing: 0.06em; }
.beginner__gold-group span { text-transform: none; letter-spacing: 0; font-weight: 400; }
.beginner__video { margin-block: var(--space-4); }
.beginner__video a { display: inline-flex; flex-wrap: wrap; align-items: center; gap: var(--space-2) var(--space-3); padding: var(--space-2) var(--space-4); border: 1px solid var(--color-border); border-radius: var(--radius-control); color: var(--color-text); text-decoration: none; }
.beginner__video a:hover, .beginner__video a:focus-visible { border-color: var(--color-highlight); background: var(--color-raised); }
.beginner__video-icon { flex-shrink: 0; }
.beginner__video-site { color: var(--color-muted); font-size: var(--text-sm); }
.beginner__kit-name { display: flex; align-items: center; gap: var(--space-3); }
.beginner__kit-name img { width: 36px; height: 36px; flex-shrink: 0; }
.beginner__kit-list p { color: var(--color-muted); font-size: var(--text-sm); }
.beginner__kit-list .beginner__kit-cost { margin-top: var(--space-3); color: var(--color-text); font-weight: 600; }
.beginner__illustrated { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 20rem); gap: var(--space-5); align-items: center; }
.beginner__table { width: 100%; border-collapse: collapse; margin-bottom: var(--space-4); }
.beginner__table th, .beginner__table td { padding: var(--space-2) var(--space-3); border-bottom: 1px solid var(--color-border); text-align: left; vertical-align: top; }
.beginner__table thead th { color: var(--color-muted); font-size: var(--text-sm); }
.beginner__table tbody th { font-weight: 600; }
.beginner__sources { display: flex; flex-wrap: wrap; align-items: baseline; gap: var(--space-2) var(--space-4); margin-top: var(--space-5); padding-top: var(--space-4); border-top: 1px solid var(--color-border); font-size: var(--text-sm); }
.beginner__sources > span { flex-basis: 100%; color: var(--color-muted); }
@media (max-width: 48rem) {
  .beginner__gear-overview, .beginner__shipment-overview, .beginner__shipment-sale, .beginner__magic-overview { grid-template-columns: minmax(0, 1fr); }
  .beginner__gear-overview .beginner__image-pair { width: 100%; max-width: 18rem; justify-self: center; }
  .beginner__shipment-sale .guide-screenshot { width: min(100%, 18rem); justify-self: center; }
  .beginner__gathering-image { width: min(100%, 15rem); justify-self: center; }
  .beginner__dragonfall-image { width: min(100%, 22rem); justify-self: center; }
  .beginner__image-pair, .beginner__illustrated { grid-template-columns: minmax(0, 1fr); }
  .beginner__kit-list { grid-template-columns: minmax(0, 1fr); }
  .beginner__shot-row, .beginner__value-grid { grid-template-columns: minmax(0, 1fr); }
}
</style>