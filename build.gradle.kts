// Sleeps during execution so run.sh can take a class histogram of the daemon.
abstract class HoldOpen : DefaultTask() {
    @get:InputFiles
    abstract val classpath: ConfigurableFileCollection

    @TaskAction
    fun hold() {
        println("HOLD-OPEN pid=${ProcessHandle.current().pid()}")
        Thread.sleep(25_000)
    }
}

subprojects {
    apply(plugin = "java-library")
    val index = name.removePrefix("p").toInt()
    if (index > 1) {
        dependencies { "implementation"(project(":p${index - 1}")) }
    }
    tasks.register<HoldOpen>("holdOpen") {
        classpath.from(configurations.named("runtimeClasspath"))
    }
}
