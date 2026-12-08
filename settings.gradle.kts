import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.internal.GradleInternal
import org.gradle.api.internal.artifacts.ResolveArtifactsBuildOperationType
import org.gradle.api.internal.artifacts.configurations.ResolveConfigurationDependenciesBuildOperationType
import org.gradle.api.internal.tasks.execution.ExecuteTaskBuildOperationDetails
import org.gradle.internal.operations.BuildOperationDescriptor
import org.gradle.internal.operations.BuildOperationListener
import org.gradle.internal.operations.BuildOperationListenerManager
import org.gradle.internal.operations.OperationFinishEvent
import org.gradle.internal.operations.OperationIdentifier
import org.gradle.internal.operations.OperationProgressEvent
import org.gradle.internal.operations.OperationStartEvent
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

(1..300).forEach {
    include("p$it")
    // Gradle 9 rejects a project whose directory does not exist.
    file("p$it").mkdirs()
}

apply(from = "release.settings.gradle.kts")

// Behaves as a listener that queues build operations does when it is behind, as the Develocity plugin is on a large
// build: it still holds the "Resolve files" details and results while tasks execute, and it reads a dependency
// resolution result late, once the first task starts.
class LateListener(private val listeners: BuildOperationListenerManager) : BuildOperationListener {
    private val reported = AtomicBoolean()
    private val queued = ConcurrentLinkedQueue<Any>()
    private var resolution: ResolveConfigurationDependenciesBuildOperationType.Result? = null

    override fun started(operation: BuildOperationDescriptor, event: OperationStartEvent) {
        val details = operation.details
        if (details is ResolveArtifactsBuildOperationType.Details) queued += details
        if (details is ExecuteTaskBuildOperationDetails && reported.compareAndSet(false, true)) {
            val read = runCatching { "read ${components(resolution!!.rootComponent)} components" }
                .getOrElse { "failed: ${generateSequence(it) { e -> e.cause }.last().message}" }
            println("late read of a dependency resolution result $read")
        }
    }

    override fun progress(id: OperationIdentifier, event: OperationProgressEvent) = Unit

    override fun finished(operation: BuildOperationDescriptor, event: OperationFinishEvent) {
        val result = event.result
        if (result is ResolveArtifactsBuildOperationType.Result) queued += result
        // The manager is shared by every build in the daemon, so leave it once the counting task is done.
        if ((operation.details as? ExecuteTaskBuildOperationDetails)?.taskPath == ":p300:countProjects") listeners.removeListener(this)
        if (result is ResolveConfigurationDependenciesBuildOperationType.Result) resolution = result
    }

    private fun components(root: ResolvedComponentResult): Int {
        val seen = mutableSetOf(root)
        val pending = ArrayDeque(listOf(root))
        while (pending.isNotEmpty()) {
            pending.removeFirst().dependencies.filterIsInstance<ResolvedDependencyResult>().forEach {
                if (seen.add(it.selected)) pending += it.selected
            }
        }
        return seen.size
    }
}

(gradle as GradleInternal).services.get(BuildOperationListenerManager::class.java).let { it.addListener(LateListener(it)) }
