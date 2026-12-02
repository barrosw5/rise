package dev.barrosw5.rise

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

// Opens the Android installer for a downloaded APK.
// If the user has not yet allowed Rise to install apps, opens that settings page instead;
// after allowing it, the user comes back and taps "Install" again.
fun installApk(context: Context, apk: File) {
    // Before Android 8 there is no per-app permission to install apps
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        !context.packageManager.canRequestPackageInstalls()
    ) {
        context.startActivity(
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            )
        )
        return
    }

    // The installer is another app, so it cannot read our private cache folder.
    // FileProvider hands it a content:// address that it may read, and only this one file.
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(intent)
}
