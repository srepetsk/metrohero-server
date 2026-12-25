-- Adds a functional index on train_departure_info to avoid full table scans
-- in TrainDepartureService queries that filter on
-- coalesce(observed_departure_time, scheduled_departure_time) (including the
-- updateTrainDepartureInfo() cache refresh that runs every 5 seconds).
--
-- Also runs ANALYZE so PostgreSQL collects statistics on the new expression
-- index (preventing stale row estimates that can trigger unnecessary JIT
-- compilation).
--
-- Intentionally omits `\c metrohero` so it runs against whichever database you
-- target with `-d`. Must be run outside a transaction block (do not pass -1 /
-- --single-transaction), e.g.:
--   psql -U postgres -d metrohero -f sql/03_add_train_departure_info_index.sql
--   psql -U postgres -d metrohero-dev -f sql/03_add_train_departure_info_index.sql
CREATE INDEX CONCURRENTLY IF NOT EXISTS train_departure_info_departure_time_index
  ON public.train_departure_info (coalesce(observed_departure_time, scheduled_departure_time));

ANALYZE public.train_departure_info;
