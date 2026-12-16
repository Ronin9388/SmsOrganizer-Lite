package app.smsorganizer.ui

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.smsorganizer.data.MessageEntity
import app.smsorganizer.domain.Category
import app.smsorganizer.notify.Clip
import app.smsorganizer.ui.theme.PersianPalette
import java.text.SimpleDateFormat
import java.util.*

/** Icons a list can use. Keys are stored in the database, so keep them stable. */
val ListIcons: Map<String, ImageVector> = linkedMapOf(
    "folder" to Icons.Outlined.Folder, "card" to Icons.Outlined.CreditCard, "key" to Icons.Outlined.Key, "receipt" to Icons.Outlined.Receipt,
    "person" to Icons.Outlined.Person, "block" to Icons.Outlined.Block, "star" to Icons.Outlined.Star, "work" to Icons.Outlined.Work,
    "home" to Icons.Outlined.Home, "cart" to Icons.Outlined.ShoppingCart, "plane" to Icons.Outlined.Flight, "health" to Icons.Outlined.Favorite,
    "school" to Icons.Outlined.School, "flag" to Icons.Outlined.Flag,
)

fun iconFor(key: String): ImageVector = ListIcons[key] ?: Icons.Outlined.Folder
fun colorFor(idx: Int) = PersianPalette[idx.coerceIn(0, PersianPalette.lastIndex)].color

private val timeFormats = java.util.concurrent.ConcurrentHashMap<String, java.time.format.DateTimeFormatter>()

/** Called for every visible row, so the formatter is built once per pattern instead of once per row. */
fun formatTime(ts: Long, use24h: Boolean = true): String {
    val zone = java.time.ZoneId.systemDefault()
    val t = java.time.Instant.ofEpochMilli(ts).atZone(zone)
    val same = t.toLocalDate() == java.time.LocalDate.now(zone)
    val pattern = if (same) (if (use24h) "HH:mm" else "h:mm a") else "d MMM"
    val loc = Locale.getDefault()
    return timeFormats.getOrPut("$pattern|$loc") { java.time.format.DateTimeFormatter.ofPattern(pattern, loc) }.format(t)
}

/** Copies a code flagged as sensitive and clears it again after [clearSec] seconds (0 = keep it). */
fun copySensitive(ctx: Context, text: String, clearSec: Int = 30) = Clip.copyCode(ctx, text, clearSec)

/** A rainbow slider: pick a colour like you see it. "Default" goes back to the theme's own colour. */
@Composable
fun HueRow(title: String, hue: Int, onChange: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            if (hue >= 0) TextButton(onClick = { onChange(-1) }) { Text("Default") }
        }
        val rainbow = androidx.compose.ui.graphics.Brush.horizontalGradient((0..6).map { androidx.compose.ui.graphics.Color.hsv(it * 60f % 360f, 0.7f, 0.85f) })
        Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(rainbow))
        Slider(value = if (hue < 0) 0f else hue.toFloat(), onValueChange = { v -> onChange(v.toInt().coerceIn(0, 359)) }, valueRange = 0f..359f)
    }
}

@Composable
fun SectionCard(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = app.smsorganizer.ui.theme.shadowDp(app.smsorganizer.ui.theme.LocalShadow.current, 1), modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(14.dp)) {
            if (title != null) Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
            content()
        }
    }
}

/** A settings group you can fold away, so the page isn't one long wall of switches. */
@Composable
fun Group(title: String, subtitle: String? = null, startOpen: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(startOpen) }
    // Settings search: a section shows when its title, subtitle or any of its words match; it opens by itself, and unless the
    // section's own title matched, only the matching switches inside it are shown.
    val q = LocalSettingsQuery.current
    val headerHit = q.isBlank() || searchMatches(q, title, subtitle)
    if (!headerHit && !searchMatches(q, *(SETTINGS_INDEX[title] ?: emptyList()).toTypedArray())) return
    val shown = open || q.isNotBlank()
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Column {
            Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(if (open) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown, null)
            }
            if (shown) CompositionLocalProvider(LocalSettingsQuery provides (if (headerHit) "" else q)) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), content = content)
            }
        }
    }
}

/** Contact thumbnails, decoded once and kept (small ones, so a few hundred cost little). */
private object PhotoCache {
    private val cache = object : android.util.LruCache<String, ImageBitmap>(300) {}
    private val missing = java.util.Collections.synchronizedSet(HashSet<String>())
    fun peek(uri: String?): ImageBitmap? = uri?.let { cache.get(it) }
    suspend fun load(ctx: Context, uri: String): ImageBitmap? {
        cache.get(uri)?.let { return it }
        if (uri in missing) return null
        val bmp = withContext(Dispatchers.IO) {
            runCatching { ctx.contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it) } }.getOrNull()?.asImageBitmap()
        }
        if (bmp != null) cache.put(uri, bmp) else missing.add(uri)
        return bmp
    }
}

@Composable
fun rememberPhoto(uri: String?): ImageBitmap? {
    val ctx = LocalContext.current
    val bmp by produceState(PhotoCache.peek(uri), uri) { value = if (uri == null) null else PhotoCache.load(ctx, uri) }
    return bmp
}

/** Round avatar: the contact's photo when there is one, otherwise the first letter of the name. */
@Composable
fun Avatar(name: String, photo: String?, size: Dp = 44.dp, modifier: Modifier = Modifier) {
    val bmp = rememberPhoto(photo)
    Box(modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
        if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

@Composable
fun ToggleRow(title: String, subtitle: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val q = LocalSettingsQuery.current
    if (q.isNotBlank() && !searchMatches(q, title, subtitle)) return
    Row(Modifier.fillMaxWidth().clickable(enabled) { onChange(!checked) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange, enabled = enabled)
    }
}

@Composable
fun Tag(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
        modifier = modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 8.dp, vertical = 2.dp))
}

@Composable
fun Swatches(selected: Int, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        PersianPalette.forEachIndexed { i, c ->
            Box(Modifier.size(28.dp).clip(CircleShape).background(c.color).clickable { onPick(i) }
                .then(if (i == selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageRow(
    m: MessageEntity, cat: Category?, tab: TabKey, masked: Boolean, title: String, suggestedName: String?,
    previewLines: Int, compact: Boolean, use24h: Boolean, selected: Boolean, selecting: Boolean,
    onOpen: () -> Unit, onLongPress: () -> Unit, onCopy: (String) -> Unit, onAllow: () -> Unit, onAcceptSuggestion: () -> Unit, photo: String? = null, groupCount: Int = 1, groupUnread: Int = 0,
) {
    val tint = cat?.let { colorFor(it.colorIdx) } ?: MaterialTheme.colorScheme.primary
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background
    Row(Modifier.fillMaxWidth().background(bg).combinedClickable(onClick = onOpen, onLongClick = onLongPress)
        .padding(horizontal = 12.dp, vertical = if (compact) 5.dp else 10.dp)) {
        Box(Modifier.size(if (compact) 32.dp else 40.dp).clip(CircleShape).background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            val bmp = rememberPhoto(if (masked) null else photo)
            if (selected) Icon(Icons.Outlined.Check, "Selected", tint = MaterialTheme.colorScheme.onPrimary)
            else if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Icon(if (masked) Icons.Outlined.Lock else iconFor(cat?.iconKey ?: "folder"), contentDescription = cat?.name, tint = tint)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (m.pinned) Icon(Icons.Outlined.PushPin, "Pinned", Modifier.size(14.dp).padding(end = 2.dp), tint = MaterialTheme.colorScheme.primary)
                Text(if (masked) "Locked message" else title, fontWeight = if (m.seen) FontWeight.Normal else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(formatTime(m.timestamp, use24h), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (masked) {
                Text("Tap to enter your PIN", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(m.body, maxLines = previewLines.coerceAtLeast(1), overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val showChips = m.otp != null || tab == TabKey.Pending || tab == TabKey.New || suggestedName != null || (tab == TabKey.Junk && m.silenced)
                if (showChips && !selecting) Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    m.otp?.let { code ->
                        Button(onClick = { onCopy(code) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)) {
                            Icon(Icons.Outlined.ContentCopy, null, Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)); Text("Copy $code", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    if (tab == TabKey.Pending) Button(onClick = onAllow, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)) { Text("Allow sender", style = MaterialTheme.typography.labelMedium) }
                    if (tab == TabKey.New && cat != null) Tag(cat.name)
                    if (tab == TabKey.Junk && m.silenced) Tag("Silenced")
                    if (suggestedName != null) Tag("AI: $suggestedName? ${(m.suggestedConfidence * 100).toInt()}%", Modifier.clickable(onClick = onAcceptSuggestion))
                }
            }
        }
        if (groupCount > 1) {
            if (groupUnread > 0) Box(Modifier.padding(start = 8.dp, top = 4.dp).defaultMinSize(minWidth = 20.dp, minHeight = 20.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                Text(if (groupUnread > 99) "99+" else "$groupUnread", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 5.dp))
            } else Text("$groupCount", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, top = 4.dp))
        } else if (!m.seen) Box(Modifier.padding(start = 8.dp, top = 6.dp).size(9.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
    }
}

/** What the Settings search box currently holds ("" = no search). */
val LocalSettingsQuery = compositionLocalOf { "" }

private fun searchKey(t: String) = t.replace('\u064A', '\u06CC').replace('\u0643', '\u06A9').replace("\u200C", "").replace(" ", "").lowercase()

/** True when [query] appears in any of [texts], in English or in its Persian translation. */
fun searchMatches(query: String, vararg texts: String?): Boolean {
    val q = searchKey(query)
    if (q.isEmpty()) return true
    return texts.any { t -> t != null && (searchKey(t).contains(q) || searchKey(tr(t)).contains(q)) }
}
