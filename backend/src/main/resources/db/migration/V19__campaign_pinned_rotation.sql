-- Fixadas: quantas entram em cada rodada (dentro do total, em rodízio) e a cada quantas rodadas aparecem.
ALTER TABLE campaigns
    ADD COLUMN pinned_per_run    integer NOT NULL DEFAULT 2 CHECK (pinned_per_run BETWEEN 1 AND 100),
    ADD COLUMN pinned_every_runs integer NOT NULL DEFAULT 1 CHECK (pinned_every_runs BETWEEN 1 AND 100);
