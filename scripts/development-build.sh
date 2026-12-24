#!/usr/bin/env bash
# What the development build workflow releases, compared with the newest version tag.
#   scripts/development-build.sh version       the version to release, nothing if the jar wouldn't change
#   scripts/development-build.sh notes <jar>   the release text, from the PRs merged since. Needs gh
set -euo pipefail
cd "$(dirname "$0")/.."

# Everything the jar is built from. Update it when the build reads from another place.
JAR_SOURCES=(src/main guidebook/advanced_nodes guidebook/nodeworks nodeworks-patches LICENSE
  build.gradle.kts settings.gradle.kts gradle.properties)

last=$(git describe --tags --abbrev=0 --match '[0-9]*')

# The "Release notes" section of a PR, up to the next heading or line, or else its title without the
# "fix(terminal):" part.
pr_notes() {
  local pr=$1 section
  section=$(jq -r '.body // ""' <<<"$pr" | tr -d '\r' | perl -0777 -ne '
    s/<!--.*?-->//gs;
    print $1 if /^\#\#[ ]+Release[ ]notes[ ]*\n(.*?)(?=^\#{1,2}[ ]|^---|^🤖|\z)/msi' | perl -0777 -pe 's/\A\s+|\s+\z//g')
  if [ -n "$section" ]; then
    printf '%s\n' "$section"
  else
    jq -r .title <<<"$pr" | sed -E 's/^[a-z]+(\([^)]*\))?!?: */- /; /^- /!s/^/- /'
  fi
}

case "${1:-}" in
version)
  current=$(sed -n 's/^mod_version=//p' gradle.properties)
  if ! git rev-parse --quiet --verify "refs/tags/$current" >/dev/null; then
    # A PR set it, or the last run stopped after its version commit.
    echo "$current"
  elif ! git diff --quiet "$current" HEAD -- "${JAR_SOURCES[@]}"; then
    echo "${current%.*}.$((${current##*.} + 1))"
  fi
  ;;
notes)
  jar=$2
  seen=" "
  for commit in $(git rev-list --first-parent --reverse "$last..HEAD"); do
    git diff --quiet "$commit^1" "$commit" -- "${JAR_SOURCES[@]}" && continue
    # A PR merged as part of a stack keeps the branch below it as its base.
    pr=$(gh api "repos/{owner}/{repo}/commits/$commit/pulls" \
      --jq "map(select(.merged_at and (.base.ref == \"main\" or .merge_commit_sha == \"$commit\")))[0] // empty")
    [ -n "$pr" ] || continue
    number=$(jq .number <<<"$pr")
    [[ $seen != *" $number "* ]] || continue
    seen+="$number "
    pr_notes "$pr"
  done
  name=$(basename "$jar")
  cat <<END

This is a development build, provided on a best-effort basis. Use it only if you want to test the add-on and [report issues](https://github.com/alsderda/advanced-nodes/issues).

SHA-256 for \`$name\`

\`$(openssl dgst -sha256 -r "$jar" | cut -d' ' -f1)\`
END
  ;;
*)
  sed -n '2,4p' "$0"
  exit 1
  ;;
esac
