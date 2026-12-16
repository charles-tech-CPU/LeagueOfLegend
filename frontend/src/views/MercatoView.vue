<template>
  <header class="page-head">
    <h1>🔁 Mercato</h1>
    <p class="subtitle">
      Transferts des joueurs des ligues suivies, importés de Leaguepedia avec la saison (bouton
      « Importer la saison » des compétitions, ou import automatique chaque matin).
    </p>
  </header>

  <nav v-if="seasons.length" class="seasons" aria-label="Saisons">
    <router-link
      v-for="s in seasons"
      :key="s"
      :to="{ query: { ...route.query, season: s } }"
      class="season-chip"
      :class="{ active: s === season }"
    >
      {{ s }}
    </router-link>
  </nav>
  <p v-if="seasonsError" class="error" role="alert">{{ seasonsError }}</p>

  <LoadStatus
    :loading="loading"
    :error="loadError"
    :empty="!transfers.length"
    loading-text="Chargement du mercato…"
    :empty-text="season ? `Aucun transfert importé pour la saison ${season} : lance l'import de cette saison depuis la page des compétitions.` : 'Aucun transfert importé pour l\'instant.'"
    @retry="loadTransfers"
  >
    <div class="filters">
      <select v-model="league" aria-label="Ligue">
        <option :value="null">Toutes les ligues ({{ transfers.length }})</option>
        <option v-for="l in leagues" :key="l.code" :value="l.code">{{ l.code }} ({{ l.count }})</option>
      </select>
      <input v-model="search" type="search" placeholder="Rechercher un joueur ou une équipe" aria-label="Rechercher" />
    </div>

    <div v-if="filtered.length" class="table-scroll">
      <table>
        <thead>
          <tr>
            <th>Date</th>
            <th>Joueur</th>
            <th>Poste</th>
            <th>Équipe quittée</th>
            <th></th>
            <th>Équipe rejointe</th>
            <th>Ligue / compétition</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="t in filtered" :key="t.id">
            <td class="date">{{ fullDay(t.date) }}</td>
            <td class="player">
              <router-link v-if="t.playerId" :to="`/players/${t.playerId}`">{{ t.playerName }}</router-link>
              <span v-else>{{ t.playerName }}</span>
            </td>
            <td>
              <span v-if="t.position" class="position" :style="{ '--pos-color': positionColor(t.position) }">{{ t.position }}</span>
            </td>
            <td><TransferTeam :team="t.from" /></td>
            <td class="arrow" aria-hidden="true">→</td>
            <td><TransferTeam :team="t.to" /></td>
            <td>
              <span class="league-badge" :style="{ '--league-color': leagueColor(t.league) }">{{ t.league }}</span>
              <router-link v-if="t.competitionId" :to="`/competitions/${t.competitionId}`" class="competition">
                {{ t.competitionName }}
              </router-link>
              <span v-else class="muted small" title="Calendrier de la saison pas encore publié">calendrier à venir</span>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <p v-else class="muted">Aucun transfert ne correspond à ces filtres.</p>
  </LoadStatus>
</template>

<script setup>
import { computed, h, onMounted, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import api, { errorMessage } from '../services/api'
import LoadStatus from '../components/LoadStatus.vue'
import TeamTag from '../components/TeamTag.vue'
import { leagueColor } from '../leagueColors'
import { positionColor } from '../positions'
import { fullDay } from '../format'

const route = useRoute()

// Saison proposee par defaut : la suivante a partir de novembre (intersaison), comme l'import.
const now = new Date()
const defaultSeason = now.getMonth() >= 10 ? now.getFullYear() + 1 : now.getFullYear()

const seasons = ref([])
const seasonsError = ref('')
const transfers = ref([])
const loading = ref(true)
const loadError = ref('')
const league = ref(null)
const search = ref('')

const season = computed(() => Number(route.query.season) || defaultSeason)

// Equipe d'un transfert : lien vers sa fiche si elle est en base, sinon son nom ; "Sans équipe" si nulle.
const TransferTeam = (props) => {
  const team = props.team
  if (!team) return h('span', { class: 'muted' }, 'Sans équipe')
  if (!team.id) return h('span', { class: 'outside', title: "Équipe absente de l'appli" }, team.name)
  return h(RouterLink, { to: `/teams/${team.id}`, class: 'team-link', title: team.name }, () => [
    h(TeamTag, { id: team.id, code: team.code, name: team.name, hasLogo: team.hasLogo }),
    h('span', { class: 'team-name' }, team.name)
  ])
}
TransferTeam.props = ['team']

const leagues = computed(() => {
  const counts = new Map()
  for (const t of transfers.value) counts.set(t.league, (counts.get(t.league) ?? 0) + 1)
  return [...counts.entries()].map(([code, count]) => ({ code, count })).sort((a, b) => a.code.localeCompare(b.code))
})

function normalize(text) {
  return (text ?? '').normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase()
}

const filtered = computed(() => {
  const q = normalize(search.value.trim())
  return transfers.value.filter(t =>
    (!league.value || t.league === league.value) &&
    (!q || [t.playerName, t.from?.name, t.from?.code, t.to?.name, t.to?.code].some(v => normalize(v).includes(q)))
  )
})

// Numero du dernier chargement : une reponse arrivee apres un changement de saison est ignoree.
let lastRequest = 0

async function loadTransfers() {
  const request = ++lastRequest
  loading.value = true
  loadError.value = ''
  try {
    const data = await api.getTransfers(season.value)
    if (request !== lastRequest) return
    transfers.value = data
  } catch (e) {
    if (request !== lastRequest) return
    transfers.value = []
    loadError.value = errorMessage(e, 'Impossible de charger le mercato.')
  } finally {
    if (request === lastRequest) loading.value = false
  }
}

async function loadSeasons() {
  try {
    const list = await api.getTransferSeasons()
    seasons.value = [...new Set([defaultSeason, ...list])].sort((a, b) => b - a)
  } catch (e) {
    seasons.value = [defaultSeason]
    seasonsError.value = errorMessage(e, 'Impossible de charger la liste des saisons.')
  }
}

watch(season, () => {
  league.value = null
  void loadTransfers()
})

onMounted(() => {
  void loadSeasons()
  void loadTransfers()
})
</script>

<style scoped>
.seasons {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin: 16px 0;
}
.season-chip {
  display: inline-flex;
  align-items: center;
  padding: 6px 14px;
  border-radius: 999px;
  font-family: "Outfit", sans-serif;
  font-weight: 700;
  color: var(--text-muted);
  background: var(--panel);
  border: 1px solid var(--border);
}
.season-chip:hover {
  color: var(--text);
  border-color: var(--border-strong);
}
.season-chip.active {
  color: #0a0c18;
  background: var(--accent-grad);
  border-color: transparent;
}
.filters {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 14px;
}
.date {
  white-space: nowrap;
  color: var(--text-muted);
}
.player {
  font-weight: 700;
}
.position {
  font-weight: 800;
  font-size: 0.8em;
  color: var(--pos-color);
}
.arrow {
  color: var(--text-muted);
}
.competition {
  margin-left: 8px;
  font-size: 0.88em;
}
.small {
  margin-left: 8px;
  font-size: 0.82em;
}
:deep(.team-link) {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}
:deep(.team-name) {
  color: var(--text-muted);
  font-size: 0.88em;
}
:deep(.outside) {
  font-style: italic;
}
</style>
