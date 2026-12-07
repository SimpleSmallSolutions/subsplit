package com.samas.subsplit.ui

import com.samas.subsplit.R
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.vector.ImageVector

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        setContent { AppTheme { Root(vm) } }
    }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val dark = isSystemInDarkTheme()
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

private data class Tab(@androidx.annotation.StringRes val title: Int, val icon: ImageVector)

@Composable
private fun Root(vm: AppViewModel) {
    val tabs = listOf(Tab(R.string.tab_lists, Icons.Filled.Home), Tab(R.string.tab_sources, Icons.AutoMirrored.Filled.List),
        Tab(R.string.tab_own, Icons.Filled.Star), Tab(R.string.tab_rules, Icons.Filled.Build), Tab(R.string.tab_settings, Icons.Filled.Settings))
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(bottomBar = {
        NavigationBar {
            tabs.forEachIndexed { i, t ->
                NavigationBarItem(selected = tab == i, onClick = { tab = i },
                    icon = { Icon(t.icon, contentDescription = tr(t.title)) }, label = { Text(tr(t.title), maxLines = 1, softWrap = false, fontSize = 11.sp, letterSpacing = 0.sp) }, alwaysShowLabel = true)
            }
        }
    }) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when (tab) {
                0 -> ListsScreen(vm)
                1 -> SourcesScreen(vm)
                2 -> StaticsScreen(vm)
                3 -> RulesScreen(vm)
                4 -> SettingsScreen(vm)
            }
        }
    }
}

// ---------------------------------------------------------------- utilities

fun Context.copy(label: String, text: String) {
    val clip = ClipData.newPlainText(label, text)
    // links and addresses contain keys: ask the system and keyboards not to show the content
    clip.description.extras = android.os.PersistableBundle().apply {
        putBoolean(if (Build.VERSION.SDK_INT >= 33) android.content.ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
    }
    getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, getString(R.string.toast_copied, label), Toast.LENGTH_SHORT).show()
}

fun Context.toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

/**
 * Adds a subscription to v2rayNG through its v2rayng://install-sub scheme. The intent names the package:
 * the URL carries the server token, and any app may declare the v2rayng scheme to receive it.
 */
fun Context.addToV2rayNg(url: String, name: String) {
    val uri = Uri.parse("v2rayng://install-sub?url=" + Uri.encode(url) + "#" + Uri.encode(name))
    try { startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(V2RAYNG_PACKAGE)) }
    catch (e: Exception) { toast(getString(R.string.toast_v2rayng_missing)); copy(getString(R.string.clip_sub_url), url) }
}

private const val V2RAYNG_PACKAGE = "com.v2ray.ang"
