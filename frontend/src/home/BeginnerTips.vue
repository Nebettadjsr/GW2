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
  { id: 'vault', label: 'Wizard’s Vault' },
  { id: 'fun', label: 'Mounts, fights & fun' }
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
      <p class="beginner__eyebrow">Guild Wars 2 beginner tips · Gold & account progress</p>
      <h2 id="beginner-heading">Things I wish I knew sooner</h2>
      <p>Looking for ways to <strong>make more gold in Guild Wars 2</strong>?
      <br>Long time i felt poor in GW2. Saving for Ascended Gear took forever and affording Legendarys was unthinkable. Here is a few habits that started making a difference.
      <br>Not Farming, No grinding the same Map/ Event over and over. Just everyday i was flushing good gold down the drain without knowing.
      </p>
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
        <p>You collect Astral Acclaim anyway, just by playing. I let it pile up for a long time. Now I spend it every season.</p>
        <ol class="beginner__gear-steps">
          <li><strong>Pick your game modes.</strong></li>
          <li><strong>Do the weeklies.</strong></li>
          <li><strong>Spend the Acclaim before the season ends.</strong></li>
        </ol>
        <GuideScreenshot name="vault-objectives" hide-caption />
        <ul class="beginner__gear-notes">
          <li>The cog in Daily and Weekly lets you choose PvE, PvP or WvW. Pick what you play anyway, and the objectives finish themselves.</li>
          <li>About 1,300 Acclaim a week from dailies and weeklies.</li>
          <li>At 1,300 Acclaim you stop earning. Spend before you reach it.</li>
        </ul>

        <section class="beginner__section">
          <h4>What a season is worth in gold</h4>
          <table class="beginner__table">
            <thead><tr><th scope="col">Reward</th><th scope="col">Acclaim each</th><th scope="col">Limit</th><th scope="col">About</th></tr></thead>
            <tbody>
              <tr><th scope="row">Mystic Coin</th><td>9</td><td>60</td><td>107 gold (sell) or Forge</td></tr>
              <tr><th scope="row">Bag of Coins (1 gold)</th><td>8</td><td>100</td><td>100 gold</td></tr>
              <tr><th scope="row">Bag of Laurels (1 Laurel)</th><td>10</td><td>150</td><td>150 Heavy Crafting Bags ≈ 60 gold</td></tr>
              <tr><th scope="row">Mystic Clover</th><td>60</td><td>20</td><td>for legendaries</td></tr>
              <tr><th scope="row">Wizard’s Ascended Weapon / Armor Chest</th><td>600 / 400</td><td>1 / 3</td><td>saves crafting them</td></tr>
            </tbody>
          </table>
          <p><strong>About 270 gold for under 3,000 Acclaim. That is two to three weeks of objectives.</strong></p>
          <p class="beginner__side-note">Prices from the Trading Post, December 2026. They change.</p>
          <GuideScreenshot name="vault-rewards" hide-caption />
        </section>

        <section class="beginner__section">
          <h4>Laurels: the same trick as Volatile Magic</h4>
          <p>A Laurel Merchant sells a Heavy Crafting Bag for 1 Laurel. It holds three top-tier materials. Open, sell, done. Same idea as the Trophy Shipments in chapter 2.</p>
          <GuideScreenshot name="laurel-merchant" hide-caption />
        </section>
        <p class="beginner__side-note">Skins, emotes and chairs come last. They are nice, but they don’t pay for your next upgrade.</p>
        <footer class="beginner__sources">
          <span>For the details on the GW2 Wiki</span>
          <a href="https://wiki.guildwars2.com/wiki/Wizard%27s_Vault" target="_blank" rel="noopener noreferrer">Wizard’s Vault ↗</a>
          <a href="https://wiki.guildwars2.com/wiki/Laurel_Merchant" target="_blank" rel="noopener noreferrer">Laurel Merchant ↗</a>
          <a href="https://wiki.guildwars2.com/wiki/Heavy_Crafting_Bag" target="_blank" rel="noopener noreferrer">Heavy Crafting Bag ↗</a>
        </footer>
      </article>

      <article v-show="selected === 'fun'" id="beginner-fun" class="beginner__article" aria-labelledby="beginner-fun-title">
        <header class="beginner__article-heading">
          <h3 id="beginner-fun-title">Have fun. That is the best money tip I have.</h3>
        </header>
        <p>If farming feels like work, you stop, and then nothing pays. In GW2 almost everyone at an event gets the reward, even if you arrive late or spend half of it on the floor. So relax and join in.</p>
        <ol class="beginner__gear-steps">
          <li><strong>Give every mount its own key.</strong></li>
          <li><strong>Join the meta events.</strong></li>
          <li><strong>Stay alive first, damage later.</strong></li>
        </ol>
        <GuideScreenshot name="mount-keybinds" hide-caption />
        <ul class="beginner__gear-notes">
          <li>Swapping to the right mount for a slope, water or a ledge, without the menu, makes getting around a game of its own.</li>
          <li>Being there counts. A late arrival still gets the chest.</li>
          <li>Before reviving someone, look at what downed them.</li>
          <li>Look up a build for your class. In game, <code>/wiki</code> plus a name opens the wiki.</li>
          <li>WvW: stay on the commander’s tag.</li>
        </ul>
        <GuideScreenshot name="meta-reward" hide-caption />
        <p class="beginner__side-note">I still find the rush tiring sometimes. Treating movement as a sport made it fun.</p>
        <footer class="beginner__sources">
          <span>For the details on the GW2 Wiki</span>
          <a href="https://wiki.guildwars2.com/wiki/Mount" target="_blank" rel="noopener noreferrer">Mount ↗</a>
          <a href="https://wiki.guildwars2.com/wiki/Meta_event" target="_blank" rel="noopener noreferrer">Meta event ↗</a>
          <a href="https://wiki.guildwars2.com/wiki/Chat_command" target="_blank" rel="noopener noreferrer">Chat command ↗</a>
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
}
</style>