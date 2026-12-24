#!/usr/bin/env bash
# Real sync servers in containers, for the tests that talk to one (docs/sync.md, Testing):
#
#   scripts/dav-servers.sh start [radicale|nextcloud|baikal…]   # all of them by default
#   scripts/dav-servers.sh test                                 # the tests, against those running
#   scripts/dav-servers.sh stop
#
# Every server has the user tester / sesame-test and listens on 127.0.0.1 only. Needs docker, or
# podman under that name. CI runs this whenever core:dav or a syncing app changes.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"

NEXTCLOUD=docker.io/library/nextcloud:34-apache@sha256:36d602920e7bea51b323869acfd1ea0293d9813b15496eab8ccbcb5ff21ae441
RADICALE=docker.io/tomsquest/docker-radicale@sha256:f3a1149ecdab6248000df262599ffa4d80444ef2190eb07e2c917501b4296fa3
PHP=docker.io/library/php:8.4-apache@sha256:1811802e779f3f1926156ff8d1b299437cc161cd8272c2db0144bb79273fcff9
BAIKAL_VERSION=0.13.1
BAIKAL_SHA256=c24875733394dcf4f2f95bb18dac0e9eacc4392082e1960f08122c18304ccd56

USERNAME=tester
PASSWORD=sesame-test
ALL=(radicale nextcloud baikal)

declare -A URL=(
    [radicale]=http://127.0.0.1:5232
    [nextcloud]=http://127.0.0.1:8081
    [baikal]=http://127.0.0.1:8082
)

running() { [ -n "$(docker ps -q --filter "name=^tessera-$1\$")" ]; }

# wait_for <server> <path> <expected status>
wait_for() {
    local code=
    for _ in $(seq 60); do
        code=$(curl -s -o /dev/null -w '%{http_code}' -X PROPFIND -H 'Depth: 0' -u "$USERNAME:$PASSWORD" ${4:-} "${URL[$1]}$2" || true)
        if [ "$code" = "$3" ]; then echo "$1: ready at ${URL[$1]}"; return; fi
        sleep 1
    done
    echo "$1: PROPFIND $2 still answers $code" >&2
    docker logs --tail 40 "tessera-$1" >&2
    exit 1
}

start_radicale() {
    docker run -d --name tessera-radicale -p 127.0.0.1:5232:5232 --entrypoint sh "$RADICALE" -c "
        echo '$USERNAME:$PASSWORD' > /tmp/users
        exec /venv/bin/radicale --server-hosts 0.0.0.0:5232 --storage-filesystem-folder /tmp/collections \
            --auth-type htpasswd --auth-htpasswd-filename /tmp/users --auth-htpasswd-encryption plain" > /dev/null
    wait_for radicale / 207
}

start_nextcloud() {
    docker run -d --name tessera-nextcloud -p 127.0.0.1:8081:80 \
        -e SQLITE_DATABASE=nextcloud -e NEXTCLOUD_ADMIN_USER=admin -e NEXTCLOUD_ADMIN_PASSWORD="admin-$PASSWORD" \
        -e NEXTCLOUD_TRUSTED_DOMAINS=127.0.0.1 "$NEXTCLOUD" > /dev/null
    # Its Apache starts once the installation is done.
    for _ in $(seq 120); do
        if curl -fs "${URL[nextcloud]}/status.php" > /dev/null; then break; fi
        sleep 1
    done
    # Prints what it said only when it fails.
    occ() {
        local said
        said=$(docker exec -u www-data -e OC_PASS="$PASSWORD" tessera-nextcloud php occ "$@" 2>&1) || { echo "occ $*: $said" >&2; return 1; }
    }
    # It would look the password up online, and refuse it.
    occ app:disable password_policy
    occ user:add --password-from-env "$USERNAME"
    # Hundreds of requests from one address in a test are not an attack.
    occ config:system:set ratelimit.protection.enabled --type=boolean --value=false
    occ config:system:set auth.bruteforce.protection.enabled --type=boolean --value=false
    wait_for nextcloud /remote.php/dav/ 207
}

start_baikal() {
    local zip="${TMPDIR:-/tmp}/baikal-$BAIKAL_VERSION.zip"
    [ -f "$zip" ] || curl -fsSL -o "$zip" "https://github.com/sabre-io/Baikal/releases/download/$BAIKAL_VERSION/baikal-$BAIKAL_VERSION.zip"
    echo "$BAIKAL_SHA256  $zip" | sha256sum -c --quiet
    docker run -d --name tessera-baikal -p 127.0.0.1:8082:80 -e BAIKAL_AUTH="${BAIKAL_AUTH:-Basic}" \
        -e BAIKAL_VERSION="$BAIKAL_VERSION" -e USERNAME="$USERNAME" -e PASSWORD="$PASSWORD" "$PHP" > /dev/null
    docker cp "$zip" tessera-baikal:/tmp/baikal.zip
    docker exec -i tessera-baikal bash -euo pipefail > /dev/null << 'SETUP'
cd /var/www
php -r '$z = new PharData("/tmp/baikal.zip"); $z->extractTo("/var/www");'
cat > baikal/config/baikal.yaml << YAML
system:
    configured_version: $BAIKAL_VERSION
    timezone: UTC
    card_enabled: true
    cal_enabled: true
    dav_auth_type: $BAIKAL_AUTH
    admin_passwordhash: unused
    failed_access_message: 'user %u authentication failure for Baikal'
    auth_realm: BaikalDAV
    base_uri: ''
    invite_from: ''
database:
    backend: sqlite
    sqlite_file: /var/www/baikal/Specific/db/db.sqlite
    encryption_key: unused
YAML
php -r '
    $db = new PDO("sqlite:/var/www/baikal/Specific/db/db.sqlite");
    $db->setAttribute(PDO::ATTR_ERRMODE, PDO::ERRMODE_EXCEPTION);
    $db->exec(file_get_contents("/var/www/baikal/Core/Resources/Db/SQLite/db.sql"));
    [$u, $p] = [getenv("USERNAME"), getenv("PASSWORD")];
    $db->prepare("INSERT INTO users (username, digesta1) VALUES (?, ?)")->execute([$u, md5("$u:BaikalDAV:$p")]);
    $db->prepare("INSERT INTO principals (uri, email, displayname) VALUES (?, ?, ?)")->execute(["principals/$u", "$u@example.com", $u]);
    // Baikal makes both for a new user.
    $db->exec("INSERT INTO calendars (components) VALUES (\"VEVENT,VTODO\")");
    $db->prepare("INSERT INTO calendarinstances (calendarid, principaluri, access, displayname, uri) VALUES (1, ?, 1, ?, ?)")
        ->execute(["principals/$u", "Default calendar", "default"]);
    $db->prepare("INSERT INTO addressbooks (principaluri, displayname, uri) VALUES (?, ?, ?)")
        ->execute(["principals/$u", "Default Address Book", "default"]);
'
chown -R www-data:www-data baikal
rmdir html
ln -s baikal/html html
a2enmod -q rewrite
sed -i 's/AllowOverride None/AllowOverride All/' /etc/apache2/apache2.conf
apache2ctl graceful
SETUP
    wait_for baikal /dav.php/ 207 --anyauth
}

command=${1:-}
[ $# -gt 0 ] && shift
case "$command" in
    start)
        [ $# -gt 0 ] || set -- "${ALL[@]}"
        for server in "$@"; do
            [ -n "${URL[$server]:-}" ] || { echo "No server called $server (${ALL[*]})" >&2; exit 2; }
            running "$server" && { echo "$server: already running"; continue; }
            docker rm -f "tessera-$server" > /dev/null 2>&1 || true
            "start_$server"
        done
        ;;
    test)
        servers=
        for server in "${ALL[@]}"; do if running "$server"; then servers+="$server=${URL[$server]} "; fi; done
        [ -n "$servers" ] || { echo "Nothing is running: scripts/dav-servers.sh start" >&2; exit 1; }
        export DAV_TEST_SERVERS="${servers% }"
        echo "Testing against $DAV_TEST_SERVERS"
        gradle=(./gradlew)
        [ -n "${ANDROID_HOME:-}" ] || gradle=(nix develop -c ./gradlew)
        # One module at a time (the configuration cache ignores --no-parallel): the servers keep
        # everything in SQLite, which refuses writes at the same time.
        failed=()
        for m in core:dav apps:tasks apps:calendar apps:contacts apps:notes; do
            "${gradle[@]}" ":$m:testDebugUnitTest" --rerun --tests '*real server*' "$@" || failed+=("$m")
        done
        [ ${#failed[@]} -eq 0 ] || { echo "Failed: ${failed[*]}" >&2; exit 1; }
        ;;
    stop)
        for server in "${ALL[@]}"; do docker rm -f "tessera-$server" > /dev/null 2>&1 || true; done
        ;;
    *)
        sed -n '2,10s/^# \{0,1\}//p' "$0"
        exit 2
        ;;
esac
