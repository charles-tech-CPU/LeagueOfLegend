<template>
  <form class="transfer" @submit.prevent="submit">
    <span class="transfer-label">
      {{ player.teamId ? `Transférer ${player.pseudo} (${player.teamCode}) vers` : `Faire signer ${player.pseudo} chez` }}
    </span>
    <select v-model="teamId" aria-label="Nouvelle équipe">
      <option v-if="player.teamId" :value="null">Aucune (sans équipe)</option>
      <option v-if="player.teamId" :value="player.teamId">{{ player.teamCode }} · même équipe (role swap)</option>
      <option v-for="t in otherTeams" :key="t.id" :value="t.id">{{ t.code }} · {{ t.name }}</option>
    </select>
    <label v-if="teamId !== null" class="transfer-date">
      au poste
      <select v-model="position" aria-label="Poste">
        <option v-for="o in POSITIONS" :key="o.key" :value="o.key">{{ o.key }}</option>
      </select>
    </label>
    <CompetitionDatePicker
      v-model="date"
      :team-id="teamId ?? player.teamId"
      :mode="teamId === null ? 'end' : 'start'"
      :offset-days="teamId === null ? 1 : 0"
      label="à partir du"
      required
    />
    <button type="submit" :disabled="!date || (!player.teamId && teamId === null) || (roleSwap && position === player.position)">
      {{ teamId === null ? "Retirer de l'équipe" : roleSwap ? 'Valider le changement de poste' : 'Valider le transfert' }}
    </button>
    <button type="button" class="btn-secondary" @click="emit('cancel')">Annuler</button>
    <p class="transfer-hint">
      Le passage chez l'équipe actuelle se termine la veille ; l'historique et les résultats sont conservés.
      Pour un role swap, garde la même équipe et choisis le nouveau poste. Choisis une compétition pour
      remplir la date toute seule : le premier match de l'équipe (ou le lendemain du dernier pour un départ).
    </p>
    <p v-if="error" class="error">{{ error }}</p>
  </form>
</template>

<script setup>
import { computed, ref } from 'vue'
import api, { errorMessage } from '../services/api'
import { localIsoDate } from '../format'
import { POSITIONS } from '../positions'
import CompetitionDatePicker from './CompetitionDatePicker.vue'

const props = defineProps({
  player: { type: Object, required: true },
  teams: { type: Array, required: true }
})
const emit = defineEmits(['done', 'cancel'])

const otherTeams = computed(() => props.teams.filter(t => t.id !== props.player.teamId))
const teamId = ref(props.player.teamId ? null : (otherTeams.value[0]?.id ?? null))
const position = ref(props.player.position)
const roleSwap = computed(() => props.player.teamId != null && teamId.value === props.player.teamId)
const date = ref(localIsoDate(new Date()))
const error = ref('')

async function submit() {
  error.value = ''
  try {
    await api.transferPlayer(props.player.id, {
      teamId: teamId.value,
      date: date.value,
      position: teamId.value === null ? null : position.value
    })
    emit('done')
  } catch (e) {
    error.value = errorMessage(e, 'Erreur lors du transfert.')
  }
}
</script>

<style scoped>
.transfer {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  padding: 14px 16px;
  border-radius: var(--radius);
  background: rgba(129, 140, 248, 0.08);
  border: 1px solid rgba(129, 140, 248, 0.3);
}
.transfer-label {
  font-weight: 700;
}
.transfer-date {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  color: var(--text-muted);
  font-size: 0.9em;
}
.transfer select {
  max-width: 260px;
}
.transfer-hint {
  flex-basis: 100%;
  margin: 0;
  font-size: 0.8em;
  color: var(--text-muted);
}
.transfer .error {
  flex-basis: 100%;
  margin: 0;
}
</style>
