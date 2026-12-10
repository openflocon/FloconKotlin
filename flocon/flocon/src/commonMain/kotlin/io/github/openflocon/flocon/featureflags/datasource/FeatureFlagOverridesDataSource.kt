package io.github.openflocon.flocon.featureflags.datasource

import io.github.openflocon.flocon.FloconContext
import io.github.openflocon.flocon.core.FloconEncoder
import io.github.openflocon.flocon.featureflags.mapper.FeatureFlagOverrideSerializable

internal const val FLOCON_FEATURE_FLAG_OVERRIDES_JSON = "flocon_feature_flag_overrides.json"

/**
 * Keeps the overrides on the device, so the app finds them after a restart without the desktop.
 * Called off the main thread.
 */
internal interface FeatureFlagOverridesDataSource {
    fun load(): List<FeatureFlagOverrideSerializable>
    fun save(overrides: List<FeatureFlagOverrideSerializable>)
}

/**
 * null when the platform cannot keep the overrides: they then only live while the app runs.
 */
internal expect fun buildFeatureFlagOverridesDataSource(
    context: FloconContext,
    encoder: FloconEncoder,
): FeatureFlagOverridesDataSource?
