# Configured projects stay in the heap after a configuration cache miss

Reproduction for [gradle/gradle#39231](https://github.com/gradle/gradle/issues/39231) on Gradle 9.9.3. It uses 300 `java-library` projects and no plugins.

After a configuration cache miss, Gradle stores the entry, discards the configured model and reloads the task graph from the entry. The configured model is still reachable while tasks execute, so the daemon holds every project twice.

```
./run.sh
```

It takes a few seconds. The script runs one task as a miss and then as a hit, three ways. The task takes a class histogram of its own daemon and prints how many project instances are reachable. The build has 301 projects, the root and 300 subprojects.

```
./gradlew :p300:countProjects
  miss: late read of a dependency resolution result read 300 components
  miss: 602 DefaultProject_Decorated instances
  hit: 301 DefaultProject_Decorated instances
./gradlew :p300:countProjects -Drelease=clear
  miss: late read of a dependency resolution result failed: No component with id 4 found.
  miss: 301 DefaultProject_Decorated instances
  hit: 301 DefaultProject_Decorated instances
./gradlew :p300:countProjects -Drelease=snapshot
  miss: late read of a dependency resolution result read 300 components
  miss: 301 DefaultProject_Decorated instances
  hit: 301 DefaultProject_Decorated instances
```

## The three runs

With Gradle as it ships, the miss holds 602 project instances.

With `-Drelease=clear`, when the model is discarded, `release.settings.gradle.kts` empties the three caches that still reference it: `ThisBuildTreeOnlyGraphElementStore`, `ResolvedVariantCache` and `VariantArtifactSetCache`. This is the approach of [#34775](https://github.com/gradle/gradle/pull/34775). The projects are released, but a dependency resolution result that is read afterwards fails, because the reader looks its components up in the first of those caches. That is why [#34847](https://github.com/gradle/gradle/pull/34847) reverted the change.

`-Drelease=snapshot` does the same, except that each entry of `ThisBuildTreeOnlyGraphElementStore` is replaced by the values the reader takes from it: the component's id and module version id, and the variant's name, attributes and capabilities. The projects are released and the late read works.

## The late read depends on timing

The Develocity plugin reads resolution results on its own thread. In a build this small it has read them all before the model is discarded, so applying the plugin here shows no failure with `-Drelease=clear`. In a build of about 3,000 projects it was still reading when the model was discarded, and every build logged `Internal error in Develocity Gradle plugin` caused by `No component with id N found`.

`LateListener` in `settings.gradle.kts` stands in for that. It reads one resolution result when the first task starts, which is after the discard.

## Not reproduced here

On the large build, with the caches handled, the configured model was still reachable through the Develocity plugin's queue. `ResolvedArtifactSetResolver.visitArtifacts` creates the details and result of its build operation as anonymous inner classes, so each one waiting in a queue keeps the operation, its resolution host and the project.
