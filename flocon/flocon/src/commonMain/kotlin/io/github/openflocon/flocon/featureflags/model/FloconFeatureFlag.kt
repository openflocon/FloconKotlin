package io.github.openflocon.flocon.featureflags.model

/**
 * A feature flag as evaluated by the app.
 *
 * @param name the flag key
 * @param state whether the flag is on, off, or on a custom variant (an experiment arm, a value...)
 * @param variant the evaluated variant, e.g. "control", "treatment", "on", "off"
 * @param payload an optional payload attached to the variant, often json
 * @param served the value served to the app before an override, null when the flag is not overridden
 */
data class FloconFeatureFlag(
    val name: String,
    val state: FloconFeatureFlagState,
    val variant: String,
    val payload: String? = null,
    val served: FloconFeatureFlagValue? = null,
)

/**
 * A value of a flag: what the provider served, before an override.
 */
data class FloconFeatureFlagValue(
    val state: FloconFeatureFlagState,
    val variant: String,
    val payload: String? = null,
)

enum class FloconFeatureFlagState {
    On,
    Off,

    /**
     * Neither on nor off: an experiment arm ("treatment", "variant_b"), a value...
     */
    Custom,
}
