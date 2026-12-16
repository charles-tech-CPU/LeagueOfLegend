<template>
  <header class="page-head">
    <h1>Compétitions</h1>
    <p class="subtitle">Choisis une saison, puis une ligue pour voir son classement, son bracket et ses résultats.</p>
  </header>

  <section class="import-panel" aria-label="Import Leaguepedia">
    <form class="import-form" @submit.prevent="runImport">
      <span class="import-title">Importer depuis Leaguepedia</span>
      <input
        v-model.number="importSeason"
        class="year"
        type="number"
        min="2011"
        :max="maxImportSeason"
        aria-label="Saison à importer"
        required
      />
      <button type="submit" :disabled="importing">
        {{ importing ? 'Import en cours…' : 'Importer la saison' }}
      </button>
    </form>
    <p class="import-hint">
      Championnats et calendrier, équipes et effectifs (nouveaux joueurs, transferts, départs), mercato.
      L'import de la saison à venir est aussi relancé automatiquement chaque matin.
      Relance l'import quand de nouveaux calendriers sortent : seul ce qui manque est ajouté, rien de ce que tu as saisi n'est écrasé.
    </p>
    <div v-if="importResult" class="import-result">
      <strong>Saison {{ importResult.season }} importée.</strong>
      <span v-if="importResult.competitions.length"> {{ importResult.competitions.join(', ') }}.</span>
      <span v-else> Aucun calendrier publié pour l'instant.</span>
      <ul>
        <li>{{ importResult.competitionsCreated }} compétition(s) créée(s), {{ importResult.matchesCreated }} match(s) ajouté(s), {{ importResult.matchesUpdated }} reprogrammé(s)</li>
        <li>{{ importResult.teamsCreated }} équipe(s) créée(s), {{ importResult.teamsRenamed }} renommée(s)</li>
        <li>{{ importResult.playersCreated }} joueur(s) créé(s), {{ importResult.playerMoves }} arrivée(s), {{ importResult.playerDepartures }} départ(s)</li>
        <li>
          {{ importResult.transfers }} transfert(s) au mercato
          <router-link :to="{ path: '/mercato', query: { season: importResult.season } }">(voir le mercato)</router-link>
        </li>
        <li v-for="w in importResult.warnings" :key="w" class="import-warning">{{ w }}</li>
      </ul>
    </div>
    <p v-if="importError" class="error">{{ importError }}</p>
  </section>

  <nav v-if="seasons.length" class="seasons" aria-label="Saisons">
    <router-link
      v-for="s in seasons"
      :key="s.season"
      :to="{ query: { season: s.season } }"
      class="season-chip"
      :class="{ active: s.season === season }"
    >
      {{ s.season }}<span class="season-count">{{ s.competitionCount }}</span>
    </router-link>
  </nav>

  <LoadStatus
    :loading="loading"
    :error="loadError"
    :empty="!competitions.length"
    loading-text="Chargement des compétitions…"
    :empty-text="season ? `Aucune compétition en ${season}.` : 'Aucune compétition pour l\'instant.'"
    @retry="load"
  >
  <template v-for="section in sections" :key="section.key">
    <h2 v-if="section.items.length">{{ section.label }}</h2>
    <div v-if="section.items.length" class="grid">
      <router-link
        v-for="c in section.items"
        :key="c.id"
        :to="`/competitions/${c.id}`"
        class="comp-card"
        :style="{ '--league-color': leagueColor(c.code) }"
      >
        <span class="card-top">
          <span class="league-badge">{{ c.code }}</span>
          <span class="state" :class="statusOf(c).tone">{{ statusOf(c).label }}</span>
        </span>
        <span class="comp-name">{{ c.name }}</span>
        <span class="comp-meta">
          {{ regionLabel(c.region, 'International') }}<template v-if="c.split"> · {{ splitLabel(c.split) }}</template>
          <template v-if="c.startDate"> · {{ shortDate(c.startDate) }} → {{ shortDate(c.endDate) }}</template>
        </span>
        <span class="comp-progress">
          <span class="bar"><span :style="{ width: `${percent(c)}%` }"></span></span>
          <span class="progress-label">{{ c.playedCount }}/{{ c.matchCount }} matchs</span>
        </span>
        <span class="comp-cta">Voir la compétition →</span>
      </router-link>
    </div>
  </template>
  </LoadStatus>

  <h2>Ajouter une compétition</h2>
  <form class="inline" @submit.prevent="submit">
    <input v-model="form.code" placeholder="Code (ex: LCS)" aria-label="Code" required />
    <input v-model="form.name" placeholder="Nom (ex: EU LCS 2013 Spring)" aria-label="Nom" required />
    <select v-model="form.type" aria-label="Type de compétition">
      <option value="REGIONAL_LEAGUE">Ligue régionale</option>
      <option value="INTERNATIONAL_EVENT">Événement international</option>
    </select>
    <input v-model="form.region" placeholder="Région (ex: EMEA)" aria-label="Région" />
    <input v-model.number="form.season" class="year" type="number" min="2009" placeholder="Saison" aria-label="Saison" required />
    <select v-model="form.split" aria-label="Split">
      <option :value="null">Sans split (événement)</option>
      <option v-for="s in SPLITS" :key="s.key" :value="s.key">{{ s.label }}</option>
    </select>
    <button type="submit">Créer</button>
  </form>
  <p class="hint">Une fois créée, ajoute ses phases (poules, swiss, bracket…) depuis l'onglet <strong>Format</strong> : les matchs sont générés automatiquement.</p>
  <p v-if="error" class="error">{{ error }}</p>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import api, { errorMessage } from '../services/api'
import LoadStatus from '../components/LoadStatus.vue'
import { leagueColor } from '../leagueColors'
import { SPLITS, splitLabel } from '../formats'
import { regionLabel } from '../regions'

const route = useRoute()
const router = useRouter()

const seasons = ref([])
const competitions = ref([])
const loading = ref(true)
const loadError = ref('')
const error = ref('')

// Import Leaguepedia : a partir de novembre, la saison suivante est proposee (les calendriers sortent en hiver).
const now = new Date()
const maxImportSeason = now.getFullYear() + 1
const importSeason = ref(now.getMonth() >= 10 ? now.getFullYear() + 1 : now.getFullYear())
const importing = ref(false)
const importResult = ref(null)
const importError = ref('')

// Saison choisie dans l'URL (?season=2013), la plus recente par defaut.
const season = computed(() => Number(route.query.season) || seasons.value[0]?.season || null)

// Date du jour au format ISO local (les dates de competition sont des "YYYY-MM-DD")
function todayIso() {
  const d = new Date()
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

/**
 * En cours : ses dates englobent aujourd'hui ; sans dates, commencee mais pas terminee
 * (une partie seulement des matchs joues).
 */
function isOngoing(c) {
  if (c.startDate && c.endDate) {
    const today = todayIso()
    return c.startDate <= today && today <= c.endDate
  }
  return c.matchCount > 0 && c.playedCount > 0 && c.playedCount < c.matchCount
}

// Les competitions en cours remontent en tete, dans leur propre section
const sections = computed(() => {
  const ongoing = competitions.value
    .filter(isOngoing)
    .sort((a, b) => (a.endDate ?? '').localeCompare(b.endDate ?? '') || a.name.localeCompare(b.name))
  const others = competitions.value.filter(c => !isOngoing(c))
  const regional = others.filter(c => c.type === 'REGIONAL_LEAGUE')
  return [
    { key: 'ongoing', label: 'En cours', items: ongoing },
    ...SPLITS.map(s => ({ key: s.key, label: `Split ${s.label}`, items: regional.filter(c => c.split === s.key) })),
    { key: 'regional', label: 'Autres compétitions régionales', items: regional.filter(c => !c.split) },
    { key: 'international', label: 'Événements internationaux', items: others.filter(c => c.type !== 'REGIONAL_LEAGUE') }
  ]
})

function percent(c) {
  return c.matchCount ? Math.round((c.playedCount / c.matchCount) * 100) : 0
}

function statusOf(c) {
  if (isOngoing(c)) return { label: 'En cours', tone: 'live' }
  if (!c.matchCount || c.playedCount === 0) return { label: 'À venir', tone: 'soon' }
  if (c.playedCount === c.matchCount) return { label: 'Terminé', tone: 'done' }
  return { label: 'En cours', tone: 'live' }
}

function shortDate(iso) {
  return iso ? new Date(`${iso}T00:00:00`).toLocaleDateString('fr-FR', { day: 'numeric', month: 'short' }) : '?'
}

const form = reactive({
  code: '',
  name: '',
  type: 'REGIONAL_LEAGUE',
  region: '',
  season: new Date().getFullYear(),
  split: null
})

async function loadSeason() {
  loading.value = true
  loadError.value = ''
  try {
    competitions.value = season.value ? await api.getCompetitionsBySeason(season.value) : []
  } catch (e) {
    competitions.value = []
    loadError.value = errorMessage(e, 'Impossible de charger les compétitions.')
  } finally {
    loading.value = false
  }
}

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    seasons.value = await api.getSeasons()
  } catch (e) {
    loadError.value = errorMessage(e, 'Impossible de charger les saisons.')
    loading.value = false
    return
  }
  await loadSeason()
}

async function submit() {
  error.value = ''
  try {
    const created = await api.createCompetition({ ...form })
    router.push(`/competitions/${created.id}?tab=format`)
  } catch (e) {
    error.value = errorMessage(e, 'Erreur lors de la création.')
  }
}

async function runImport() {
  importing.value = true
  importError.value = ''
  importResult.value = null
  try {
    importResult.value = await api.importLeaguepediaSeason(importSeason.value)
  } catch (e) {
    importError.value = errorMessage(e, "Erreur lors de l'import Leaguepedia.")
    return
  } finally {
    importing.value = false
  }
  // L'import a reussi : un echec du rechargement s'affiche dans la liste, pas comme un echec d'import.
  if (season.value === importSeason.value) {
    await load()
  } else {
    try {
      seasons.value = await api.getSeasons()
    } catch (e) {
      loadError.value = errorMessage(e, 'Impossible de recharger les saisons.')
    }
    router.push({ query: { season: importSeason.value } })
  }
}

watch(() => route.query.season, loadSeason)
onMounted(load)
</script>

<style scoped>
.import-panel {
  margin: 10px 0 18px;
  padding: 14px 16px;
  border-radius: 14px;
  background: var(--panel);
  border: 1px solid var(--border);
}
.import-form {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}
.import-title {
  font-family: "Outfit", sans-serif;
  font-weight: 700;
}
.import-hint {
  margin: 8px 0 0;
  font-size: 0.84em;
  color: var(--text-muted);
}
.import-result {
  margin-top: 10px;
  font-size: 0.9em;
}
.import-result ul {
  margin: 6px 0 0;
  padding-left: 18px;
  color: var(--text-muted);
}
.import-warning {
  color: var(--text);
}
.seasons {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin: 6px 0 4px;
}
.season-chip {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 6px 14px;
  border-radius: 999px;
  font-family: "Outfit", sans-serif;
  font-weight: 700;
  color: var(--text-muted);
  background: var(--panel);
  border: 1px solid var(--border);
  transition: color 0.15s, border-color 0.15s, background 0.15s;
}
.season-chip:hover {
  color: var(--text);
  border-color: var(--border-strong);
}
.season-chip.active {
  color: #0a0c18;
  background: var(--accent-grad);
  border-color: transparent;
  box-shadow: 0 6px 18px -8px rgba(129, 140, 248, 0.9);
}
.season-count {
  font-size: 0.75em;
  font-weight: 600;
  opacity: 0.75;
}
.year {
  width: 100px;
}
.hint {
  font-size: 0.86em;
  color: var(--text-muted);
  margin: -12px 0 20px;
}
.hint strong {
  color: var(--text);
}
.page-head h1 {
  margin-bottom: 4px;
}
.subtitle {
  margin: 0 0 8px;
  color: var(--text-muted);
}
.grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(250px, 1fr));
  gap: 16px;
}
.comp-card {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 18px 18px 16px;
  border-radius: 18px;
  color: var(--text);
  overflow: hidden;
  background:
    radial-gradient(260px 140px at 100% 0%, color-mix(in srgb, var(--league-color) 22%, transparent), transparent 70%),
    var(--panel);
  border: 1px solid var(--border);
  box-shadow: var(--shadow);
  transition: transform 0.18s, border-color 0.18s, box-shadow 0.18s;
}
.comp-card::before {
  content: "";
  position: absolute;
  inset: 0 0 auto 0;
  height: 3px;
  background: var(--league-color);
}
.comp-card:hover {
  color: var(--text);
  transform: translateY(-3px);
  border-color: color-mix(in srgb, var(--league-color) 55%, var(--border));
  box-shadow: 0 16px 36px -16px color-mix(in srgb, var(--league-color) 60%, transparent);
}
.card-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 4px;
}
.state {
  font-size: 0.72em;
  font-weight: 700;
  padding: 3px 9px;
  border-radius: 999px;
}
.state.live {
  color: var(--accent);
  background: rgba(34, 211, 238, 0.12);
}
.state.done {
  color: var(--win);
  background: rgba(52, 211, 153, 0.12);
}
.state.soon {
  color: var(--text-muted);
  background: rgba(255, 255, 255, 0.06);
}
.comp-name {
  font-family: "Outfit", sans-serif;
  font-size: 1.2em;
  font-weight: 800;
  line-height: 1.2;
}
.comp-meta {
  font-size: 0.82em;
  color: var(--text-muted);
}
.comp-progress {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 8px;
}
.bar {
  flex: 1;
  height: 6px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.07);
  overflow: hidden;
}
.bar span {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: var(--league-color);
  transition: width 0.5s ease;
}
.progress-label {
  font-size: 0.74em;
  color: var(--text-dim);
  white-space: nowrap;
}
.comp-cta {
  margin-top: 8px;
  font-size: 0.82em;
  font-weight: 700;
  color: var(--league-color);
}
</style>
