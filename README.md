# Configured projects stay in the heap after a configuration cache miss

Reproduction for [gradle/gradle#39231](https://github.com/gradle/gradle/issues/39231) on Gradle 9.7.1. It uses 300 `java-library` projects and no third-party plugins.

After a configuration cache miss, Gradle stores the entry, discards the configured model and reloads the task graph from the entry. The configured model is still reachable while tasks execute, so the daemon holds every project twice.

```
./run.sh /path/to/gradle-9.7.1/bin/gradle /path/to/jdk/bin/jcmd
```

Run it from this directory. There is no Gradle wrapper, so pass a Gradle 9.7.1 `gradle` and a JDK `jcmd`.

The script deletes `.gradle` and runs `:p300:holdOpen` twice, first as a miss and then as a hit. The task sleeps for 25 seconds, and the script takes a class histogram of the daemon while it sleeps. It prints the two values below and leaves the full histograms in `histo_miss.txt` and `histo_hit.txt`.

| While the task executes | Miss | Hit |
|---|---|---|
| `DefaultProject_Decorated` instances | 602 | 301 |
| Live heap | 186 MB | 95 MB |
