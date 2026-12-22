#!/bin/sh
# Edits the Nodeworks patches as ordinary git commits.
#   scripts/nodeworks-patches.sh edit   checks Nodeworks out in nodeworks-patches/workspace, one commit per patch
#   scripts/nodeworks-patches.sh save   writes the commits there back to nodeworks-patches/patches
set -eu
cd "$(dirname "$0")/.."
ROOT=$PWD
WORKSPACE=$ROOT/nodeworks-patches/workspace
PATCHES=$ROOT/nodeworks-patches/patches
prop() { sed -n "s/^$1=//p" gradle.properties; }
BASE=$(prop nodeworks_commit)

case "${1:-}" in
edit)
  if [ -e "$WORKSPACE" ]; then
    echo "$WORKSPACE already exists. Save it and delete it first." >&2
    exit 1
  fi
  REPOSITORY=$(prop nodeworks_repository)
  git init --quiet "$WORKSPACE"
  cd "$WORKSPACE"
  git fetch --quiet --depth 1 "$REPOSITORY" "$BASE"
  git checkout --quiet -b patches FETCH_HEAD
  # A patch that doesn't apply stops here with conflicts to solve, then `git am --continue`.
  git am --quiet --3way --whitespace=nowarn "$PATCHES"/*.patch
  echo "Ready in $WORKSPACE"
  ;;
save)
  cd "$WORKSPACE"
  if [ -n "$(git status --porcelain)" ] || [ -d .git/rebase-apply ] || [ -d .git/rebase-merge ]; then
    echo "Commit your changes in $WORKSPACE first." >&2
    exit 1
  fi
  rm -f "$PATCHES"/*.patch
  git format-patch --quiet --zero-commit -N --no-signature --no-stat --full-index \
    --filename-max-length=100 -o "$PATCHES" "$BASE..HEAD"
  ls "$PATCHES"
  ;;
*)
  sed -n '2,4p' "$0"
  exit 1
  ;;
esac
