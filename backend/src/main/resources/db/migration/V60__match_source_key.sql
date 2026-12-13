-- Match d'origine d'un import (ex: "leaguepedia:LEC/2027 Season/Winter Season_Week 1_1"), nul si
-- saisi a la main : l'import de saison depuis l'appli (bouton "Importer depuis Leaguepedia")
-- s'en sert pour ne jamais creer deux fois le meme match et suivre les changements d'horaire.
ALTER TABLE match ADD COLUMN source_key VARCHAR(255);
CREATE UNIQUE INDEX uq_match_source_key ON match(source_key);
