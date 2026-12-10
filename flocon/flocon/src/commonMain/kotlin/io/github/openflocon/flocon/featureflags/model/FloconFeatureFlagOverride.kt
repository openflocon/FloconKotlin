package io.github.openflocon.flocon.featureflags.model

/**
 * A value set from the desktop that replaces the one served to the app for a flag.
 *
 * @param variant the variant the app must use
 * @param payload the raw payload, passed as received (often json), null when the variant has none
 */
data class FloconFeatureFlagOverride(
    val variant: String,
    val payload: String? = null,
)
