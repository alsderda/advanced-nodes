# Development

The build needs a Nodeworks fork jar (the full one, not `-slim`), built from the revision in
`nodeworks_fork_revision` in `gradle.properties`:

```sh
export NODEWORKS_FORK_JAR=/path/to/nodeworks-0.11.3.jar
./gradlew build            # jar in build/libs, runs the unit tests
./gradlew runClient        # play it

rm -rf run/smoke/world
./gradlew runSmokeServer   # in-game checks on a fresh world
./gradlew runSmokeServer   # again: checks after a reload
```

The smoke server stops by itself and prints `SMOKE RESULT: <n> passed, 0 failed`. Add `-Pae2` to
include the AE2 checks.
