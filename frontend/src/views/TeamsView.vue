<template>
  <h1>Équipes <span class="count">{{ search.trim() ? `${filteredTeams.length} / ${teams.length}` : teams.length }}</span></h1>

  <div class="filters">
    <input
      v-model="search"
      type="search"
      placeholder="Rechercher une équipe (nom, code, région)"
      aria-label="Rechercher une équipe"
    />
  </div>

  <LoadStatus
    :loading="!loaded && !loadError"
    :error="loadError"
    :empty="!teams.length"
    loading-text="Chargement des équipes…"
    empty-text="Aucune équipe pour l'instant."
    @retry="load"
  >
  <table v-if="sortedTeams.length">
    <thead>
      <tr>
        <th></th>
        <th class="sortable" tabindex="0" @click="toggleSort('code')" @keydown.enter="toggleSort('code')">
          Code <span class="sort-arrow">{{ sortArrow('code') }}</span>
        </th>
        <th class="sortable" tabindex="0" @click="toggleSort('name')" @keydown.enter="toggleSort('name')">
          Nom <span class="sort-arrow">{{ sortArrow('name') }}</span>
        </th>
        <th class="sortable" tabindex="0" @click="toggleSort('region')" @keydown.enter="toggleSort('region')">
          Région <span class="sort-arrow">{{ sortArrow('region') }}</span>
        </th>
        <th></th>
      </tr>
    </thead>
    <tbody>
      <tr v-for="t in sortedTeams" :key="t.id">
        <td>
          <img v-if="t.hasLogo" class="team-logo" :src="teamLogoUrl(t.id)" :alt="t.code" />
        </td>
        <template v-if="editingId === t.id">
          <td><input v-model="editForm.code" aria-label="Code" /></td>
          <td><input v-model="editForm.name" aria-label="Nom" /></td>
          <td><input v-model="editForm.region" aria-label="Région" /></td>
          <td class="actions">
            <button @click="saveEdit(t)">Enregistrer</button>
            <button type="button" class="btn-secondary" @click="cancelEdit">Annuler</button>
          </td>
        </template>
        <template v-else>
          <td class="code"><router-link :to="`/teams/${t.id}`">{{ t.code }}</router-link></td>
          <td class="name"><router-link :to="`/teams/${t.id}`">{{ t.name }}</router-link></td>
          <td><RegionBadge :region="t.region" fallback="" /></td>
          <td class="actions">
            <button type="button" class="btn-secondary" @click="startEdit(t)">Modifier</button>
          </td>
        </template>
      </tr>
    </tbody>
  </table>
  <p v-else class="muted">Aucune équipe ne correspond à « {{ search.trim() }} ».</p>
  </LoadStatus>

  <h2>Ajouter une équipe</h2>
  <form class="inline" @submit.prevent="submit">
    <input v-model="form.code" placeholder="Code (ex: G2)" aria-label="Code" required />
    <input v-model="form.name" placeholder="Nom complet (ex: G2 Esports)" aria-label="Nom complet" required />
    <input v-model="form.region" placeholder="Région (ex: EMEA)" aria-label="Région" />
    <button type="submit">Ajouter</button>
  </form>
  <p v-if="error" class="error">{{ error }}</p>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import api, { errorMessage, teamLogoUrl } from '../services/api'
import LoadStatus from '../components/LoadStatus.vue'
import { useSort } from '../composables/useSort'
import { regionLabel } from '../regions'
import RegionBadge from '../components/RegionBadge.vue'

const teams = ref([])
const loaded = ref(false)
const loadError = ref('')
const error = ref('')
const form = reactive({ code: '', name: '', region: '' })

const editingId = ref(null)
const editForm = reactive({ code: '', name: '', region: '' })

// La region se trie sur son libelle normalise ("LEC" et "EMEA" ensemble, sous "Europe")
const { toggleSort, sortArrow, sortList } = useSort('name', (team, field) =>
  field === 'region' ? regionLabel(team.region) : (team[field] ?? '').toString()
)

const search = ref('')

// Minuscules sans accents : "fenerbahce" trouve "Fenerbahçe", "kc" le code "KC"
function normalize(text) {
  return (text ?? '').normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase()
}

const filteredTeams = computed(() => {
  const q = normalize(search.value.trim())
  if (!q) return teams.value
  return teams.value.filter(t => [t.name, t.code, t.region, regionLabel(t.region)].some(v => normalize(v).includes(q)))
})

const sortedTeams = computed(() => sortList(filteredTeams.value))

function startEdit(team) {
  editingId.value = team.id
  editForm.code = team.code
  editForm.name = team.name
  editForm.region = team.region
}

function cancelEdit() {
  editingId.value = null
}

async function saveEdit(team) {
  error.value = ''
  try {
    await api.updateTeam(team.id, { ...editForm })
    editingId.value = null
  } catch (e) {
    error.value = errorMessage(e, 'Erreur lors de la modification.')
    return
  }
  await load()
}

async function load() {
  loadError.value = ''
  try {
    teams.value = await api.getTeams()
    loaded.value = true
  } catch (e) {
    loadError.value = errorMessage(e, 'Impossible de charger les équipes.')
  }
}

async function submit() {
  error.value = ''
  try {
    await api.createTeam({ ...form })
    form.code = ''
    form.name = ''
    form.region = ''
  } catch (e) {
    error.value = errorMessage(e, 'Erreur lors de la création.')
    return
  }
  await load()
}

onMounted(load)
</script>

<style scoped>
.code {
  font-weight: 800;
}
.code a {
  color: var(--text);
}
.name a {
  color: var(--text-muted);
}
.code a:hover,
.name a:hover {
  color: var(--accent);
}
.actions {
  display: flex;
  gap: 6px;
}
.filters {
  margin-bottom: 18px;
}
.filters input[type="search"] {
  width: min(340px, 100%);
}
.count {
  font-size: 0.45em;
  padding: 4px 12px;
  border-radius: 999px;
  color: var(--text-muted);
  background: var(--panel);
  border: 1px solid var(--border);
}
</style>
