# Installing Tsundoku

What to try, and how to report a problem: `TESTING.md`.

Tsundoku runs in Docker: one container for the app, one for its MariaDB database. `tsundoku.sh`
in this folder installs, upgrades, backs up and uninstalls it.

**Take a backup of your book folders first.** Tsundoku mounts them read-only unless you ask
otherwise, so it cannot change them, but this is test software.

## Before you start
- A Linux machine with Docker Engine and the Docker Compose plugin (`docker compose version`).
- About 1 GB of free memory and 1 GB of disk, plus room for covers.
- Run the script as root, or as a user in the `docker` group.
- The Tsundoku image: see "Getting the image" below.

## Getting the image
Tsundoku is published as a private package on GitHub, `ghcr.io/thing1-labs/tsundoku`. You will
be told which version to use, for example `2026.11.29.194`.
1. Send Jarod your GitHub username so he can give you access. You get an invitation by email;
   accept it.
2. Make a token: github.com → Settings → Developer settings → Personal access tokens →
   **Tokens (classic)** → Generate new token (classic). Tick only **`read:packages`**. Copy it.
3. On the machine that runs Tsundoku: `docker login ghcr.io -u <your GitHub username>` and
   paste the token as the password. Docker keeps it, so upgrades need no new login.

Without a GitHub account you can be given an image file instead (`--image-file`).

## Install
```
./tsundoku.sh install --library /path/to/your/books --image ghcr.io/thing1-labs/tsundoku:<version>
```
(or `--image-file tsundoku-<version>.tar` if you were given a file)
It asks for the web port (default 6060) and shows a summary before it changes anything. Then:
1. Open the address it prints and create the admin account.
2. **Settings → Libraries → add a library** and pick the folder under `/books/` (each
   `--library` folder appears there under its own name).

Options:
- `--library PATH` (repeatable): book folders, mounted **read-only**.
- `--writable`: mount them read-write instead. Needed only if you want Tsundoku to write
  metadata or covers into the book files.
- `--dir DIR`: where Tsundoku keeps its database, settings and backups. Default `/opt/tsundoku`
  as root, `~/tsundoku` otherwise. Library folders cannot be inside it.
- `--port N`, `--origin URL`. Use `--origin` for each other address people use to open
  Tsundoku, for example `https://books.example.org` behind a reverse proxy. Logged-in requests
  from any other web page are refused.
- `--yes`: no questions (for scripts).

Tsundoku runs as the owner of the first library folder, so it can read your files. The
installer checks that it can.

## Upgrade
```
./tsundoku.sh upgrade --image ghcr.io/thing1-labs/tsundoku:<new version>
```
It backs up the database first. If the new version does not start, it puts the old version and
the database back by itself.

## Back up, check
- `./tsundoku.sh backup`: the database and Tsundoku's own folder (covers, settings) go to
  `backups/`. The five newest are kept. Your books are not in it; back them up as you do now.
- `./tsundoku.sh status`: version, state and number of backups.

## Uninstall
- `./tsundoku.sh uninstall`: stops and removes the containers. Before that it takes a last
  backup. It keeps the install folder and the image: `./tsundoku.sh start` brings Tsundoku back
  with the same data.
- `./tsundoku.sh uninstall --purge`: also deletes the image and the install folder (database,
  settings, backups). It lists what it will delete and asks you to type the folder name.

Neither ever touches your library folders.

## Settings worth knowing
- **Hardcover key** (Settings → Metadata → Hardcover): optional. Without it, metadata comes
  from the other sources, and the discovery pages (series, authors, editions) say they need a
  key.
- **Passwords** for the database are generated at install and kept in `.env` (readable only by
  its owner). You never need them in the app.
