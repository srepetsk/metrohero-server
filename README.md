# MetroHero Server

## Local Development Environment Setup

The setup instructions below assume that docker or docker desktop have already been installed and configured on your machine. Starting in the metrohero-server directory...

1. Follow instructions in Usage note 1 to obtain WMATA keys.

2. Create a `.env` file in the `metrohero-server` root directory (it is gitignored) with your WMATA API keys. `docker-compose.yml` passes these into the container via environment variables, overriding the `<populate>` placeholders in `application-dev.properties`:
	```env
	WMATA_PRODUCTION_APIKEY=your-primary-key
	WMATA_DEVELOPMENT_APIKEY=your-secondary-key
	```

3. Build the spring boot jar file:
	```
	mvn clean package
	```

4. Build the spring boot docker image:
	```
	docker build --tag=metrorailserver:1.0-SNAPSHOT .
	```

5. Spin up the spring boot image and postgres with docker compose (Docker Compose automatically loads the `.env` file from the `metrohero-server` directory):
	```
	docker compose up
	```
	Alternatively, you can pass the keys inline without a `.env` file:
	```
	WMATA_DEVELOPMENT_APIKEY=your-secondary-key WMATA_PRODUCTION_APIKEY=your-primary-key docker compose up
	```

6. Once postgres and spring boot have started (so Hibernate has created the tables), open another terminal and populate the `station_to_station_travel_time` table and apply any numbered scripts in `sql/`:
	```bash
	./sql/run_migrations.sh --docker --include-seed
	```
	See the [Database Scripts (`sql/`)](#database-scripts-sql) section below for details on each script and options.

7. Once step 4 is complete, restart docker compose to ensure changes are picked up:
	```
	docker compose restart
	```

Your local development metrohero server is now up and running. Debugging can be attached using port 5005. Usage notes 1, 2, 3, and 7 below still apply.

To connect a front-end for development, follow the instructions in the metrohero-webapp repository.

To apply new changes to the docker image run the following commands

1. Bring docker compose down:
	```
	docker compose down
	```

2. Build the spring boot jar file:
	```
	mvn clean package
	```

3. Build the spring boot docker image:
	```
	docker build --tag=metrorailserver:1.0-SNAPSHOT .
	```

4. Spin up the spring boot image and postgres with docker compose:
	```
	docker compose up
	```

## Server Setup

The setup instructions below are for Ubuntu 16.04. They may work for newer versions of Ubuntu or other Debian-based distros too, but some modifications of the commands provided may be required. YMMV.

1. Install Java 17 JRE:
	```
	sudo apt install openjdk-17-jre-headless
	```

2. Set the server timezone. The local server timezone will be used to calculate upcoming train departure times, so is important to set properly.
	```bash
	timedatectl set-timezone America/New_York
	```
   
3. Install PostgreSQL 14:
	```
	sudo add-apt-repository 'deb http://apt.postgresql.org/pub/repos/apt/ xenial-pgdg main'
	wget --quiet -O - https://www.postgresql.org/media/keys/ACCC4CF8.asc | sudo apt-key add -
	sudo apt update
	# NOTE: postgresql 10 specifically, and not a newer version, is currently a requirement
	sudo apt install postgresql-14
	```

4. Set `postgres` user's password to `postgres`:
    ```
    sudo su - postgres
    psql
    \password
    ```

5. Create a new, empty `metrohero` database:
    ```
    sudo su - postgres
    createdb metrohero
    ```

6. Create and load custom PostgreSQL routines:
    ```
    sudo su - postgres
    psql -f sql/sql_routines.sql
    ```

7. Create a folder, download, and unzip `metrohero-server` (the entire Git repo contents) inside of it. For example:
- wget https://github.com/srepetsk/metrohero-server/archive/refs/heads/develop.zip
- cd ~/dev/
- unzip -d metrohero-server metrohero-server-develop.zip

7. Edit `metrohero-server/src/main/resources/application.properties` and set the correct Postgres password

8. Symlink the properties and logging configuration files into the root directory of the project
- **Note**: It's useful to keep these outside the project 
	```
	cd metrohero-server
	ln -s ~/dev/application.properties .
	ln -s ~/dev/logback.xml .
	```

7. Run the Spring Boot application targeting the `Application` Java class. This will populate the `metrohero` database. Once the application is running, stop it and continue to the next step to continue setup. See the Usage section of this README if you need help starting the server.

8. Populate the `station_to_station_travel_time` table in the `metrohero` database
	```bash
	$ sudo su - postgresql
	$ psql -f sql/station_to_station_travel_time.sql
	```

9. Run any additional numbered scripts in the `sql` directory, in the order they are numbered (see [Database Scripts (`sql/`)](#database-scripts-sql) below).

10. Follow step 1 of the Usage section to populate your WMATA API keys

11. Get an SSL certificate for your installation. MetroHero will require a P12-format file with the private key and the public certificate available to the Java Spring application. This developer prefers LetsEncrypt, doing something like:

	`certbot certonly -d dcmetrohero.net --preferred-challenges dns --manual`

Note, that LetsEncrypt certificates are valid for 90 days and require fairly-frequent renewal.

12. Generate your combined P12 file: `pkcs12 -in /etc/letsencrypt/live/dcmetrohero.net/fullchain.pem -inkey /etc/letsencrypt/live/dcmetrohero.net/privkey.pem -export -out keystore.p12`

13. Launch the server inside `screen` so you can attach to it after-the-fact:
	```screen -U
	 mvn spring-boot:run -Dspring-boot.run.jvmArguments="-Xmx8g"
	```

## Database Scripts (`sql/`)

The `sql/` directory contains initialization, seed, and numbered upgrade scripts. This repo does not use Flyway or Liquibase; instead, [sql/run_migrations.sh](sql/run_migrations.sh) runs scripts in order and tracks what has already been applied in `public.schema_migrations`.

| Script | When to run | Notes |
| --- | --- | --- |
| `run_migrations.sh` | Fresh installs and upgrades | Runs numbered `[0-9][0-9]_*.sql` scripts in order, tracks applied scripts in `public.schema_migrations`, omits `--single-transaction` (so `CREATE INDEX CONCURRENTLY` works), and strips hardcoded `\c` lines so every script targets `-d <dbname>`. |
| `sql_routines.sql` | Before first app startup | Creates custom PostgreSQL functions, aggregates (uses `anycompatiblearray`, requires PostgreSQL 14+), and the `btree_gist` extension. Auto-loaded by Docker Compose on a fresh `pgdata` volume; pass `--include-routines` for bare-metal setup. |
| `station_to_station_travel_time.sql` | After first app startup | Seeds base station-to-station distance rows. Included with `--include-seed`. |
| `01_insert_c11.sql` | After `station_to_station_travel_time.sql` | Adds Potomac Yard (`C11`) distances and removes the old `C10_C12`/`C12_C10` rows. |
| `02_add_stst_index.sql` | After first app startup (and on existing installs) | Adds the covering index `idx_stst_dep_arr_time` on `station_to_station_trip` using `CREATE INDEX CONCURRENTLY IF NOT EXISTS`. Safe to re-run, must run outside a transaction block, and omits `\c` so it applies to whichever `-d <dbname>` you specify. |
| `03_add_train_departure_info_index.sql` | After first app startup (and on existing installs) | Adds the functional index `train_departure_info_departure_time_index` on `coalesce(observed_departure_time, scheduled_departure_time)` using `CREATE INDEX CONCURRENTLY IF NOT EXISTS` and runs `ANALYZE public.train_departure_info;` to avoid stale estimates/JIT overhead. Safe to re-run, must run outside a transaction block, and omits `\c`. |
| `update_postgres_10_to_14.sql` | Only when upgrading a PostgreSQL 10 DB to 14 | Replaces `array_accum(anyarray)` with `array_accum(anycompatiblearray)`. Not needed on fresh PostgreSQL 14+ installs. |

### Using `sql/run_migrations.sh`

Bare-metal server (replace `<dbname>` with e.g. `metrohero` or `metrohero-dev`):

```bash
# Fresh DB only, before first startup:
sudo -u postgres ./sql/run_migrations.sh -d <dbname> --include-routines --dry-run
sudo -u postgres ./sql/run_migrations.sh -d <dbname> --include-routines

# Check applied vs. pending scripts:
sudo -u postgres ./sql/run_migrations.sh -d <dbname> --status

# Apply pending numbered scripts (add --include-seed on a fresh DB):
sudo -u postgres ./sql/run_migrations.sh -d <dbname> --dry-run
sudo -u postgres ./sql/run_migrations.sh -d <dbname>

# If you already ran a script manually, record it without re-running:
sudo -u postgres ./sql/run_migrations.sh -d <dbname> --mark-applied 02_add_stst_index.sql
sudo -u postgres ./sql/run_migrations.sh -d <dbname> --mark-applied 03_add_train_departure_info_index.sql
```

Docker Compose (defaults to container `metrohero-server-db-1`, database `metrohero`):

```bash
./sql/run_migrations.sh --docker --status
./sql/run_migrations.sh --docker --include-seed
```

> **Note:** Running scripts manually with `psql -d <dbname> -f ...` still works, though `sql_routines.sql`, `station_to_station_travel_time.sql`, and `01_insert_c11.sql` contain `\c metrohero` on line 1 (which switches to `metrohero` if run directly against a differently named DB like `metrohero-dev`). `run_migrations.sh` strips hardcoded `\c` lines automatically so every script targets `-d <dbname>`.
>
> **Running from `/root`:** If the repo lives under `/root`, `sudo -u postgres` cannot list `sql/` (the script exits with a permission error), and running as `root` over the local Unix socket fails with `Peer authentication failed for user "postgres"`. Either:
> - **Use TCP password auth as `root`:** `./sql/run_migrations.sh --host 127.0.0.1 -U postgres -d <dbname> --status`
>   - To avoid repeated password prompts (without saving the password to shell history), export `PGPASSWORD` for the session (it is read natively by `psql` and forwarded by name to `docker exec -e PGPASSWORD` in `--docker` mode):
>     ```bash
>     read -rs PGPASSWORD && export PGPASSWORD
>     ./sql/run_migrations.sh --host 127.0.0.1 -U postgres -d <dbname> --status
>     ./sql/run_migrations.sh --host 127.0.0.1 -U postgres -d <dbname>
>     unset PGPASSWORD
>     ```
> - **Copy `sql/` to a readable path and run as `postgres` (peer auth):**
>   ```bash
>   cp -r sql /tmp/mh-sql
>   sudo -u postgres /tmp/mh-sql/run_migrations.sh -d <dbname> --status
>   ```
>   Remove `/tmp/mh-sql` when finished. Note that `--status` is already read-only (no need to combine with `--dry-run`).

## Usage

1. Replace the values for the `wmata.production.apikey` and `wmata.development.apikey` properties in src/main/resources/application.properties with your own API keys from WMATA. If you're already logged into developer.wmata.com, [click here](https://developer.wmata.com/developer), then copy the value for your "Primary key" into `wmata.production.apikey` and your "Secondary key" into `wmata.development.apikey`. If you have not yet been issued API keys from WMATA, [start here](https://developer.wmata.com/signup).
2. If you want any of the features powered by Twitter to work, replace the values for the `oauth.consumerKey`, `oauth.consumerSecret`, `oauth.accessToken`, and `oauth.accessTokenSecret` properties in src/main/resources/twitter4j.properties with your own credentials from Twitter. If you're already logged into developer.twitter.com and already have already created a Standalone App, go to the 'Keys and tokens' section of that app to generate an access token and secret. If you have not yet created a Twitter Developer account, [start here](https://developer.twitter.com/en/portal/petition/essential/basic-info).
3. The server is configured for debug mode by default. You can control this with the `developmentmode` property in src/main/resources/application.properties. Stay in this mode during development, and toggle it off in your production environment.
4. You should probably replace the self-signed cert `metrohero.jks` located in the root project directory with an actual cert from an actual authority. The provided self-signed cert should be sufficient for development purposes if you ignore any SSL warnings from your browser when trying to actually connect to the server, but it is not appropriate to use in production. A website like [SSL for Free](https://www.sslforfree.com/) might be a good place to start.
5. If you're using IntelliJ or another fully-featured IDE, you can use the autoconfigured Spring configuration (targeting the `Application` Java class) to start the server for development purposes, otherwise you can use `sudo mvn spring-boot:run -Dspring-boot.run.jvmArguments="-Xmx16g"`, e.g. in a production environment.
6. If you're running the server locally, navigate to https://localhost:9443/ to start using the webapp with it connected to your server.
7. If the logs are a little too noisy for your use case, e.g. in production, consider setting the `logging.level.com.jamespizzurro.metrorailserver` property in src/main/resources/application.properties to WARN instead of INFO, or set it to DEBUG to get even more log output for debugging purposes.

## Adding a new infill station
When adding a new infill Metrorail station, such as Potomac Yard, there are a number of files that need to be updated.

Beginning with the Webapp frontend:
* Use [Rail Station Information](https://api.wmata.com/Rail.svc/json/jStationInfo?StationCode=C11) API endpoint in order to grab the info block about the new station(s). This will include Lat/Long, address, and other information needed for MetroHero.
* `src/{blue,yellow,silver,red,green,orange}_stations.json`
	* Edit the relevant file(s). If a station is used by multiple lines, all files should be updated
	* Use the WMATA Rail Station Information API endpoint to populate this
* src/components/Line.js
	* For an infill station, the station links on either side may need to be updated; for instance, links from C10 to C12 need to be split and modified so C10-C11 and C11-C12, rather than C10-C12, for a C11 infill station
* src/stores/LineStore.js
* src/stores/MareyDiagramStore.js

Server repo:
* src/main/resources/stations.csv
	* Add the new station to the list, along with names that the station is referenced as
* src/main/resources/StandardRoutes.json
  * For each station platform track circuit, set the station code (i.e. "C11") to associate the two
* src/main/resources/station_durations.csv
  * Use [WMATA Trip Planner](https://wmata.com) to determine the time in minutes between the new station and its left and right pairs. Insert this, using the station codes as columns 1 and 2, as the 3rd column

## Station location track circuits
(Look for the track circuits of 600' length)

* C10-C1: 1010
* C11-C1: 3493
* C12-C1: 976

* C10-C2: 1204
* C11-C2: 3512
* C12-C2: 1170

## Configure length of train tracking history
By default, MetroHero will attmept to store up to 24 months of historical train location data. This configuration can be found in `src/main/java/com/jamespizzurro/metrorailserver/repository/TrainStatusRepository.java`, and adjusted up or down as appropriate for your environment. A lower history setting is likely more appropriate for a dev, rather than a production, environment.

## Handling Route Changes
When a Metrorail line's route changes (e.g. Yellow Line extension to Greenbelt), the following updates are required:

1. **Update Station Lists (Webapp):**
   - Edit the relevant `src/<color>_stations.json` file(s) in the `metrohero-webapp` repository.
   - Ensure the station order reflects the new route and that `LineCode` properties are updated for all affected stations.

2. **Update Standard Routes:**
   - Use the WMATA Standard Routes API (https://developer.wmata.com/) to fetch the latest track circuit sequences.
   - Update `src/main/resources/StandardRoutes.json` in the `metrohero-server` repository with the response data.
   - Update `src/standard-routes.json` in the `metrohero-webapp` repository with the same data.

## Deploying MetroHero
* Download source of MetroHero-Server from Github (will be a zip)
* Download the built artifacts of MetroHero-Webapp (will be a zip)
* Upload both to the MH server, i.e. into ~/dev
* Unzip the metrohero-server folder first into i.e. `~/dev/metrohero-server/`
	```bash
	metrohero@metrohero-dev:~/dev# ls metrohero-server
	LICENSE  README.md  docker-compose.yml  dockerfile  docs  metrohero.jks  metrohero.p12  pom.xml  server.crt  sql  src
	```
* Unzip the metrohero-webapp zip into the webapp directory in the Server repository
	```bash
	metroher@metrohero-dev:~/dev# unzip -d metrohero-server/src/main/webapp/ metrohero-webapp.zip
	Archive:  metrohero-webapp.zip
	replace metrohero-server/src/main/webapp/fonts/metrohero.eot? [y]es, [n]o, [A]ll, [N]one, [r]ename: A
	```
* `cd` into the `metrohero-server` folder and symlink in some configuration items
	```bash
	ln -s ~/dev/application.properties ~/dev/metrohero-server/src/main/resources/
	ln -s ~/dev/logback.xml ~/dev/metrohero-server/src/main/resources/
	ln -s ~/server/prod/keystore.p12 .
	```

* Start up the server
	`./startServer.sh`