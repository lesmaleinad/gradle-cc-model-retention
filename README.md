# Configured projects stay in the heap after a configuration cache miss

Reproduction for [gradle/gradle#39231](https://github.com/gradle/gradle/issues/39231) on Gradle 9.7.1. It uses 300 `java-library` projects and no third-party plugins.

After a configuration cache miss, Gradle stores the entry, discards the configured model and reloads the task graph from the entry. The configured model is still reachable while tasks execute, so the daemon holds every project twice.

```
./run.sh
```

It needs a JDK for `jcmd`, from `JAVA_HOME` or the `PATH`.

The script deletes `.gradle` and runs `:p300:holdOpen` twice, first as a miss and then as a hit. The task sleeps for 25 seconds, and the script takes a class histogram of the daemon while it sleeps. The build has 301 projects, the root and 300 subprojects, so the hit is the expected count and the miss holds each project twice:

```
The build has 301 projects. Instances reachable while a task executes:
miss: 602 DefaultProject_Decorated instances, 167 MB live
hit:  301 DefaultProject_Decorated instances, 89 MB live
```

The live heap varies a little between runs. The counts do not.

The full histograms are left in `histo_miss.txt` and `histo_hit.txt`.
