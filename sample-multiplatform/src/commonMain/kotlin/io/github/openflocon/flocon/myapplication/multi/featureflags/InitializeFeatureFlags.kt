package io.github.openflocon.flocon.myapplication.multi.featureflags

import io.github.openflocon.flocon.Flocon
import io.github.openflocon.flocon.featureflags.featureFlagsPlugin
import io.github.openflocon.flocon.featureflags.model.FloconFeatureFlag
import io.github.openflocon.flocon.featureflags.model.FloconFeatureFlagOverride
import io.github.openflocon.flocon.featureflags.model.FloconFeatureFlagState
import io.github.openflocon.flocon.featureflags.model.FloconFeatureFlagValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// the values "served" by the firebase provider of the sample; the desktop can override them
private val firebaseFlags = listOf(
    FloconFeatureFlag(name = "new_checkout", state = FloconFeatureFlagState.Custom, variant = "treatment", payload = """{"buttonColor":"#FF5722","steps":3}"""),
    FloconFeatureFlag(name = "dark_mode", state = FloconFeatureFlagState.On, variant = "on"),
    FloconFeatureFlag(name = "onboarding_v2", state = FloconFeatureFlagState.Off, variant = "control"),
)

private val scope = CoroutineScope(Dispatchers.Default)
private var firebaseJob: Job? = null

fun initializeFeatureFlags() {
    // the app applies the overrides set from the desktop, then publishes the values it really uses
    firebaseJob?.cancel()
    firebaseJob = scope.launch {
        Flocon.featureFlagsPlugin.overrides("firebase").collect { overrides ->
            Flocon.featureFlagsPlugin.register(
                provider = "firebase",
                flags = firebaseFlags.map { it.withOverride(overrides[it.name]) },
            )
        }
    }
    Flocon.featureFlagsPlugin.register(
        provider = "statsig",
        FloconFeatureFlag(name = "search_ranking", state = FloconFeatureFlagState.Custom, variant = "variant_b", payload = """{"algorithm":"bm25"}"""),
    )
}

private fun FloconFeatureFlag.withOverride(override: FloconFeatureFlagOverride?): FloconFeatureFlag {
    if (override == null) return this
    return copy(
        state = when (override.variant) {
            "on" -> FloconFeatureFlagState.On
            "off" -> FloconFeatureFlagState.Off
            else -> FloconFeatureFlagState.Custom
        },
        variant = override.variant,
        payload = override.payload,
        served = FloconFeatureFlagValue(state = state, variant = variant, payload = payload),
    )
}
