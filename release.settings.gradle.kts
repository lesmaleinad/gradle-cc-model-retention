import org.gradle.api.internal.GradleInternal
import org.gradle.api.internal.artifacts.ResolveArtifactsBuildOperationType
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.artifact.VariantArtifactSetCache
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.result.ThisBuildTreeOnlyGraphElementStore
import org.gradle.internal.build.BuildModelLifecycleListener
import org.gradle.internal.component.model.ComponentGraphResolveMetadata
import org.gradle.internal.component.model.ComponentGraphResolveState
import org.gradle.internal.component.model.VariantGraphResolveMetadata
import org.gradle.internal.component.model.VariantGraphResolveState
import org.gradle.internal.event.ListenerManager
import org.gradle.internal.operations.BuildOperationDescriptor
import org.gradle.internal.operations.BuildOperationListener
import org.gradle.internal.operations.BuildOperationListenerManager
import org.gradle.internal.operations.OperationFinishEvent
import org.gradle.internal.operations.OperationIdentifier
import org.gradle.internal.operations.OperationProgressEvent
import org.gradle.internal.operations.OperationStartEvent
import org.gradle.internal.resolve.resolver.ResolvedVariantCache
import java.lang.reflect.Proxy

// -Drelease=clear     empties the three caches that keep the configured projects reachable.
// -Drelease=snapshot  empties two of them, keeps for each entry of the third the values a later read takes, and
//                     detaches the "Resolve files" details and results from their operation.
val release = System.getProperty("release")
val services = (gradle as GradleInternal).services
val store = services.get(ThisBuildTreeOnlyGraphElementStore::class.java)
val caches = listOf(services.get(ResolvedVariantCache::class.java), services.get(VariantArtifactSetCache::class.java))

@Suppress("UNCHECKED_CAST")
fun map(owner: Any, name: String): MutableMap<Any, Any> =
    owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner) as MutableMap<Any, Any>

// An instance of T that answers only the getters named in `values`.
inline fun <reified T : Any> snapshot(values: Map<String, Any>): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
        values.getValue(method.name)
    } as T

// What StreamingResolutionResultBuilder.GraphDeserializer reads from a stored component and a stored variant.
fun snapshot(state: ComponentGraphResolveState): ComponentGraphResolveState = snapshot(
    mapOf(
        "getId" to state.id,
        "getMetadata" to snapshot<ComponentGraphResolveMetadata>(mapOf("getModuleVersionId" to state.metadata.moduleVersionId)),
    ),
)

fun snapshot(state: VariantGraphResolveState): VariantGraphResolveState = snapshot(
    mapOf(
        "getMetadata" to snapshot<VariantGraphResolveMetadata>(
            mapOf(
                "getName" to state.metadata.name,
                "getAttributes" to state.metadata.attributes,
                "getCapabilities" to state.metadata.capabilities,
            ),
        ),
    ),
)

// The details and result of the "Resolve files of configuration" operation are anonymous inner classes of the
// operation, so whoever still holds one also holds the operation, its resolution host and the project. This clears
// that reference as the objects are handed to listeners.
class DetachResolveArtifactsOperation : BuildOperationListener {
    override fun started(operation: BuildOperationDescriptor, event: OperationStartEvent) = detach(operation.details)

    override fun progress(id: OperationIdentifier, event: OperationProgressEvent) = Unit

    override fun finished(operation: BuildOperationDescriptor, event: OperationFinishEvent) = detach(event.result)

    private fun detach(detailsOrResult: Any?) {
        if (detailsOrResult is ResolveArtifactsBuildOperationType.Details || detailsOrResult is ResolveArtifactsBuildOperationType.Result) {
            detailsOrResult.javaClass.declaredFields
                .filter { it.name.startsWith("this$") }
                .forEach { it.apply { isAccessible = true }.set(detailsOrResult, null) }
        }
    }
}

if (release != null) {
    val operationListeners = services.get(BuildOperationListenerManager::class.java)
    val detach = DetachResolveArtifactsOperation()
    if (release == "snapshot") operationListeners.addListener(detach)

    services.get(ListenerManager::class.java).addListener(object : BuildModelLifecycleListener {
        override fun beforeModelDiscarded(model: GradleInternal, buildFailed: Boolean) {
            operationListeners.removeListener(detach)
            caches.forEach { map(it, "cache").clear() }
            if (release == "snapshot") {
                map(store, "components").replaceAll { _, state -> snapshot(state as ComponentGraphResolveState) }
                map(store, "variants").replaceAll { _, state -> snapshot(state as VariantGraphResolveState) }
            } else {
                map(store, "components").clear()
                map(store, "variants").clear()
            }
        }
    })
}
