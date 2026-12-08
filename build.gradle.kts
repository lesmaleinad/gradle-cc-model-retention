import java.lang.management.ManagementFactory
import javax.management.ObjectName

// Counts the project instances that are reachable while a task executes.
abstract class CountProjects : DefaultTask() {
    @get:InputFiles
    abstract val classpath: ConfigurableFileCollection

    @TaskAction
    fun count() {
        // The same command as `jcmd <pid> GC.class_histogram`. It runs a full collection first.
        val histogram = ManagementFactory.getPlatformMBeanServer().invoke(
            ObjectName("com.sun.management:type=DiagnosticCommand"),
            "gcClassHistogram",
            arrayOf(emptyArray<String>()),
            arrayOf(Array<String>::class.java.name),
        ) as String
        val projects = histogram.lineSequence()
            .map { it.trim().split(Regex("\\s+")) }
            .first { it.getOrNull(3) == "org.gradle.api.internal.project.DefaultProject_Decorated" }[1]
        println("$projects DefaultProject_Decorated instances")
    }
}

subprojects {
    apply(plugin = "java-library")
    val index = name.removePrefix("p").toInt()
    if (index > 1) {
        dependencies { "implementation"(project(":p${index - 1}")) }
    }
    tasks.register<CountProjects>("countProjects") {
        classpath.from(configurations.named("runtimeClasspath"))
    }
}
