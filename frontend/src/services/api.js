import axios from 'axios'
import { notifyMatchChanged } from '../matchEvents'

// Ports du backend : HTTP en LAN (http://<ip>), HTTPS via Tailscale
// (https://serveur-foyer.tail0af124.ts.net).
const PORT_BACKEND_HTTP = 8080
const PORT_BACKEND_HTTPS = 8380

// L'API suit le protocole de la page : une page HTTPS qui appelle une API HTTP est
// bloquee par le navigateur ("contenu mixte").
const API_BASE_URL = window.location.protocol === 'https:'
  ? `https://${window.location.hostname}:${PORT_BACKEND_HTTPS}/api`
  : `http://${window.location.hostname}:${PORT_BACKEND_HTTP}/api`
// Delai maximal d'une requete : au-dela, l'appel echoue avec un message clair au lieu de
// laisser l'ecran bloque indefiniment (serveur arrete, Wi-Fi instable...).
const TIMEOUT_MS = 20_000
// L'import Leaguepedia enchaine des dizaines de requetes lentes (et des nouveaux essais
// quand Leaguepedia limite le debit) : il lui faut bien plus de temps.
const IMPORT_TIMEOUT_MS = 20 * 60_000

const api = axios.create({
  baseURL: API_BASE_URL,
  timeout: TIMEOUT_MS
})

// Toute erreur d'appel est tracee dans la console avec l'appel et ses parametres, puis
// renvoyee telle quelle : chaque vue affiche son propre message (voir errorMessage).
api.interceptors.response.use(
  response => response,
  error => {
    const { method, url, params } = error.config ?? {}
    console.error(
      `[API] ${method?.toUpperCase() ?? '?'} ${url ?? '?'} a echoue :`,
      error.response ? `HTTP ${error.response.status}` : error.code ?? error.message,
      { params, reponse: error.response?.data }
    )
    return Promise.reject(error)
  }
)

/**
 * Message a afficher pour une erreur d'appel : celui du backend s'il en donne un, sinon une
 * explication selon la cause (delai depasse, serveur injoignable), sinon `fallback`.
 */
export function errorMessage(e, fallback = 'Une erreur est survenue.') {
  if (e?.response?.data?.error) {
    return e.response.data.error
  }
  if (e?.code === 'ECONNABORTED' || e?.code === 'ETIMEDOUT') {
    return `${fallback} Le serveur met trop de temps à répondre, réessaie dans un instant.`
  }
  if (e?.request && !e.response) {
    return `${fallback} Serveur injoignable : vérifie ta connexion ou que le backend est démarré.`
  }
  if (e?.response) {
    return `${fallback} (erreur ${e.response.status})`
  }
  return fallback
}

export function teamLogoUrl(teamId) {
  return `${API_BASE_URL}/teams/${teamId}/logo`
}

// Apres une ecriture sur un match, previent les vues qui en dependent (power ranking...)
function notifying(promise) {
  return promise.then(data => {
    notifyMatchChanged()
    return data
  })
}

export default {
  // Competitions
  getCompetitions: () => api.get('/competitions').then(r => r.data),
  // Competitions d'une saison, avec leur avancement (matchCount / playedCount)
  getCompetitionsBySeason: (season) => api.get('/competitions', { params: { season } }).then(r => r.data),
  getSeasons: () => api.get('/competitions/seasons').then(r => r.data),
  getCompetition: (id) => api.get(`/competitions/${id}`).then(r => r.data),
  // Competitions jouees par une equipe, avec les dates de son premier et dernier match (saisie des passages)
  getTeamCompetitions: (teamId) => api.get(`/competitions/played-by/${teamId}`).then(r => r.data),
  createCompetition: (payload) => api.post('/competitions', payload).then(r => r.data),
  updateCompetition: (id, payload) => api.put(`/competitions/${id}`, payload).then(r => r.data),
  // Refusee (409, message explicite) si la competition contient encore des matchs, phases ou transferts
  deleteCompetition: (id) => api.delete(`/competitions/${id}`),
  // Importe depuis Leaguepedia les championnats d'une saison (calendrier), les equipes et les effectifs
  importLeaguepediaSeason: (season) => api.post(`/import/leaguepedia/${season}`, null, { timeout: IMPORT_TIMEOUT_MS }).then(r => r.data),

  // Phases d'une competition (format) : la creation genere les matchs
  getStages: (competitionId) => api.get(`/competitions/${competitionId}/stages`).then(r => r.data),
  createStage: (competitionId, payload) => api.post(`/competitions/${competitionId}/stages`, payload).then(r => r.data),
  nextSwissRound: (stageId, date) => api.post(`/stages/${stageId}/next-round`, null, { params: { date } }).then(r => r.data),
  deleteStage: (stageId) => api.delete(`/stages/${stageId}`),

  // Equipes
  getTeams: () => api.get('/teams').then(r => r.data),
  getTeam: (id) => api.get(`/teams/${id}`).then(r => r.data),
  // Noms successifs de l'equipe (ex: SK Telecom T1 -> T1), du plus ancien au nom actuel
  getTeamNames: (id) => api.get(`/teams/${id}/names`).then(r => r.data),
  createTeam: (payload) => api.post('/teams', payload).then(r => r.data),
  updateTeam: (id, payload) => api.put(`/teams/${id}`, payload).then(r => r.data),
  deleteTeam: (id) => api.delete(`/teams/${id}`),

  // Joueurs (effectif actuel d'une equipe ou d'une saison passee, ou sans equipe)
  getAllPlayers: () => api.get('/players').then(r => r.data),
  getPlayer: (id) => api.get(`/players/${id}`).then(r => r.data),
  // season nul = effectif actuel
  getPlayers: (teamId, season = null) =>
    api.get(`/teams/${teamId}/players`, { params: season ? { season } : {} }).then(r => r.data),
  getRosterSeasons: (teamId) => api.get(`/teams/${teamId}/roster-seasons`).then(r => r.data),
  createPlayer: (teamId, payload) => api.post(`/teams/${teamId}/players`, payload).then(r => r.data),
  // Joueur sans equipe actuelle (retraite...)
  createFreePlayer: (payload) => api.post('/players', payload).then(r => r.data),
  // payload : { pseudo, nationality, position, startDate (facultatif), endDate }
  createFormerPlayer: (teamId, payload) => api.post(`/teams/${teamId}/former-players`, payload).then(r => r.data),
  updatePlayer: (id, payload) => api.put(`/players/${id}`, payload).then(r => r.data),
  deletePlayer: (id) => api.delete(`/players/${id}`),
  // payload : { teamId (nul = quitte son equipe), date }
  transferPlayer: (id, payload) => api.post(`/players/${id}/transfer`, payload).then(r => r.data),

  // Historique des equipes d'un joueur (passages), avec les resultats de chaque passage
  getPlayerStints: (playerId) => api.get(`/players/${playerId}/stints`).then(r => r.data),
  // Stats individuelles (carriere, par competition, saison, champion, adversaire), calculees cote backend
  getPlayerStats: (playerId) => api.get(`/players/${playerId}/stats`).then(r => r.data),
  addStint: (playerId, payload) => api.post(`/players/${playerId}/stints`, payload).then(r => r.data),
  updateStint: (id, payload) => api.put(`/stints/${id}`, payload).then(r => r.data),
  deleteStint: (id) => api.delete(`/stints/${id}`),

  // Matchs
  getMatchesByCompetition: (competitionId) =>
    api.get('/matches', { params: { competitionId } }).then(r => r.data),
  // from : ignore les matchs plus anciens (tournois historiques sans score)
  getScheduledMatches: (from) =>
    api.get('/matches', { params: { status: 'SCHEDULED', from } }).then(r => r.data),
  createMatch: (payload) => notifying(api.post('/matches', payload).then(r => r.data)),
  updateMatch: (id, payload) => notifying(api.put(`/matches/${id}`, payload).then(r => r.data)),
  getMatch: (id) => api.get(`/matches/${id}`).then(r => r.data),
  // Details facultatifs d'une serie : manches, champions, K/D/A, MVP
  getMatchDetails: (id) => api.get(`/matches/${id}/details`).then(r => r.data),
  // payload : { mvpPlayerId, games: [{ gameNumber, winnerTeamId, mvpPlayerId, players: [...] }] }
  saveMatchDetails: (id, payload) => notifying(api.put(`/matches/${id}/details`, payload).then(r => r.data)),
  deleteMatch: (id) => notifying(api.delete(`/matches/${id}`)),

  // Classement / tete-a-tete (calcules cote backend, jamais stockes)
  getStandings: (competitionId, groupId) =>
    api.get('/standings', { params: { competitionId, groupId } }).then(r => r.data),
  getHeadToHead: (competitionId, groupId) =>
    api.get('/head-to-head', { params: { competitionId, groupId } }).then(r => r.data),

  // Statistiques (picks/bans, MVP, KDA) : par competition, par saison, ou tout l'historique
  getStats: (params) => api.get('/stats', { params }).then(r => r.data),

  // Power ranking (Elo) d'une saison, recalcule cote backend a chaque appel
  getPowerRanking: (season) => api.get('/power-ranking', { params: { season } }).then(r => r.data),

  // Mercato : transferts des ligues suivies d'une saison (importes de Leaguepedia), du plus recent au plus ancien
  getTransfers: (season) => api.get('/transfers', { params: { season } }).then(r => r.data),
  getTransferSeasons: () => api.get('/transfers/seasons').then(r => r.data)
}
