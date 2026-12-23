-- Fail on legacy duplicates; resolve them by audited identity before retrying.
-- Do not alter V1 or silently merge/delete restaurant types and their associations.
ALTER TABLE restaurant_types ADD CONSTRAINT uk_restaurant_type_slug UNIQUE (slug);
