package io.github.openflocon.flocon.featureflags.datasource

import io.github.openflocon.flocon.FloconContext
import io.github.openflocon.flocon.core.FloconEncoder

internal actual fun buildFeatureFlagOverridesDataSource(
    context: FloconContext,
    encoder: FloconEncoder,
): FeatureFlagOverridesDataSource? = FeatureFlagOverridesDataSourceAndroid(
    context = context.context,
    encoder = encoder,
)
