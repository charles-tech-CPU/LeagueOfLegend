<template>
  <p v-if="loading" class="load-status muted" role="status">{{ loadingText }}</p>
  <div v-else-if="error" class="error load-error" role="alert">
    <span>{{ error }}</span>
    <button type="button" class="btn-secondary btn-small" @click="$emit('retry')">Réessayer</button>
  </div>
  <p v-else-if="empty" class="load-status muted">{{ emptyText }}</p>
  <slot v-else />
</template>

<script setup>
// Les trois etats d'un chargement depuis l'API, distincts du contenu : en cours, en erreur
// (message clair et bouton pour relancer) et vide. Le contenu (slot) ne s'affiche qu'une fois
// les donnees chargees et non vides.
defineProps({
  loading: { type: Boolean, default: false },
  error: { type: String, default: '' },
  empty: { type: Boolean, default: false },
  loadingText: { type: String, default: 'Chargement…' },
  emptyText: { type: String, default: 'Aucune donnée.' }
})
defineEmits(['retry'])
</script>

<style scoped>
.load-status {
  padding: 10px 0;
}
.load-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
</style>
