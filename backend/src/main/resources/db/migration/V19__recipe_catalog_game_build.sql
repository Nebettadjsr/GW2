-- Game build number (GET /v2/build) under which the recipe details were last published completely.
-- The periodic safe recipe sync reloads all details once when the current build differs from it.
-- NULL means none stored (existing rows, imported snapshots): the next periodic run reloads once.
ALTER TABLE recipe_catalog_publication
    ADD COLUMN game_build INTEGER;
