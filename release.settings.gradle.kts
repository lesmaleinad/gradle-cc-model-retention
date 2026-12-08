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

inline fun <reified T : Any> snapshot(values: Map<String, Any?>): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { proxy, method, args ->
        when (method.name) {
            in values -> values[method.name]
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.get(0)
            else -> throw UnsupportedOperationException("${method.name} is not in the snapshot")
        }
    } as T

// What StreamingResolutionResultBuilder.GraphDeserializer reads from a stored component and a stored variant.
fun snapshot(state: ComponentGraphResolveState): ComponentGraphResolveState {
    val metadata = snapshot<ComponentGraphResolveMetadata>(
        mapOf("getId" to state.metadata.id, "getModuleVersionId" to state.metadata.moduleVersionId),
    )
    return snapshot(mapOf("getInstanceId" to state.instanceId, "getId" to state.id, "getMetadata" to metadata))
}

fun snapshot(state: VariantGraphResolveState): VariantGraphResolveState {
    val metadata = snapshot<VariantGraphResolveMetadata>(
        mapOf(
            "getName" to state.metadata.name,
            "getAttributes" to state.metadata.attributes,
            "getCapabilities" to state.metadata.capabilities,
        ),
    )
    return snapshot(mapOf("getInstanceId" to state.instanceId, "getName" to state.name, "getMetadata" to metadata))
}

// The details and result of the "Resolve files of configuration" operation are anonymous inner classes of the
// operation, so whoever still holds one also holds the operation, its resolution host and the project. This clears
// that reference as the objects are handed to listeners.
class DetachResolveArtifactsMarkers : BuildOperationListener {
    override fun started(operation: BuildOperationDescriptor, event: OperationStartEvent) = detach(operation.details)

    override fun progress(id: OperationIdentifier, event: OperationProgressEvent) = Unit

    override fun finished(operation: BuildOperationDescriptor, event: OperationFinishEvent) = detach(event.result)

    private fun detach(marker: Any?) {
        if (marker is ResolveArtifactsBuildOperationType.Details || marker is ResolveArtifactsBuildOperationType.Result) {
            marker.javaClass.declaredFields
                .filter { it.isSynthetic && it.name.startsWith("this$") }
                .forEach { it.apply { isAccessible = true }.set(marker, null) }
        }
    }
}

if (release != null) {
    val operationListeners = services.get(BuildOperationListenerManager::class.java)
    val detachMarkers = DetachResolveArtifactsMarkers()
    if (release == "snapshot") operationListeners.addListener(detachMarkers)

    services.get(ListenerManager::class.java).addListener(object : BuildModelLifecycleListener {
        override fun beforeModelDiscarded(model: GradleInternal, buildFailed: Boolean) {
            operationListeners.removeListener(detachMarkers)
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
