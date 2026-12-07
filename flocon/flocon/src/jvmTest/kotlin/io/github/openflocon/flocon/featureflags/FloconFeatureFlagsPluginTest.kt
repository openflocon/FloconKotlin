package io.github.openflocon.flocon.featureflags

import io.github.openflocon.flocon.Protocol
import io.github.openflocon.flocon.core.FloconEncoder
import io.github.openflocon.flocon.core.FloconMessageSender
import io.github.openflocon.flocon.featureflags.datasource.FeatureFlagOverridesDataSource
import io.github.openflocon.flocon.featureflags.mapper.FeatureFlagOverrideSerializable
import io.github.openflocon.flocon.featureflags.model.FloconFeatureFlag
import io.github.openflocon.flocon.featureflags.model.FloconFeatureFlagOverride
import io.github.openflocon.flocon.featureflags.model.FloconFeatureFlagState
import io.github.openflocon.flocon.featureflags.model.FloconFeatureFlagValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FloconFeatureFlagsPluginTest {

    private class FakeFloconMessageSender : FloconMessageSender {
        val messages = mutableListOf<Triple<String, String, String>>()
        override fun send(plugin: String, method: String, body: String) {
            messages += Triple(plugin, method, body)
        }
        override fun sendPendingMessages() {}
    }

    private val sender = FakeFloconMessageSender()
    private val plugin = FloconFeatureFlagsPluginImpl(sender, FloconEncoder(), Dispatchers.Unconfined)

    private val darkMode = FloconFeatureFlag("dark_mode", FloconFeatureFlagState.On, "on")
    private val checkout = FloconFeatureFlag("new_checkout", FloconFeatureFlagState.Custom, "treatment", """{"steps":3}""")

    @Test
    fun `register sends the flags of the provider`() {
        plugin.register("firebase", darkMode, checkout)

        val (pluginName, method, body) = sender.messages.single()
        assertEquals(Protocol.FromDevice.FeatureFlags.Plugin, pluginName)
        assertEquals(Protocol.FromDevice.FeatureFlags.Method.Register, method)
        assertEquals(
            "{\"provider\":\"firebase\",\"flags\":[" +
                "{\"name\":\"dark_mode\",\"state\":\"on\",\"variant\":\"on\"}," +
                "{\"name\":\"new_checkout\",\"state\":\"custom\",\"variant\":\"treatment\",\"payload\":\"{\\\"steps\\\":3}\"}]}",
            body,
        )
    }

    @Test
    fun `the known flags are sent again when the app reconnects`() = runTest {
        plugin.register("firebase", listOf(darkMode))
        plugin.register("statsig", listOf(checkout))
        sender.messages.clear()

        plugin.onConnectedToServer()

        assertEquals(2, sender.messages.size)
    }

    @Test
    fun `key is the plugin name sent to the desktop`() {
        assertEquals(Protocol.FromDevice.FeatureFlags.Plugin, plugin.key)
    }

    @Test
    fun `register sends the served value of an overridden flag`() {
        val overridden = checkout.copy(
            variant = "control",
            payload = null,
            served = FloconFeatureFlagValue(FloconFeatureFlagState.Custom, "treatment", """{"steps":3}"""),
        )

        plugin.register("firebase", overridden)

        assertEquals(
            "{\"provider\":\"firebase\",\"flags\":[" +
                "{\"name\":\"new_checkout\",\"state\":\"custom\",\"variant\":\"control\"," +
                "\"served\":{\"state\":\"custom\",\"variant\":\"treatment\",\"payload\":\"{\\\"steps\\\":3}\"}}]}",
            sender.messages.single().third,
        )
    }

    // --- overrides

    private class FakeOverridesDataSource(
        var stored: List<FeatureFlagOverrideSerializable> = emptyList(),
    ) : FeatureFlagOverridesDataSource {
        var loads = 0
        override fun load(): List<FeatureFlagOverrideSerializable> {
            loads++
            return stored
        }
        override fun save(overrides: List<FeatureFlagOverrideSerializable>) {
            stored = overrides
        }
    }

    private val volume = FeatureFlagOverrideSerializable("amplitude", "shutter-sound", "treatment", """{"volume":0.3}""")

    private fun TestScope.overridesPlugin(
        dataSource: FeatureFlagOverridesDataSource?,
        editableProviders: Set<String> = setOf("amplitude"),
    ): FloconFeatureFlagsPluginImpl {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return FloconFeatureFlagsPluginImpl(
            sender = sender,
            encoder = FloconEncoder(),
            dispatcher = dispatcher,
            editableProviders = editableProviders,
            overridesDataSource = dataSource,
            ioDispatcher = dispatcher,
        )
    }

    private fun setupBody(vararg overrides: String) = "{\"overrides\":[${overrides.joinToString(",")}]}"

    @Test
    fun `the overrides kept on the device are restored when the plugin is created again`() = runTest {
        val dataSource = FakeOverridesDataSource()
        overridesPlugin(dataSource).onMessageReceived(
            Protocol.ToDevice.FeatureFlags.Method.SetupOverrides,
            setupBody("""{"provider":"amplitude","name":"shutter-sound","variant":"treatment","payload":"{\"volume\":0.3}"}"""),
        )

        // app restarted, desktop closed
        val restarted = overridesPlugin(dataSource)

        assertEquals(
            mapOf("shutter-sound" to FloconFeatureFlagOverride("treatment", """{"volume":0.3}""")),
            restarted.overrides("amplitude").first(),
        )
    }

    @Test
    fun `an empty list removes the overrides, also after a restart`() = runTest {
        val dataSource = FakeOverridesDataSource(stored = listOf(volume))
        val plugin = overridesPlugin(dataSource)
        advanceUntilIdle()

        plugin.onMessageReceived(Protocol.ToDevice.FeatureFlags.Method.SetupOverrides, setupBody())

        assertEquals(emptyMap(), plugin.overrides("amplitude").first())
        assertEquals(emptyMap(), overridesPlugin(dataSource).overrides("amplitude").first())
    }

    @Test
    fun `a list received while the file is read wins over the file`() = runTest {
        val dataSource = FakeOverridesDataSource(stored = listOf(volume))
        val plugin = overridesPlugin(dataSource)

        // the load has not run yet
        plugin.onMessageReceived(Protocol.ToDevice.FeatureFlags.Method.SetupOverrides, setupBody())
        advanceUntilIdle()

        assertEquals(emptyMap(), plugin.overrides("amplitude").first())
    }

    @Test
    fun `the overrides of a provider without opt-in are ignored`() = runTest {
        val dataSource = FakeOverridesDataSource()
        val plugin = overridesPlugin(dataSource)
        advanceUntilIdle()

        plugin.onMessageReceived(
            Protocol.ToDevice.FeatureFlags.Method.SetupOverrides,
            setupBody(
                """{"provider":"amplitude","name":"dark_mode","variant":"off"}""",
                """{"provider":"firebase","name":"dark_mode","variant":"off"}""",
            ),
        )

        assertEquals(mapOf("dark_mode" to FloconFeatureFlagOverride("off")), plugin.overrides("amplitude").first())
        assertEquals(emptyMap(), plugin.overrides("firebase").first())
        assertEquals(listOf("amplitude"), dataSource.stored.map { it.provider })
    }

    @Test
    fun `without storage the overrides only live in memory and are available at once`() = runTest {
        val plugin = overridesPlugin(dataSource = null)

        assertEquals(emptyMap(), plugin.overrides("amplitude").first())

        plugin.onMessageReceived(
            Protocol.ToDevice.FeatureFlags.Method.SetupOverrides,
            setupBody("""{"provider":"amplitude","name":"dark_mode","variant":"off"}"""),
        )
        assertNull(plugin.overrides("amplitude").first()["dark_mode"]?.payload)
        assertEquals("off", plugin.overrides("amplitude").first()["dark_mode"]?.variant)
    }

    @Test
    fun `an invalid list keeps the previous overrides`() = runTest {
        val dataSource = FakeOverridesDataSource(stored = listOf(volume))
        val plugin = overridesPlugin(dataSource)
        advanceUntilIdle()

        plugin.onMessageReceived(Protocol.ToDevice.FeatureFlags.Method.SetupOverrides, "not json")

        assertEquals(setOf("shutter-sound"), plugin.overrides("amplitude").first().keys)
        assertEquals(listOf(volume), dataSource.stored)
    }
}
