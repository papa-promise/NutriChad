#!/bin/sh
# Run only on a trusted host with the private HTTPS front end described in README.
set +x
set -eu
cd "$(dirname "$0")/.."
root=$(git worktree list --porcelain | sed -n '1s/^worktree //p')
env_file="$root/.fatsecret.local.env"
if [ ! -r "$env_file" ]; then
    echo 'Configure FS_CLIENT_ID, FS_CLIENT_SECRET and PROXY_TOKEN in the main checkout .fatsecret.local.env' >&2
    exit 1
fi
set -a
. "$env_file"
set +a
exec python3 proxy/server.py
