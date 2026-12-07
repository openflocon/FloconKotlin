package io.github.openflocon.flocon.featureflags.mapper

import io.github.openflocon.flocon.featureflags.model.FloconFeatureFlag
import io.github.openflocon.flocon.featureflags.model.FloconFeatureFlagOverride
import io.github.openflocon.flocon.featureflags.model.FloconFeatureFlagState
import io.github.openflocon.flocon.featureflags.model.FloconFeatureFlagValue
import kotlinx.serialization.Serializable

@Serializable
internal class FeatureFlagsSerializable(
    val provider: String,
    val flags: List<FeatureFlagSerializable>,
)

@Serializable
internal class FeatureFlagSerializable(
    val name: String,
    val state: String,
    val variant: String,
    val payload: String? = null,
    val served: FeatureFlagValueSerializable? = null,
)

@Serializable
internal class FeatureFlagValueSerializable(
    val state: String,
    val variant: String,
    val payload: String? = null,
)

/**
 * Body of `setup_overrides`, and the content of the overrides file: the complete list, every provider.
 */
@Serializable
internal class FeatureFlagOverridesSerializable(
    val overrides: List<FeatureFlagOverrideSerializable>,
)

@Serializable
internal data class FeatureFlagOverrideSerializable(
    val provider: String,
    val name: String,
    val variant: String,
    val payload: String? = null,
)

internal fun FloconFeatureFlag.toSerializable(): FeatureFlagSerializable = FeatureFlagSerializable(
    name = name,
    state = state.toRemote(),
    variant = variant,
    payload = payload,
    served = served?.toSerializable(),
)

private fun FloconFeatureFlagValue.toSerializable() = FeatureFlagValueSerializable(
    state = state.toRemote(),
    variant = variant,
    payload = payload,
)

/**
 * provider -> (flag name -> override)
 */
internal fun List<FeatureFlagOverrideSerializable>.toOverridesByProvider(): Map<String, Map<String, FloconFeatureFlagOverride>> = groupBy { it.provider }.mapValues { (_, overrides) ->
    overrides.associate { it.name to FloconFeatureFlagOverride(variant = it.variant, payload = it.payload) }
}

private fun FloconFeatureFlagState.toRemote(): String = when (this) {
    FloconFeatureFlagState.On -> "on"
    FloconFeatureFlagState.Off -> "off"
    FloconFeatureFlagState.Custom -> "custom"
}
