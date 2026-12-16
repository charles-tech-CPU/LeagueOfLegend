-- Mercato : transferts de joueurs des ligues suivies, importes de Leaguepedia (table
-- RosterChanges) par l'import de saison. Une ligne = un joueur qui quitte une equipe et/ou en
-- rejoint une autre a une date donnee. Les equipes et le joueur sont relies a la base quand ils
-- y sont (sinon seul leur nom Leaguepedia est garde) ; league = code de la ligue suivie
-- concernee, competition = competition de la saison (nulle tant que son calendrier n'est pas publie).
-- IF NOT EXISTS : la prod peut deja avoir ete preparee a la main.
CREATE TABLE IF NOT EXISTS mercato_transfer (
    id              BIGSERIAL    PRIMARY KEY,
    source_key      VARCHAR(500),
    season          INT          NOT NULL,
    transfer_date   DATE         NOT NULL,
    player_id       BIGINT       REFERENCES player(id) ON DELETE SET NULL,
    player_name     VARCHAR(100) NOT NULL,
    position        VARCHAR(10),
    from_team_id    BIGINT       REFERENCES team(id) ON DELETE SET NULL,
    from_team_name  VARCHAR(150),
    to_team_id      BIGINT       REFERENCES team(id) ON DELETE SET NULL,
    to_team_name    VARCHAR(150),
    league          VARCHAR(20)  NOT NULL,
    competition_id  BIGINT       REFERENCES competition(id) ON DELETE SET NULL
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_mercato_transfer_source_key ON mercato_transfer(source_key);
CREATE INDEX IF NOT EXISTS idx_mercato_transfer_season ON mercato_transfer(season, transfer_date);
