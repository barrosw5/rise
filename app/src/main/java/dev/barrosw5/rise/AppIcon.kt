package dev.barrosw5.rise

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes

// The two icons the app can have on the home screen of the phone.
// Android cannot change the icon of an app directly. The manifest has one "alias" of the main
// screen for each icon (see AndroidManifest.xml); only one alias is enabled at a time, and
// the launcher shows the enabled one. So the chosen icon IS which alias is enabled: nothing
// else needs to be saved.
enum class AppIcon(
    // The name of the alias in the manifest (inside the package of the app)
    val alias: String,
    @param:StringRes val label: Int,
    val background: Color,
    @param:DrawableRes val logo: Int
) {
    DARK("IconDark", R.string.app_icon_dark, Color.Black, R.drawable.logo_white),
    LIGHT("IconLight", R.string.app_icon_light, Color.White, R.drawable.logo_black)
}

object AppIcons {

    private fun component(context: Context, icon: AppIcon) =
        ComponentName(context, "dev.barrosw5.rise.${icon.alias}")

    // The dark icon is on by default in the manifest, so the light one is the only one that
    // has to be explicitly enabled to count as chosen
    fun current(context: Context): AppIcon {
        val state = context.packageManager.getComponentEnabledSetting(component(context, AppIcon.LIGHT))
        return if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) AppIcon.LIGHT else AppIcon.DARK
    }

    // The new icon is turned on BEFORE the old one is turned off, so the app never has no
    // icon. DONT_KILL_APP keeps the app open (the launcher may still take a few seconds).
    fun set(context: Context, icon: AppIcon) {
        val pm = context.packageManager
        val other = AppIcon.entries.first { it != icon }
        pm.setComponentEnabledSetting(
            component(context, icon),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP
        )
        pm.setComponentEnabledSetting(
            component(context, other),
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP
        )
    }
}

// The drawing of the app that matches the theme: white lines on a dark screen, black lines on
// a light one. Both are PNGs with no background (res/drawable-nodpi).
@Composable
fun RiseLogo(size: Dp, modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    Image(
        painter = painterResource(if (dark) R.drawable.logo_white else R.drawable.logo_black),
        contentDescription = null,
        modifier = modifier.size(size)
    )
}

// Two tiles that look like the icons; the chosen one has a ring around it
@Composable
fun AppIconPicker() {
    val context = LocalContext.current
    var chosen by remember { mutableStateOf(AppIcons.current(context)) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            AppIcon.entries.forEach { option ->
                val selected = option == chosen
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .border(
                            width = 2.dp,
                            color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                            shape = RoundedCornerShape(16.dp)
                        )
                        .clickable {
                            AppIcons.set(context, option)
                            chosen = option
                        }
                        .padding(5.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(option.background),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(option.logo),
                        contentDescription = appString(option.label),
                        modifier = Modifier.size(44.dp)
                    )
                }
            }
        }
        Text(
            appString(R.string.app_icon_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
