package io.github.openflocon.flocon.featureflags

import io.github.openflocon.flocon.Flocon
import io.github.openflocon.flocon.FloconConfig
import io.github.openflocon.flocon.FloconContext
import io.github.openflocon.flocon.FloconLogger
import io.github.openflocon.flocon.FloconPlugin
import io.github.openflocon.flocon.FloconPluginConfig
import io.github.openflocon.flocon.FloconPluginFactory
import io.github.openflocon.flocon.Protocol
import io.github.openflocon.flocon.core.FloconEncoder
import io.github.openflocon.flocon.core.FloconMessageSender
import io.github.openflocon.flocon.core.decode
import io.github.openflocon.flocon.core.encode
import io.github.openflocon.flocon.featureflags.datasource.FeatureFlagOverridesDataSource
import io.github.openflocon.flocon.featureflags.datasource.buildFeatureFlagOverridesDataSource
import io.github.openflocon.flocon.featureflags.mapper.FeatureFlagOverridesSerializable
import io.github.openflocon.flocon.featureflags.mapper.FeatureFlagsSerializable
import io.github.openflocon.flocon.featureflags.mapper.toOverridesByProvider
import io.github.openflocon.flocon.featureflags.mapper.toSerializable
import io.github.openflocon.flocon.featureflags.model.FloconFeatureFlag
import io.github.openflocon.flocon.featureflags.model.FloconFeatureFlagOverride
import io.github.openflocon.flocon.floconPlugin
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FloconFeatureFlagsConfig : FloconPluginConfig {
    internal val editableProviders = mutableSetOf<String>()

    /**
     * Lets the desktop override the flags of [provider].
     * The overrides are kept on the device: read them with [FloconFeatureFlagsPlugin.overrides].
     */
    fun enableOverrides(provider: String) {
        editableProviders += provider
    }
}

interface FloconFeatureFlagsPlugin : FloconPlugin {
    /**
     * Replaces all the flags known for [provider] with [flags]
     */
    fun register(provider: String, flags: List<FloconFeatureFlag>)

    /**
     * Replaces all the flags known for [provider] with [flags]
     */
    fun register(provider: String, vararg flags: FloconFeatureFlag)

    /**
     * The overrides set from the desktop for [provider], by flag name.
     *
     * Emits once the overrides kept on the device are loaded (off the main thread),
     * so `first()` returns them even when the desktop is not connected.
     * Always empty when the overrides are not enabled for [provider].
     */
    fun overrides(provider: String): Flow<Map<String, FloconFeatureFlagOverride>>
}

object FloconFeatureFlags : FloconPluginFactory<FloconFeatureFlagsConfig, FloconFeatureFlagsPlugin> {
    override val name: String = "FeatureFlags"
    override val pluginId: String = Protocol.FromDevice.FeatureFlags.Plugin
    override fun createConfig(context: FloconContext) = FloconFeatureFlagsConfig()
    override fun install(
        pluginConfig: FloconFeatureFlagsConfig,
        floconConfig: FloconConfig,
        encoder: FloconEncoder
    ): FloconFeatureFlagsPlugin = FloconFeatureFlagsPluginImpl(
        sender = floconConfig.client as FloconMessageSender,
        encoder = encoder,
        editableProviders = pluginConfig.editableProviders.toSet(),
        overridesDataSource = pluginConfig.editableProviders.takeIf { it.isNotEmpty() }?.let {
            buildFeatureFlagOverridesDataSource(context = floconConfig.context, encoder = encoder)
        },
    )
        .also { FloconFeatureFlagsPluginImpl.plugin = it }
}

internal class FloconFeatureFlagsPluginImpl(
    private val sender: FloconMessageSender,
    private val encoder: FloconEncoder,
    dispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
    private val editableProviders: Set<String> = emptySet(),
    private val overridesDataSource: FeatureFlagOverridesDataSource? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : FloconPlugin,
    FloconFeatureFlagsPlugin {

    override val key: String = Protocol.FromDevice.FeatureFlags.Plugin

    // one coroutine at a time: the flags of the providers are only used from it
    private val scope = CoroutineScope(dispatcher + SupervisorJob())

    // provider -> flags, sent again when the app reconnects to the desktop
    private val featureFlags = mutableMapOf<String, List<FloconFeatureFlag>>()

    // provider -> (flag name -> override); null until the overrides kept on the device are loaded
    private val overridesState = MutableStateFlow<Map<String, Map<String, FloconFeatureFlagOverride>>?>(
        if (overridesDataSource == null) emptyMap() else null,
    )

    init {
        if (overridesDataSource != null) {
            scope.launch {
                val saved = withContext(ioDispatcher) { overridesDataSource.load() }
                    .filter { it.provider in editableProviders }
                    .toOverridesByProvider()
                // the desktop may have sent a newer list while the file was read
                overridesState.update { it ?: saved }
            }
        }
    }

    override suspend fun onMessageReceived(
        method: String,
        body: String,
    ) {
        when (method) {
            Protocol.ToDevice.FeatureFlags.Method.SetupOverrides -> {
                val setup = encoder.decode<FeatureFlagOverridesSerializable>(body)
                if (setup == null) {
                    FloconLogger.logError("feature flags: invalid overrides", null)
                    return
                }
                val overrides = setup.overrides.filter { it.provider in editableProviders }
                overridesState.value = overrides.toOverridesByProvider()
                overridesDataSource?.let { dataSource ->
                    withContext(ioDispatcher) { dataSource.save(overrides) }
                }
            }
        }
    }

    override suspend fun onConnectedToServer() {
        // on connected, send the known feature flags
        scope.launch {
            featureFlags.forEach { (provider, flags) ->
                send(provider = provider, flags = flags)
            }
        }
    }

    override fun register(provider: String, flags: List<FloconFeatureFlag>) {
        scope.launch {
            featureFlags[provider] = flags
            send(provider = provider, flags = flags)
        }
    }

    override fun register(provider: String, vararg flags: FloconFeatureFlag) {
        register(provider = provider, flags = flags.toList())
    }

    override fun overrides(provider: String): Flow<Map<String, FloconFeatureFlagOverride>> = overridesState
        .filterNotNull()
        .map { it[provider].orEmpty() }
        .distinctUntilChanged()

    private fun send(provider: String, flags: List<FloconFeatureFlag>) {
        try {
            sender.send(
                plugin = Protocol.FromDevice.FeatureFlags.Plugin,
                method = Protocol.FromDevice.FeatureFlags.Method.Register,
                body = encoder.encode(
                    FeatureFlagsSerializable(
                        provider = provider,
                        flags = flags.map { it.toSerializable() },
                    )
                ),
            )
        } catch (t: Throwable) {
            FloconLogger.logError("feature flags error", t)
        }
    }

    companion object {
        var plugin: FloconFeatureFlagsPlugin? = null
    }
}

val Flocon.Companion.featureFlagsPlugin: FloconFeatureFlagsPlugin
    get() = floconPlugin("FeatureFlags", noOp = { NoOpFeatureFlagsPlugin() }, installed = { FloconFeatureFlagsPluginImpl.plugin })

private class NoOpFeatureFlagsPlugin : FloconFeatureFlagsPlugin {
    override val key: String = ""
    override fun register(provider: String, flags: List<FloconFeatureFlag>) = Unit
    override fun register(provider: String, vararg flags: FloconFeatureFlag) = Unit
    override fun overrides(provider: String): Flow<Map<String, FloconFeatureFlagOverride>> = flowOf(emptyMap())
    override suspend fun onMessageReceived(method: String, body: String) = Unit
    override suspend fun onConnectedToServer() = Unit
}
