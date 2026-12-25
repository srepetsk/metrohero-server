-- Adds a covering composite index on station_to_station_trip to avoid full
-- table scans in getRecentAverageTripDuration() and getMedianTripDuration().
-- Requires PostgreSQL 11+ (PostgreSQL 14+ recommended).
--
-- Intentionally omits `\c metrohero` so it runs against whichever database you
-- target with `-d`. Must be run outside a transaction block (do not pass -1 /
-- --single-transaction), e.g.:
--   psql -U postgres -d metrohero -f sql/02_add_stst_index.sql
--   psql -U postgres -d metrohero-dev -f sql/02_add_stst_index.sql
CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_stst_dep_arr_time
  ON public.station_to_station_trip (departing_station_code, arriving_station_code, departing_time DESC)
  INCLUDE (trip_duration);
