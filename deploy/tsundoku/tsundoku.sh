#!/usr/bin/env bash
# tsundoku.sh: install, upgrade, back up and uninstall Tsundoku with Docker Compose.
#
#   ./tsundoku.sh install   [--dir DIR] [--port N] [--library PATH]... [--writable]
#                           [--image REF | --image-file FILE] [--origin URL]... [--yes]
#   ./tsundoku.sh upgrade   [--dir DIR] [--image REF | --image-file FILE]
#   ./tsundoku.sh backup    [--dir DIR]
#   ./tsundoku.sh start     [--dir DIR] [--image-file FILE]
#   ./tsundoku.sh status    [--dir DIR]
#   ./tsundoku.sh uninstall [--dir DIR] [--purge] [--yes]
#
# What it never does: change or delete anything in your library folders. They are mounted
# read-only unless you pass --writable (needed only if you want Tsundoku to write metadata or
# covers into the book files).
set -euo pipefail

VERSION_OF_SCRIPT=1
DEFAULT_IMAGE=""          # set when Tsundoku has a public image; until then use --image or --image-file
HEALTH_WAIT=600           # the first start after an upgrade runs database migrations
KEEP_BACKUPS=5

die() { echo "tsundoku: $*" >&2; exit 1; }
say() { echo "tsundoku: $*"; }
usage() { sed -n '2,14p' "$0" | sed 's/^# \{0,1\}//'; exit 2; }

CMD=${1:-}; [ -n "$CMD" ] || usage; shift
DIR="" PORT=6060 IMAGE="" IMAGE_FILE="" WRITABLE=0 YES=0 PURGE=0
LIBS=() ORIGINS=()
while [ $# -gt 0 ]; do
  case "$1" in
    --dir) DIR=$2; shift 2 ;;
    --port) PORT=$2; shift 2 ;;
    --library) LIBS+=("$2"); shift 2 ;;
    --writable) WRITABLE=1; shift ;;
    --image) IMAGE=$2; shift 2 ;;
    --image-file) IMAGE_FILE=$2; shift 2 ;;
    --origin) ORIGINS+=("$2"); shift 2 ;;
    --purge) PURGE=1; shift ;;
    --yes|-y) YES=1; shift ;;
    -h|--help) usage ;;
    *) die "unknown option $1 (try --help)" ;;
  esac
done
if [ -z "$DIR" ]; then
  if [ "$(id -u)" = 0 ]; then DIR=/opt/tsundoku; else DIR=$HOME/tsundoku; fi
fi

ask() {  # ask "question" default -> answer on stdout
  local a
  if [ "$YES" = 1 ] || [ ! -t 0 ]; then echo "$2"; return; fi
  read -r -p "$1 [$2]: " a </dev/tty || true
  echo "${a:-$2}"
}
confirm() {  # confirm "question" -> 0 if yes
  local a
  [ "$YES" = 1 ] && return 0
  [ -t 0 ] || die "$1: answer needed; run in a terminal or pass --yes"
  read -r -p "$1 [y/N]: " a </dev/tty || true
  [ "$a" = y ] || [ "$a" = Y ] || [ "$a" = yes ]
}

need_docker() {
  command -v docker >/dev/null || die "Docker is not installed (https://docs.docker.com/engine/install/)"
  docker compose version >/dev/null 2>&1 || die "Docker Compose v2 is missing (the 'docker compose' plugin)"
  docker info >/dev/null 2>&1 || die "cannot talk to Docker: run as root or as a user in the docker group"
}
compose() { docker compose --project-directory "$DIR" -f "$DIR/docker-compose.yml" -f "$DIR/compose.libraries.yml" "$@"; }
env_value() { sed -n "s/^$1=//p" "$DIR/.env" | head -1; }
set_env() {  # set_env KEY VALUE (in .env, keeping its mode)
  local tmp; tmp=$(mktemp "$DIR/.env.XXXXXX")
  grep -v "^$1=" "$DIR/.env" > "$tmp" || true
  echo "$1=$2" >> "$tmp"
  chmod 600 "$tmp"; mv "$tmp" "$DIR/.env"
}
installed() { [ -f "$DIR/.env" ] && [ -f "$DIR/docker-compose.yml" ]; }
local_tz() {
  local tz
  tz=$(timedatectl show -p Timezone --value 2>/dev/null || true)
  [ -n "$tz" ] || tz=$(cat /etc/timezone 2>/dev/null || true)
  [ -n "$tz" ] || tz=$(readlink /etc/localtime 2>/dev/null | sed -n 's#.*/zoneinfo/##p')
  echo "${tz:-Etc/UTC}"
}
random_secret() { od -An -N24 -tx1 /dev/urandom | tr -d ' \n'; }
host_ip() { ip -4 route get 1.1.1.1 2>/dev/null | awk '{for(i=1;i<NF;i++) if($i=="src"){print $(i+1); exit}}'; }

load_image() {  # sets IMAGE from --image-file or --image, else keeps the installed one
  if [ -n "$IMAGE_FILE" ]; then
    [ -r "$IMAGE_FILE" ] || die "cannot read $IMAGE_FILE"
    say "loading the image from $IMAGE_FILE"
    local out; out=$(docker load -i "$IMAGE_FILE")
    IMAGE=$(echo "$out" | sed -n 's/^Loaded image: //p' | tail -1)
    [ -n "$IMAGE" ] || die "the file holds no tagged image"
  elif [ -n "$IMAGE" ]; then
    say "downloading $IMAGE"
    if ! docker pull -q "$IMAGE" >/dev/null; then
      # an image loaded earlier, or built here, needs no download
      if ! docker image inspect "$IMAGE" >/dev/null 2>&1; then
        case $IMAGE in
          ghcr.io/*) die "could not download $IMAGE. The package is private: log in first with 'docker login ghcr.io -u <your GitHub username>' (see README, 'Getting the image')" ;;
          *) die "could not download $IMAGE" ;;
        esac
      fi
      say "using the copy of $IMAGE already on this machine"
    fi
  fi
}
image_version() { docker image inspect -f '{{index .Config.Labels "org.opencontainers.image.version"}}' "$1" 2>/dev/null || echo unknown; }

wait_healthy() {
  local i status ctr
  for i in $(seq 1 $((HEALTH_WAIT / 10))); do
    ctr=$(compose ps -q tsundoku 2>/dev/null || true)
    status=$( [ -n "$ctr" ] && docker inspect -f '{{.State.Health.Status}}' "$ctr" 2>/dev/null || echo missing)
    [ "$status" = healthy ] && return 0
    [ "$status" = unhealthy ] && break
    sleep 10
  done
  say "Tsundoku did not become healthy (last status: $status); its log: docker logs $(env_value TSUNDOKU_NAME)"
  return 1
}

backup() {  # backup [label] -> path of the new backup on stdout
  local label=${1:-manual} stamp file db
  stamp=$(date +%Y%m%d-%H%M%S)
  install -d -m 700 "$DIR/backups"
  file="$DIR/backups/tsundoku-$label-$stamp.tar.gz"
  db=$(compose ps -q mariadb)
  [ -n "$db" ] || die "the database is not running; start it with: docker compose --project-directory $DIR up -d"
  docker exec -e MYSQL_PWD="$(env_value DB_PASSWORD)" "$db" \
    mariadb-dump -utsundoku --single-transaction --routines --triggers tsundoku > "$DIR/backups/.database.sql"
  tail -n 1 "$DIR/backups/.database.sql" | grep -q "Dump completed" || { rm -f "$DIR/backups/.database.sql"; die "database dump incomplete"; }
  grep -q 'CREATE TABLE `book`' "$DIR/backups/.database.sql" || { rm -f "$DIR/backups/.database.sql"; die "database dump has no book table"; }
  # the app's own folder (covers, settings files), not the books: those stay where they are
  tar -C "$DIR" -czf "$file.tmp" --transform 's#^backups/.database.sql#database.sql#' backups/.database.sql data .env
  rm -f "$DIR/backups/.database.sql"
  chmod 600 "$file.tmp"; mv "$file.tmp" "$file"
  ls -1t "$DIR"/backups/tsundoku-*.tar.gz 2>/dev/null | tail -n +$((KEEP_BACKUPS + 1)) | xargs -r rm -f
  echo "$file"
}

restore_database() {  # restore_database BACKUP
  # root over the container's local socket: the image's root account accepts that without a
  # password, while a password login as root is refused (found in the rollback test, 11-28)
  local db; db=$(compose ps -q mariadb)
  printf 'DROP DATABASE tsundoku; CREATE DATABASE tsundoku;\n' | docker exec -i "$db" mariadb -uroot
  tar -xzOf "$1" database.sql | docker exec -i "$db" mariadb -uroot tsundoku
}

lib_name() { basename "$1" | tr -c 'A-Za-z0-9._\n-' '_'; }

write_libraries() {  # compose.libraries.yml from LIBS
  local f="$DIR/compose.libraries.yml" mode=ro lib name
  [ "$WRITABLE" = 1 ] && mode=rw
  {
    echo "# Library folders, written by tsundoku.sh install. Mounted $mode."
    echo "services:"
    echo "  tsundoku:"
    echo "    volumes:"
    if [ ${#LIBS[@]} -eq 0 ]; then echo "      - ./library:/books/library"; fi
    for lib in "${LIBS[@]}"; do
      name=$(lib_name "$lib")
      echo "      - \"$lib:/books/$name:$mode\""
    done
  } > "$f"
}

cmd_install() {
  need_docker
  installed && die "already installed in $DIR (use upgrade, or uninstall first)"
  [ -n "$IMAGE" ] || [ -n "$IMAGE_FILE" ] || IMAGE=$DEFAULT_IMAGE
  [ -n "$IMAGE" ] || [ -n "$IMAGE_FILE" ] || die "say which image to install: --image REF or --image-file FILE"
  if [ ${#LIBS[@]} -eq 0 ]; then
    local l; l=$(ask "Folder with your books (empty: start with an empty library)" "")
    [ -n "$l" ] && LIBS+=("$l")
  fi
  local lib i names=" " name
  for i in "${!LIBS[@]}"; do
    [ -d "${LIBS[i]}" ] || die "library folder not found: ${LIBS[i]}"
    LIBS[i]=$(cd "${LIBS[i]}" && pwd -P)
    # uninstall --purge deletes $DIR, so no library may live inside it
    case "${LIBS[i]}/" in "$(realpath -m "$DIR")/"*) die "a library folder cannot be inside $DIR" ;; esac
    name=$(lib_name "${LIBS[i]}")
    case "$names" in *" $name "*) die "two library folders are both called $name; rename one or pick their parent" ;; esac
    names="$names$name "
  done
  PORT=$(ask "Port for the web page" "$PORT")
  local uid gid
  if [ ${#LIBS[@]} -gt 0 ]; then uid=$(stat -c %u "${LIBS[0]}"); gid=$(stat -c %g "${LIBS[0]}"); else uid=$(id -u); gid=$(id -g); fi
  [ "$uid" = 0 ] && uid=1000 && gid=1000
  local ip origins; ip=$(host_ip)
  origins="http://localhost:$PORT"
  [ -n "$ip" ] && origins="$origins,http://$ip:$PORT"
  origins="$origins,http://$(hostname):$PORT"
  for i in "${ORIGINS[@]}"; do origins="$origins,$i"; done

  echo
  say "about to install:"
  echo "  folder        $DIR"
  echo "  web page      http://${ip:-localhost}:$PORT"
  echo "  image         ${IMAGE_FILE:-$IMAGE}"
  if [ ${#LIBS[@]} -eq 0 ]; then echo "  library       $DIR/library (empty)"; fi
  for lib in "${LIBS[@]}"; do echo "  library       $lib ($([ "$WRITABLE" = 1 ] && echo "read-write" || echo "read-only"))"; done
  echo "  runs as       uid $uid, gid $gid (owner of the first library folder)"
  confirm "Go ahead?" || die "nothing changed"

  install -d -m 755 "$DIR" "$DIR/data" "$DIR/bookdrop" "$DIR/database"
  [ ${#LIBS[@]} -eq 0 ] && install -d -m 755 "$DIR/library"
  chown "$uid:$gid" "$DIR/data" "$DIR/bookdrop" "$DIR/database" 2>/dev/null || true
  cp "$(dirname "$0")/docker-compose.yml" "$DIR/docker-compose.yml"
  [ "$(cd "$(dirname "$0")" && pwd -P)" = "$(cd "$DIR" && pwd -P)" ] || cp "$0" "$DIR/tsundoku.sh"
  write_libraries
  load_image
  # Tsundoku runs as $uid:$gid; a library it cannot read shows up as an empty library
  for lib in "${LIBS[@]}"; do
    docker run --rm --entrypoint sh --user "$uid:$gid" -v "$lib:/l:ro" "$IMAGE" -c 'ls /l >/dev/null' 2>/dev/null \
      || die "Tsundoku (uid $uid, gid $gid) cannot read $lib; give that user read access, or install as the folder's owner"
  done
  umask 077
  cat > "$DIR/.env" <<EOF
# Written by tsundoku.sh install on $(date -Iseconds). Keep this file private: it holds the
# database passwords.
TSUNDOKU_IMAGE=$IMAGE
TSUNDOKU_NAME=tsundoku
TSUNDOKU_PORT=$PORT
TSUNDOKU_UID=$uid
TSUNDOKU_GID=$gid
TZ=$(local_tz)
ALLOWED_ORIGINS=$origins
DB_PASSWORD=$(random_secret)
DB_ROOT_PASSWORD=$(random_secret)
EOF
  umask 022
  say "starting (the first start takes a minute or two)"
  compose up -d
  wait_healthy || die "installed in $DIR but not healthy yet; see the log above"
  say "ready: open http://${ip:-localhost}:$PORT and create the admin account."
  say "your books: add a library in Settings > Libraries and pick a folder under /books."
}

cmd_upgrade() {
  need_docker
  installed || die "not installed in $DIR"
  local old_image old_id new_id file
  old_image=$(env_value TSUNDOKU_IMAGE)
  old_id=$(docker image inspect -f '{{.Id}}' "$old_image" 2>/dev/null || true)
  [ -n "$IMAGE" ] || [ -n "$IMAGE_FILE" ] || IMAGE=$old_image
  load_image
  new_id=$(docker image inspect -f '{{.Id}}' "$IMAGE" 2>/dev/null || true)
  [ -n "$new_id" ] || die "no image $IMAGE"
  if [ "$new_id" = "$old_id" ]; then say "already running $(image_version "$IMAGE")"; return 0; fi
  say "upgrading $(image_version "$old_id") to $(image_version "$new_id")"
  file=$(backup before-upgrade)
  say "backup: $file"
  [ -n "$old_id" ] && docker tag "$old_id" tsundoku-local:previous
  set_env TSUNDOKU_IMAGE "$IMAGE"
  compose up -d tsundoku
  if wait_healthy; then say "upgraded to $(image_version "$new_id")"; return 0; fi
  [ -n "$old_id" ] || die "upgrade failed and the previous image is gone; backup: $file"
  say "rolling back"
  compose stop tsundoku
  restore_database "$file"
  set_env TSUNDOKU_IMAGE tsundoku-local:previous
  compose up -d tsundoku
  wait_healthy && die "upgrade failed; back on $(image_version "$old_id"). Please send us the log above."
  die "upgrade failed and so did the rollback; your backup is $file"
}

cmd_backup() {
  need_docker
  installed || die "not installed in $DIR"
  say "backup: $(backup manual)"
}

cmd_start() {  # after an uninstall that kept the folder, or a stop by hand
  need_docker
  installed || die "not installed in $DIR"
  IMAGE=$(env_value TSUNDOKU_IMAGE)
  docker image inspect "$IMAGE" >/dev/null 2>&1 || [ -n "$IMAGE_FILE" ] || load_image
  [ -n "$IMAGE_FILE" ] && load_image && set_env TSUNDOKU_IMAGE "$IMAGE"
  compose up -d
  wait_healthy && say "running $(image_version "$IMAGE")"
}

cmd_status() {
  need_docker
  installed || die "not installed in $DIR"
  local ctr; ctr=$(compose ps -q tsundoku || true)
  echo "folder   $DIR"
  echo "image    $(env_value TSUNDOKU_IMAGE) ($(image_version "$(env_value TSUNDOKU_IMAGE)"))"
  echo "state    $([ -n "$ctr" ] && docker inspect -f '{{.State.Status}} {{.State.Health.Status}}' "$ctr" || echo stopped)"
  echo "backups  $(ls -1 "$DIR"/backups/tsundoku-*.tar.gz 2>/dev/null | wc -l) in $DIR/backups"
}

cmd_uninstall() {
  need_docker
  installed || die "not installed in $DIR"
  local image; image=$(env_value TSUNDOKU_IMAGE)
  echo
  say "uninstall will stop and remove:"
  echo "  containers    $(env_value TSUNDOKU_NAME), $(env_value TSUNDOKU_NAME)-db, and their network"
  if [ "$PURGE" = 1 ]; then
    echo "  image         $image"
    echo "  and DELETE this folder with everything in it (database, settings, covers, backups):"
    du -sh "$DIR"/* "$DIR"/.env 2>/dev/null | sed 's/^/    /'
  else
    echo "  It keeps $DIR (database, settings, backups) and the image; add --purge to delete them too."
  fi
  echo "  Your library folders are not touched:"
  sed -n 's/^      - "\{0,1\}\([^:]*\):.*/    \1/p' "$DIR/compose.libraries.yml"
  confirm "Uninstall?" || die "nothing changed"
  if [ "$PURGE" = 1 ] && [ "$YES" != 1 ]; then
    local typed; read -r -p "Type the folder name ($(basename "$DIR")) to delete it: " typed </dev/tty || true
    [ "$typed" = "$(basename "$DIR")" ] || die "not deleted"
  fi
  if [ "$PURGE" != 1 ] && compose ps -q mariadb >/dev/null 2>&1 && [ -n "$(compose ps -q mariadb)" ]; then
    say "last backup: $(backup before-uninstall)"
  fi
  compose down --remove-orphans
  if [ "$PURGE" = 1 ]; then
    # The database and app folders belong to the containers' user, which may not be ours: delete
    # them from inside a container first. Library folders are never inside $DIR (install refuses
    # that), so neither step can reach them.
    docker run --rm --entrypoint sh -v "$DIR:/d" "$image" -c 'rm -rf /d/database /d/data /d/bookdrop /d/backups' \
      || die "could not delete the data folders; nothing else was removed"
    docker image rm "$image" tsundoku-local:previous >/dev/null 2>&1 || true
    rm -rf --one-file-system "$DIR"
    say "removed Tsundoku and $DIR"
  else
    say "removed Tsundoku; $DIR is kept. To bring it back with the same data: $DIR/tsundoku.sh start --dir $DIR"
  fi
}

case "$CMD" in
  install) cmd_install ;;
  upgrade) cmd_upgrade ;;
  backup) cmd_backup ;;
  start) cmd_start ;;
  status) cmd_status ;;
  uninstall) cmd_uninstall ;;
  version) echo "tsundoku.sh $VERSION_OF_SCRIPT" ;;
  *) usage ;;
esac
