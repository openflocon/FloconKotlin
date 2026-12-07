package io.github.openflocon.flocon.featureflags.datasource

import android.content.Context
import android.util.AtomicFile
import io.github.openflocon.flocon.FloconLogger
import io.github.openflocon.flocon.core.FloconEncoder
import io.github.openflocon.flocon.core.decode
import io.github.openflocon.flocon.core.encode
import io.github.openflocon.flocon.featureflags.mapper.FeatureFlagOverrideSerializable
import io.github.openflocon.flocon.featureflags.mapper.FeatureFlagOverridesSerializable
import java.io.File

internal class FeatureFlagOverridesDataSourceAndroid(
    context: Context,
    private val encoder: FloconEncoder,
) : FeatureFlagOverridesDataSource {

    // AtomicFile: a failed write keeps the previous file
    private val file = AtomicFile(File(context.filesDir, FLOCON_FEATURE_FLAG_OVERRIDES_JSON))

    override fun load(): List<FeatureFlagOverrideSerializable> = try {
        if (!file.baseFile.exists()) {
            emptyList()
        } else {
            val json = file.readFully().toString(Charsets.UTF_8)
            encoder.decode<FeatureFlagOverridesSerializable>(json)?.overrides.orEmpty()
        }
    } catch (t: Throwable) {
        FloconLogger.logError("issue in loading the feature flag overrides", t)
        emptyList()
    }

    override fun save(overrides: List<FeatureFlagOverrideSerializable>) {
        val stream = try {
            file.startWrite()
        } catch (t: Throwable) {
            FloconLogger.logError("issue in saving the feature flag overrides", t)
            return
        }
        try {
            stream.write(encoder.encode(FeatureFlagOverridesSerializable(overrides)).toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (t: Throwable) {
            file.failWrite(stream)
            FloconLogger.logError("issue in saving the feature flag overrides", t)
        }
    }
}
