#!/bin/sh
# Edits the Nodeworks patches as ordinary git commits, and the changes to its guide pages.
#   scripts/nodeworks-patches.sh edit   checks Nodeworks out in nodeworks-patches/workspace, one commit per patch
#   scripts/nodeworks-patches.sh save   writes the commits there back to nodeworks-patches/patches, and
#                                       what they change in the guide to guidebook/nodeworks
set -eu
cd "$(dirname "$0")/.."
ROOT=$PWD
WORKSPACE=$ROOT/nodeworks-patches/workspace
PATCHES=$ROOT/nodeworks-patches/patches
GUIDE=$ROOT/guidebook/nodeworks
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
  # Before the patches, so a patch that stops with conflicts can't leave these out of the next save.
  find "$GUIDE" -name '*.diff' -exec cat {} + | git apply --reject --whitespace=nowarn 2>/dev/null ||
    echo "Some guide changes no longer fit. Work the *.rej files in, delete them and commit." >&2
  git add -- guidebook ':(exclude)*.rej'
  git commit --quiet -m "Guide pages"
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
    --filename-max-length=100 -o "$PATCHES" "$BASE..HEAD" -- . ':(exclude)guidebook'
  rm -rf "$GUIDE"
  git diff --name-only "$BASE" HEAD -- guidebook | while read -r page; do
    diff=$GUIDE/${page#guidebook/}.diff
    mkdir -p "$(dirname "$diff")"
    git diff --full-index "$BASE" HEAD -- "$page" > "$diff"
  done
  ls "$PATCHES"
  find "$GUIDE" -name '*.diff'
  ;;
*)
  sed -n '2,5p' "$0"
  exit 1
  ;;
esac
