package io.github.openflocon.flocon.plugins.files

import android.content.Context
import android.os.Build
import io.github.openflocon.flocon.FloconContext
import io.github.openflocon.flocon.plugins.files.model.fromdevice.FileRootDataModel
import java.io.File

internal actual fun fileDataSource(context: FloconContext): FileDataSource = JavaIoFileDataSource(
    defaultRoots = {
        listOf(
            FileRootDataModel(id = "files", name = "Files", path = context.context.filesDir.absolutePath),
            FileRootDataModel(id = "caches", name = "Caches", path = context.context.cacheDir.absolutePath),
            // getDatabasePath does not create anything: the folder is only shown once a database exists
            FileRootDataModel(id = "databases", name = "Databases", path = context.context.getDatabasePath("flocon").parentFile!!.absolutePath),
            // the whole private folder of the app (no_backup, shared_prefs, ...), last so it is not the default root
            FileRootDataModel(id = "container", name = "App container", path = context.context.appDataDir().absolutePath),
        )
    }
)

private fun Context.appDataDir(): File = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
    dataDir
} else {
    File(applicationInfo.dataDir)
}
