/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.yasvara.pentas.R
import org.yasvara.pentas.cache.BannerBitmapCache
import org.yasvara.pentas.data.AppSettings
import org.yasvara.pentas.data.SystemSettings
import org.yasvara.pentas.data.banner.BannerSource
import org.yasvara.pentas.data.banner.GameBannerRepository
import org.yasvara.pentas.data.model.AppRef
import org.yasvara.pentas.data.repo.InstalledAppsRepository
import org.yasvara.pentas.session.SessionService
import org.yasvara.pentas.settings.fpsstats.FpsStatsActivity
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.RoundButton
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.theme.PentasTheme

/** The launcher entry: the game library. */
class LibraryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { PentasTheme { PentasMain() } }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface LibraryDeps {
    fun system(): SystemSettings
    fun settings(): AppSettings
    fun apps(): InstalledAppsRepository
    fun banners(): GameBannerRepository
    fun bitmaps(): BannerBitmapCache
}

private fun gamesOf(ctx: Context, system: SystemSettings): Map<String, String> {
    val pm = ctx.packageManager
    system.syncDetected(pm)
    return system.games.mapNotNull { pkg ->
        runCatching {
            val app = pm.getApplicationInfo(pkg, 0)
            pkg to pm.getApplicationLabel(app).toString().ifBlank { pkg }
        }.getOrNull()
    }.sortedBy { it.second.lowercase() }.toMap()
}

internal fun matchesGame(query: String, label: String, pkg: String): Boolean {
    val term = query.trim()
    return term.isEmpty() || label.contains(term, ignoreCase = true) ||
        pkg.contains(term, ignoreCase = true)
}

@Composable
internal fun Library(
    cachedGames: Map<String, String>,
    onLoaded: (Map<String, String>) -> Unit,
    insights: @Composable () -> Unit,
) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val deps = remember { EntryPointAccessors.fromApplication(ctx.applicationContext, LibraryDeps::class.java) }
    var rev by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { rev++ }
    val labels by produceState(cachedGames, rev) {
        value = withContext(Dispatchers.IO) { gamesOf(ctx, deps.system()) }
        onLoaded(value)
    }
    val games = labels.keys.toList()
    val live = remember(rev) { Settings.System.getString(ctx.contentResolver, SessionService.KEY_SESSION_LIVE).orEmpty() }
    val ordered = if (live in games) listOf(live) + games.filterNot { it == live } else games
    val searchVisible = games.size >= 5 || query.isNotEmpty()
    val shown = ordered.filter { matchesGame(query, labels.getValue(it), it) }
    Screen("Games", onBack = null, bottomBar = true, actions = {
        RoundButton(R.drawable.sym_tune, "Global settings", { ctx.startActivity(Intent(ctx, GlobalActivity::class.java)) }, size = 48.dp)
        if (games.isNotEmpty()) {
            RoundButton(R.drawable.sym_add, "Add a game", { adding = true }, size = 48.dp, active = true)
        }
    }) {
        if (searchVisible) Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(CircleShape).background(cs.surfaceContainerHigh)
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Glyph(R.drawable.sym_search, cs.onSurfaceVariant, 20.dp)
            BasicTextField(
                query, { query = it },
                Modifier.weight(1f).heightIn(min = 52.dp).semantics { contentDescription = "Find a game" },
                singleLine = true, textStyle = label(15.sp).copy(color = cs.onSurface), cursorBrush = SolidColor(cs.primary),
                decorationBox = { field ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) Text("Find a game", style = label(15.sp), color = cs.onSurfaceVariant)
                        field()
                    }
                },
            )
            if (query.isNotEmpty()) RoundButton(R.drawable.sym_close, "Clear search", { query = "" }, size = 48.dp)
        }
        if (games.isEmpty()) Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainer).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Glyph(R.drawable.sym_videogame_asset, cs.primary, 28.dp)
            Text("Build your library", style = label(19.sp, 600), color = cs.onSurface)
            Text("Add a game to keep its launch and controls together.",
                style = label(13.sp), color = cs.onSurfaceVariant)
        }
        if (query.isBlank()) shown.firstOrNull()?.let { pkg ->
            Text(if (pkg == live) "Playing now" else "Ready to play", style = label(14.sp, 650), color = cs.primary,
                modifier = Modifier.padding(start = 4.dp, top = 6.dp))
            key(pkg) { GameCard(pkg, labels.getValue(pkg), pkg == live, deps, Modifier.fillMaxWidth(), featured = true) }
        }
        if (query.isBlank() && games.size in 1..4) insights()
        val others = if (query.isBlank()) shown.drop(1) else shown
        if (others.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(if (query.isBlank()) "More games" else "Search results",
                    style = label(20.sp, 600), color = cs.onSurface, modifier = Modifier.weight(1f))
                Text(others.size.toString(), style = label(14.sp, 650), color = cs.onSecondaryContainer,
                    modifier = Modifier.clip(CircleShape).background(cs.secondaryContainer)
                        .padding(horizontal = 12.dp, vertical = 4.dp))
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = ((maxWidth + 10.dp) / (144.dp * LocalDensity.current.fontScale.coerceAtLeast(1f) + 10.dp)).toInt().coerceIn(1, 4)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    others.chunked(columns).forEach { group ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            group.forEach { pkg -> key(pkg) { GameCard(pkg, labels.getValue(pkg), pkg == live, deps, Modifier.weight(1f)) } }
                            repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        } else if (query.isNotBlank()) {
            Text("No games match your search.", style = label(14.sp), color = cs.onSurfaceVariant, modifier = Modifier.padding(8.dp))
        }
        if (games.isEmpty()) Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).pressable { adding = true }
                .clip(CircleShape).background(cs.primaryContainer).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        ) {
            Glyph(R.drawable.sym_add, cs.onPrimaryContainer, 22.dp)
            Text("Add a game", style = label(15.sp, 600), color = cs.onPrimaryContainer)
        }
    }
    if (adding) AddGameSheet(deps, games.toSet(), onDone = { adding = false; rev++ })
}

@Composable
private fun GameCard(pkg: String, label: String, live: Boolean, deps: LibraryDeps, modifier: Modifier, featured: Boolean = false) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val cs = MaterialTheme.colorScheme
    val pm = ctx.packageManager
    val icon by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, pkg, pm) {
        value = withContext(Dispatchers.IO) {
            runCatching { pm.getApplicationIcon(pkg).toBitmap(144, 144).asImageBitmap() }.getOrNull()
        }
    }
    val banner by produceState<android.graphics.Bitmap?>(null, pkg) {
        value = withContext(Dispatchers.IO) {
            val banners = deps.banners()
            val cached = banners.getCached(pkg)?.localPath?.let { deps.bitmaps().get(it) }
            if (cached != null || !deps.settings().bannerAutoFetch) cached
            else banners.getOrFetch(pkg, BannerSource.fromKey(deps.settings().bannerSource))
                ?.localPath?.let { deps.bitmaps().get(it) }
        }
    }
    val launchGame: () -> Unit = {
        try {
            val launch = pm.getLaunchIntentForPackage(pkg)
                ?: throw android.content.ActivityNotFoundException()
            ctx.startActivity(launch)
            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        } catch (_: android.content.ActivityNotFoundException) {
            showLaunchError(ctx)
        } catch (_: SecurityException) {
            showLaunchError(ctx)
        }
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        GameArtwork(label, icon, banner, live, featured, onSettings = { GameActivity.start(ctx, pkg) }, onPlay = launchGame)
        if (featured) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledTonalButton(
                    onClick = { GameActivity.start(ctx, pkg) },
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                    shape = RoundedCornerShape(6.dp, 6.dp, 6.dp, 26.dp),
                ) {
                    Glyph(R.drawable.sym_tune, cs.onSecondaryContainer, 20.dp)
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.library_controls))
                }
                Button(
                    onClick = launchGame,
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                    shape = RoundedCornerShape(6.dp, 6.dp, 26.dp, 6.dp),
                ) {
                    Glyph(R.drawable.sym_play_arrow, cs.onPrimary, 22.dp)
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(if (live) R.string.library_resume else R.string.library_play))
                }
            }
        }
    }
}

private fun showLaunchError(context: android.content.Context) {
    android.widget.Toast.makeText(context, R.string.library_unavailable, android.widget.Toast.LENGTH_SHORT).show()
}

@Composable
private fun GameArtwork(
    label: String,
    icon: androidx.compose.ui.graphics.ImageBitmap?,
    banner: android.graphics.Bitmap?,
    live: Boolean,
    featured: Boolean,
    onSettings: () -> Unit,
    onPlay: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val minHeight = (if (featured) 192.dp else 128.dp) * fontScale.coerceAtLeast(1f)
        val cardHeight = if (featured) (maxWidth / 1.85f).coerceAtMost(280.dp) else maxWidth / 1.25f
        Box(
            Modifier.fillMaxWidth().height(cardHeight.coerceAtLeast(minHeight))
                .clip(if (featured) RoundedCornerShape(28.dp, 28.dp, 6.dp, 6.dp) else RoundedCornerShape(28.dp))
                .pressable { onSettings() }
                .background(cs.surfaceContainer),
        ) {
            banner?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                0f to if (banner == null) cs.secondaryContainer else Color.Transparent,
                0.70f to cs.surfaceContainer.copy(alpha = 0.90f),
                1f to cs.surfaceContainer,
            )))
            Column(Modifier.align(Alignment.BottomStart).padding(if (featured) 20.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                icon?.let { Image(it, null, Modifier.size(if (featured) 44.dp else 36.dp).clip(RoundedCornerShape(10.dp))) }
                Text(label, style = label(if (featured) 22.sp else 14.sp, 600), color = cs.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!featured) {
                val action = stringResource(if (live) R.string.library_resume else R.string.library_play)
                Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                    RoundButton(R.drawable.sym_play_arrow, "$action $label", onPlay, size = 48.dp, active = true)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddGameSheet(deps: LibraryDeps, existing: Set<String>, onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    var all by remember { mutableStateOf(emptyList<AppRef>()) }
    var query by rememberSaveable { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        all = withContext(Dispatchers.IO) { deps.apps().launchableApps().filter { it.packageName !in existing } }
        loading = false
    }
    val matches = all.filter { matchesGame(query, it.label, it.packageName) }
    ModalBottomSheet(onDismissRequest = onDone, containerColor = cs.surfaceContainerLow) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth().height(48.dp).clip(CircleShape).background(cs.surfaceContainerHigh).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Glyph(R.drawable.sym_search, cs.onSurfaceVariant, 20.dp)
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Search apps", style = label(15.sp), color = cs.onSurfaceVariant)
                    BasicTextField(query, { query = it }, Modifier.fillMaxWidth().semantics { contentDescription = "Search apps" }, singleLine = true,
                        textStyle = label(15.sp).copy(color = cs.onSurface), cursorBrush = SolidColor(cs.primary))
                }
            }
            if (loading || matches.isEmpty()) Text(
                if (loading) "Loading apps…" else if (query.isBlank()) "No more apps to add" else "No apps match your search",
                Modifier.padding(16.dp), style = label(13.sp), color = cs.onSurfaceVariant,
            ) else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(matches, key = { it.packageName }) { app ->
                    val bmp = remember(app.packageName) { app.icon?.toBitmap(96, 96)?.asImageBitmap() }
                    Row(
                        Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(16.dp))
                            .clickable {
                                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                deps.system().addGame(app.packageName)
                                onDone()
                            }.padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        bmp?.let { Image(it, null, Modifier.size(40.dp)) }
                        Text(app.label, style = label(15.sp, 550), color = cs.onSurface,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
