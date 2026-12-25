#!/usr/bin/env bash
set -euo pipefail

# Runs SQL scripts from this sql/ directory in order and tracks applied scripts
# in public.schema_migrations.
#
# By default, runs numbered upgrade scripts matching [0-9][0-9]_*.sql against
# the target database without --single-transaction (so CREATE INDEX CONCURRENTLY
# works). Hardcoded `\c <db>` lines are stripped so every script runs against
# the database passed via --db / -d instead of silently switching databases.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

DB_NAME="${PGDATABASE:-metrohero}"
DB_USER="${PGUSER:-postgres}"
DB_HOST="${PGHOST:-}"
DB_PORT="${PGPORT:-}"
DOCKER_CONTAINER=""
MODE="apply"
DRY_RUN=false
INCLUDE_ROUTINES=false
INCLUDE_SEED=false
MARK_FILE=""

usage() {
  cat <<'EOF'
Usage: ./sql/run_migrations.sh [options]

Options:
  -d, --db <name>             Target database name (default: $PGDATABASE or metrohero)
  -U, --user <user>           Database user (default: $PGUSER or postgres)
      --host <host>           Database host (bare-metal mode only)
  -p, --port <port>           Database port (bare-metal mode only)
      --docker [container]    Run via `docker exec -i` (default: metrohero-server-db-1)
      --include-routines      Also apply sql_routines.sql (fresh bare-metal DBs only)
      --include-seed          Also apply station_to_station_travel_time.sql
      --status                Show applied and pending scripts without modifying DB
      --dry-run               Print scripts that would be applied without executing
      --mark-applied <file>   Record an already-run script as applied (basename or path)
      --help                  Show this help message

Examples:
  # Check status on a bare-metal server
  sudo -u postgres ./sql/run_migrations.sh -d metrohero-dev --status

  # Preview and apply numbered migrations on a bare-metal server
  sudo -u postgres ./sql/run_migrations.sh -d metrohero --dry-run
  sudo -u postgres ./sql/run_migrations.sh -d metrohero

  # Apply migrations (and seed) to local Docker Compose Postgres
  ./sql/run_migrations.sh --docker --include-seed

  # Record scripts that were already applied manually
  sudo -u postgres ./sql/run_migrations.sh -d metrohero --mark-applied 01_insert_c11.sql

  # Pass DB password via PGPASSWORD (forwarded to docker exec when using --docker)
  read -rs PGPASSWORD && export PGPASSWORD
  ./sql/run_migrations.sh --host 127.0.0.1 -U postgres -d metrohero-dev --status
  ./sql/run_migrations.sh --host 127.0.0.1 -U postgres -d metrohero-dev
  unset PGPASSWORD
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    -d|--db)
      DB_NAME="$2"
      shift 2
      ;;
    -U|--user)
      DB_USER="$2"
      shift 2
      ;;
    --host)
      DB_HOST="$2"
      shift 2
      ;;
    -p|--port)
      DB_PORT="$2"
      shift 2
      ;;
    --docker)
      if [[ $# -ge 2 && "$2" != -* ]]; then
        DOCKER_CONTAINER="$2"
        shift 2
      else
        DOCKER_CONTAINER="metrohero-server-db-1"
        shift
      fi
      ;;
    --include-routines)
      INCLUDE_ROUTINES=true
      shift
      ;;
    --include-seed)
      INCLUDE_SEED=true
      shift
      ;;
    --status)
      MODE="status"
      shift
      ;;
    --dry-run)
      DRY_RUN=true
      shift
      ;;
    --mark-applied)
      MODE="mark"
      MARK_FILE="$(basename "$2")"
      shift 2
      ;;
    --help)
      usage
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      usage >&2
      exit 1
      ;;
  esac
done

PSQL_ARGS=(-v ON_ERROR_STOP=1 -U "$DB_USER" -d "$DB_NAME")
if [[ -n "$DOCKER_CONTAINER" ]]; then
  DOCKER_EXEC_ARGS=(-i)
  if [[ -n "${PGPASSWORD:-}" ]]; then
    # Forward PGPASSWORD by name so the value stays out of process arguments
    DOCKER_EXEC_ARGS+=(-e PGPASSWORD)
  fi
  run_psql() {
    docker exec "${DOCKER_EXEC_ARGS[@]}" "$DOCKER_CONTAINER" psql "${PSQL_ARGS[@]}" "$@"
  }
else
  if [[ -n "$DB_HOST" ]]; then
    PSQL_ARGS+=(-h "$DB_HOST")
  fi
  if [[ -n "$DB_PORT" ]]; then
    PSQL_ARGS+=(-p "$DB_PORT")
  fi
  run_psql() {
    psql "${PSQL_ARGS[@]}" "$@"
  }
fi

ensure_tracking_table() {
  run_psql -q <<'SQL'
CREATE TABLE IF NOT EXISTS public.schema_migrations (
  filename   text PRIMARY KEY,
  applied_at timestamptz NOT NULL DEFAULT now()
);
SQL
}

sql_escape() {
  printf "%s" "$1" | sed "s/'/''/g"
}

is_applied() {
  local filename="$1"
  local escaped
  escaped="$(sql_escape "$filename")"
  local result
  result="$(run_psql -tA -c "SELECT 1 FROM public.schema_migrations WHERE filename = '${escaped}';")"
  [[ "$result" == "1" ]]
}

record_applied() {
  local filename="$1"
  local escaped
  escaped="$(sql_escape "$filename")"
  run_psql -q -c "INSERT INTO public.schema_migrations (filename) VALUES ('${escaped}') ON CONFLICT (filename) DO NOTHING;"
}

collect_scripts() {
  SCRIPTS=()
  if $INCLUDE_ROUTINES && [[ -f "$SCRIPT_DIR/sql_routines.sql" ]]; then
    SCRIPTS+=("sql_routines.sql")
  fi
  if $INCLUDE_SEED && [[ -f "$SCRIPT_DIR/station_to_station_travel_time.sql" ]]; then
    SCRIPTS+=("station_to_station_travel_time.sql")
  fi

  local found=()
  shopt -s nullglob
  for path in "$SCRIPT_DIR"/[0-9][0-9]_*.sql; do
    found+=("$(basename "$path")")
  done
  shopt -u nullglob

  if [[ ${#found[@]} -gt 0 ]]; then
    IFS=$'\n' read -r -d '' -a sorted < <(printf '%s\n' "${found[@]}" | LC_ALL=C sort && printf '\0') || true
    SCRIPTS+=("${sorted[@]}")
  fi
}

if [[ "$MODE" == "mark" ]]; then
  if [[ ! -f "$SCRIPT_DIR/$MARK_FILE" ]]; then
    echo "Error: $SCRIPT_DIR/$MARK_FILE does not exist." >&2
    exit 1
  fi
  if $DRY_RUN; then
    echo "[dry-run] Would mark '$MARK_FILE' as applied on '$DB_NAME'."
    exit 0
  fi
  ensure_tracking_table
  record_applied "$MARK_FILE"
  echo "Marked '$MARK_FILE' as applied on '$DB_NAME'."
  exit 0
fi

if [[ ! -r "$SCRIPT_DIR" || ! -x "$SCRIPT_DIR" ]]; then
  echo "Error: current user '$(id -un)' does not have permission to list '$SCRIPT_DIR'." >&2
  echo "If running via 'sudo -u postgres' inside /root, either:" >&2
  echo "  - copy the sql/ directory to a readable path (e.g. /tmp/mh-sql) and run from there, or" >&2
  echo "  - run as a user that can read '$SCRIPT_DIR' using '--host 127.0.0.1'." >&2
  exit 1
fi

collect_scripts

if [[ ${#SCRIPTS[@]} -eq 0 ]]; then
  echo "No SQL scripts found in $SCRIPT_DIR."
  exit 0
fi

if [[ "$MODE" == "status" ]]; then
  echo "Database: $DB_NAME${DOCKER_CONTAINER:+ (docker: $DOCKER_CONTAINER)}"
  # Avoid creating schema_migrations on pure read-only check if it doesn't exist yet
  has_table="$(run_psql -tA -c "SELECT to_regclass('public.schema_migrations') IS NOT NULL;")"
  for script in "${SCRIPTS[@]}"; do
    if [[ "$has_table" == "t" ]] && is_applied "$script"; then
      echo "  [applied] $script"
    else
      echo "  [pending] $script"
    fi
  done
  exit 0
fi

# MODE == "apply"
echo "Target database: $DB_NAME${DOCKER_CONTAINER:+ (docker: $DOCKER_CONTAINER)}"
if $DRY_RUN; then
  has_table="$(run_psql -tA -c "SELECT to_regclass('public.schema_migrations') IS NOT NULL;" 2>/dev/null || echo "f")"
  for script in "${SCRIPTS[@]}"; do
    if [[ "$has_table" == "t" ]] && is_applied "$script"; then
      echo "  [skip]    $script (already applied)"
    else
      if grep -qE '^\\c[[:space:]]+' "$SCRIPT_DIR/$script"; then
        echo "  [would run] $script (stripping hardcoded \\c line)"
      else
        echo "  [would run] $script"
      fi
    fi
  done
  exit 0
fi

ensure_tracking_table

for script in "${SCRIPTS[@]}"; do
  if is_applied "$script"; then
    echo "  [skip]    $script (already applied)"
    continue
  fi

  script_path="$SCRIPT_DIR/$script"
  if grep -qE '^\\c[[:space:]]+' "$script_path"; then
    echo "  [apply]   $script (stripping hardcoded \\c line -> using -d $DB_NAME)"
    sed -E '/^\\c[[:space:]]+/d' "$script_path" | run_psql
  else
    echo "  [apply]   $script"
    run_psql < "$script_path"
  fi

  record_applied "$script"
  echo "  [done]    $script"
done

echo "All selected SQL scripts are up to date on '$DB_NAME'."
