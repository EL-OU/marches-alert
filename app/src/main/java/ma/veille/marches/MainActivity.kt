@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package ma.veille.marches

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.CalendarContract
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ---------- Colors (from the design) ----------
val Bg = Color(0xFFF5F6FA)
val Ink = Color(0xFF1E1E2D)
val Muted = Color(0xFF9A9AB0)
val Purple = Color(0xFF7B7FF6)
val PurpleLight = Color(0xFFA996F8)
val Yellow = Color(0xFFFFF3D9)
val YellowDeep = Color(0xFFF5B640)
val BlueSoft = Color(0xFFDDEBFF)
val BlueDeep = Color(0xFF4F8DF5)
val PinkSoft = Color(0xFFFFE3E6)
val PinkDeep = Color(0xFFF0627A)
val Mint = Color(0xFF7FD8BE)
val BarBlue = Color(0xFFA9D6F5)

val LocalS = staticCompositionLocalOf { Strings.FR }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Prefs.active(this)) Work.schedule(this)
        setContent { App() }
    }
}

@Composable
fun App() {
    val ctx = LocalContext.current
    var lang by remember { mutableStateOf(Prefs.lang(ctx)) }
    val s = Strings.of(lang)
    var tab by remember { mutableIntStateOf(0) }
    var items by remember { mutableStateOf(Store.load(ctx)) }
    var checking by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Cons?>(null) }
    var stamp by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    fun reload() { items = Store.load(ctx); stamp++ }
    fun checkNow() {
        if (checking) return
        checking = true
        scope.launch {
            val n = withContext(Dispatchers.IO) { Checker.run(ctx, true) }
            reload()
            checking = false
            Toast.makeText(ctx, Strings.of(Prefs.lang(ctx)).newResults(n), Toast.LENGTH_SHORT).show()
        }
    }
    fun toggleFav(c: Cons) {
        Store.toggleFav(ctx, c.uid)
        reload()
        selected = items.firstOrNull { it.uid == c.uid }
    }

    CompositionLocalProvider(
        LocalS provides s,
        LocalLayoutDirection provides if (s.isAr) LayoutDirection.Rtl else LayoutDirection.Ltr,
    ) {
        MaterialTheme(colorScheme = lightColorScheme(primary = Purple, secondary = PurpleLight, background = Bg, surface = Color.White)) {
            Scaffold(
                containerColor = Bg,
                bottomBar = { BottomBar(tab, checking, onTab = { tab = it; reload() }, onPlus = { checkNow() }) },
            ) { pad ->
                Box(Modifier.padding(pad).fillMaxSize()) {
                    when (tab) {
                        0 -> HomeScreen(items, checking, stamp, onOpen = { selected = it }, onSeeAll = { tab = 1 }, onRefresh = { checkNow() })
                        1 -> ListScreen(items, favOnly = false, onOpen = { selected = it }, onFav = { toggleFav(it) })
                        2 -> ListScreen(items, favOnly = true, onOpen = { selected = it }, onFav = { toggleFav(it) })
                        else -> SettingsScreen(
                            checking = checking,
                            onLang = { lang = it },
                            onSaved = { reload(); checkNow() },
                            onCheck = { checkNow() },
                        )
                    }
                }
            }
            selected?.let { c ->
                DetailDialog(c, onDismiss = { selected = null }, onFav = { toggleFav(c) })
            }
        }
    }
}

// ---------- Bottom bar (icons + purple "+" button like the design) ----------
@Composable
fun BottomBar(tab: Int, checking: Boolean, onTab: (Int) -> Unit, onPlus: () -> Unit) {
    val s = LocalS.current
    Surface(color = Color.White, shadowElevation = 12.dp) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            NavIcon(Icons.Outlined.Home, s.home, tab == 0) { onTab(0) }
            NavIcon(Icons.Outlined.Search, s.list, tab == 1) { onTab(1) }
            NavIcon(Icons.Outlined.FavoriteBorder, s.favs, tab == 2) { onTab(2) }
            NavIcon(Icons.Outlined.Settings, s.settings, tab == 3) { onTab(3) }
            Box(
                Modifier.size(52.dp).shadow(8.dp, CircleShape).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(Purple, PurpleLight))).clickable { onPlus() },
                contentAlignment = Alignment.Center,
            ) {
                if (checking) CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.5.dp)
                else Icon(Icons.Filled.Add, s.checkNow, tint = Color.White, modifier = Modifier.size(28.dp))
            }
        }
    }
}

@Composable
fun NavIcon(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable { onClick() }.padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = if (active) Purple else Muted, modifier = Modifier.size(26.dp))
        Text(label, fontSize = 10.sp, color = if (active) Purple else Muted, maxLines = 1)
    }
}

// ---------- Home / dashboard ----------
fun startOfDay(t: Long): Long = Calendar.getInstance().apply {
    timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

@Composable
fun HomeScreen(items: List<Cons>, checking: Boolean, stamp: Int, onOpen: (Cons) -> Unit, onSeeAll: () -> Unit, onRefresh: () -> Unit) {
    val s = LocalS.current
    val ctx = LocalContext.current
    val now = System.currentTimeMillis()
    val today = startOfDay(now)
    val weekStart = today - 6 * Checker.DAY
    val todayItems = items.filter { it.firstSeen >= today }
    val matchesToday = todayItems.count { it.matched }
    val aoToday = todayItems.count { it.type == "AO" }
    val bcToday = todayItems.count { it.type == "BC" }
    val week = items.filter { it.firstSeen >= weekStart }
    val weekPct = if (week.isEmpty()) 0 else week.count { it.matched } * 100 / week.size
    val favs = items.filter { it.fav && it.deadline > now }
    val soon = favs.count { it.deadline - now <= 7 * Checker.DAY }
    val soonPct = if (favs.isEmpty()) 0 else soon * 100 / favs.size
    val latest = items.filter { it.matched }.sortedWith(compareByDescending<Cons> { it.firstSeen }.thenByDescending { it.deadline }).take(4)
    var chartTab by remember { mutableIntStateOf(0) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Menu, null, tint = Ink)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, s.checkNow, tint = Ink) }
            Icon(Icons.Filled.Notifications, null, tint = PinkDeep)
        }
        Text(s.brand, Modifier.fillMaxWidth().padding(top = 6.dp), color = Muted, fontSize = 12.sp, letterSpacing = 1.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(s.hello, Modifier.fillMaxWidth(), color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        val last = Prefs.lastCheck(ctx)
        Text(
            if (checking) s.checking else if (last == 0L) s.never
            else s.lastCheck(SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE).format(Date(last)), Prefs.lastTotal(ctx)),
            Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 16.dp), color = Muted, fontSize = 12.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (Prefs.keywords(ctx).isEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = PinkSoft), shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
                Text(s.noKeywords, Modifier.padding(14.dp), color = Ink, fontSize = 13.sp)
            }
        }

        // Stat cards row
        Row(Modifier.fillMaxWidth().height(200.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(24.dp)).background(Yellow).clickable { onSeeAll() }.padding(16.dp)) {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Box(Modifier.size(52.dp).clip(CircleShape).background(Color(0xFFFFE2A8)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Notifications, null, tint = YellowDeep, modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("$matchesToday", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Ink)
                    Text(s.matchesToday, fontSize = 13.sp, color = Muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallStat(Modifier.weight(1f), BlueSoft, BlueDeep, Icons.Filled.List, "$aoToday", s.aoToday)
                SmallStat(Modifier.weight(1f), PinkSoft, PinkDeep, Icons.Filled.ShoppingCart, "$bcToday", s.bcToday)
            }
        }
        Spacer(Modifier.height(14.dp))
        RingCard(Brush.linearGradient(listOf(Purple, PurpleLight)), s.weekProgress, s.weekProgressSub, weekPct)

        // Weekly chart with tabs like Kcal / Water / Steps
        Spacer(Modifier.height(18.dp))
        Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Segmented(listOf(s.all, s.ao, s.bc), chartTab) { chartTab = it }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.weekTitle, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
                        Text(s.weekSub, fontSize = 12.sp, color = Muted)
                    }
                    Icon(Icons.Filled.DateRange, null, tint = Ink)
                }
                Spacer(Modifier.height(10.dp))
                val type = when (chartTab) { 1 -> "AO"; 2 -> "BC"; else -> null }
                val loc = if (s.isAr) Locale("ar") else Locale.FRANCE
                val days = (6 downTo 0).map { today - it * Checker.DAY }
                val counts = days.map { d -> items.count { it.firstSeen >= d && it.firstSeen < d + Checker.DAY && (type == null || it.type == type) } }
                val labels = days.map { SimpleDateFormat("EEE", loc).format(Date(it)).take(3) }
                BarChart(counts, labels, items.isNotEmpty())
            }
        }

        Spacer(Modifier.height(14.dp))
        RingCard(Brush.linearGradient(listOf(BlueDeep, Color(0xFF8CC0FF))), s.deadlinesWeek, s.deadlinesSub, soonPct, "$soon")

        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.latest, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink, modifier = Modifier.weight(1f))
            TextButton(onClick = onSeeAll) { Text(s.seeAll, color = Purple) }
        }
        if (latest.isEmpty()) Text(s.noItems, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
        latest.forEach { ConsCard(it, onOpen = { onOpen(it) }, onFav = null) ; Spacer(Modifier.height(10.dp)) }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun SmallStat(modifier: Modifier, bg: Color, tint: Color, icon: ImageVector, value: String, label: String) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(bg).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(value, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = Ink)
            Text(label, fontSize = 11.sp, color = Muted, maxLines = 2)
        }
    }
}

@Composable
fun RingCard(brush: Brush, title: String, sub: String, pct: Int, center: String? = null) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(brush).padding(horizontal = 20.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(sub, color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
        }
        Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val st = 9.dp.toPx()
                val sz = Size(size.width - st, size.height - st)
                val tl = Offset(st / 2, st / 2)
                drawArc(Color.White.copy(alpha = 0.3f), 0f, 360f, false, tl, sz, style = Stroke(st))
                drawArc(Color.White, -90f, 360f * pct.coerceIn(0, 100) / 100f, false, tl, sz, style = Stroke(st, cap = StrokeCap.Round))
            }
            Text(center ?: "$pct%", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }
    }
}

@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Bg).padding(4.dp)) {
        options.forEachIndexed { i, label ->
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (i == selected) Purple else Color.Transparent)
                    .clickable { onSelect(i) }.padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, color = if (i == selected) Color.White else Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
        }
    }
}

@Composable
fun BarChart(values: List<Int>, labels: List<String>, hasData: Boolean) {
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    val colors = listOf(BarBlue, Mint, BarBlue, Mint, BarBlue, Mint, Purple)
    Row(Modifier.fillMaxWidth().height(190.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
        values.forEachIndexed { i, v ->
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                Text(if (hasData) "$v" else "", fontSize = 11.sp, color = Muted)
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier.width(18.dp).fillMaxHeight(0.8f * v / max + 0.03f)
                        .clip(RoundedCornerShape(9.dp)).background(colors[i % colors.size])
                )
                Spacer(Modifier.height(6.dp))
                Text(labels[i], fontSize = 11.sp, color = Muted, maxLines = 1)
            }
        }
    }
}

// ---------- Consultation card ----------
@Composable
fun DeadlineChip(c: Cons) {
    val s = LocalS.current
    if (c.deadline <= 0) return
    val now = System.currentTimeMillis()
    val days = ((c.deadline - now) / Checker.DAY).toInt()
    val (bg, fg, txt) = when {
        c.deadline < now -> Triple(Color(0xFFEDEDF2), Muted, s.expired)
        days <= 2 -> Triple(PinkSoft, PinkDeep, s.daysLeft(days))
        days <= 7 -> Triple(Yellow, Color(0xFFB7791F), s.daysLeft(days))
        else -> Triple(Color(0xFFE5F7F0), Color(0xFF2E9E78), s.daysLeft(days))
    }
    Text(txt, Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 10.dp, vertical = 4.dp), color = fg, fontSize = 11.sp, fontWeight = FontWeight.Medium)
}

@Composable
fun TypeBadge(type: String) {
    val s = LocalS.current
    val (bg, fg) = if (type == "BC") PinkSoft to PinkDeep else BlueSoft to BlueDeep
    Text(s.typeName(type), Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 10.dp, vertical = 4.dp), color = fg, fontSize = 11.sp, fontWeight = FontWeight.Medium)
}

@Composable
fun ConsCard(c: Cons, onOpen: () -> Unit, onFav: (() -> Unit)?) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(20.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth().clickable { onOpen() },
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TypeBadge(c.type)
                Spacer(Modifier.width(6.dp))
                DeadlineChip(c)
                Spacer(Modifier.weight(1f))
                if (c.matched) Box(Modifier.size(8.dp).clip(CircleShape).background(Purple))
                if (onFav != null) {
                    IconButton(onClick = onFav, modifier = Modifier.size(34.dp)) {
                        Icon(if (c.fav) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, null, tint = if (c.fav) PinkDeep else Muted)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(c.text, color = Ink, fontSize = 13.sp, maxLines = 4, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
        }
    }
}

// ---------- List & favorites (search + filters) ----------
@Composable
fun ListScreen(items: List<Cons>, favOnly: Boolean, onOpen: (Cons) -> Unit, onFav: (Cons) -> Unit) {
    val s = LocalS.current
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    var type by remember { mutableIntStateOf(0) }
    var mine by remember { mutableStateOf(true) }
    var kw by remember { mutableStateOf<String?>(null) }
    var openOnly by remember { mutableStateOf(false) }
    val kws = Prefs.keywords(ctx)
    val now = System.currentTimeMillis()

    val q = Match.norm(query)
    val shown = items.asSequence()
        .filter { !favOnly || it.fav }
        .filter { favOnly || !mine || it.matched }
        .filter { when (type) { 1 -> it.type == "AO"; 2 -> it.type == "BC"; else -> true } }
        .filter { kw == null || Match.norm(it.text).contains(Match.norm(kw!!)) }
        .filter { !openOnly || it.deadline == 0L || it.deadline > now }
        .filter { q.isEmpty() || Match.norm(it.text).contains(q) }
        .sortedWith(
            if (favOnly) compareBy<Cons> { if (it.deadline in 1 until now) Long.MAX_VALUE else if (it.deadline == 0L) Long.MAX_VALUE - 1 else it.deadline }
            else compareByDescending<Cons> { it.firstSeen }.thenBy { if (it.deadline == 0L) Long.MAX_VALUE else it.deadline }
        )
        .toList()

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text(if (favOnly) s.favs else s.list, Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 12.dp),
            fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Ink, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            placeholder = { Text(s.search, fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, null) } },
            singleLine = true, shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Color.White, focusedContainerColor = Color.White, unfocusedBorderColor = Color.Transparent),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Segmented(listOf(s.all, s.aoToday, s.bcToday), type) { type = it }
        FlowRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!favOnly) FilterChip(selected = mine, onClick = { mine = !mine }, label = { Text(s.onlyMine) },
                leadingIcon = if (mine) { { Icon(Icons.Filled.Check, null, Modifier.size(16.dp)) } } else null)
            FilterChip(selected = openOnly, onClick = { openOnly = !openOnly }, label = { Text(s.deadlineLabel + " ✓") })
            kws.forEach { k ->
                FilterChip(selected = kw == k, onClick = { kw = if (kw == k) null else k }, label = { Text(k, maxLines = 1) })
            }
        }
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (favOnly) s.noFavs else s.noItems, color = Muted, fontSize = 14.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(24.dp))
            }
        } else {
            Text("${shown.size}", color = Muted, fontSize = 12.sp)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                items(shown, key = { it.uid }) { c -> ConsCard(c, onOpen = { onOpen(c) }, onFav = { onFav(c) }) }
            }
        }
    }
}

// ---------- Detail dialog ----------
@Composable
fun DetailDialog(c: Cons, onDismiss: () -> Unit, onFav: () -> Unit) {
    val s = LocalS.current
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) { TypeBadge(c.type); Spacer(Modifier.width(6.dp)); DeadlineChip(c) }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (c.deadline > 0) {
                    Text(s.deadlineLabel + " : " + SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(Date(c.deadline)),
                        fontWeight = FontWeight.Bold, color = Ink, fontSize = 14.sp)
                    Spacer(Modifier.height(8.dp))
                }
                Text(c.text, color = Ink, fontSize = 14.sp, lineHeight = 20.sp)
                Spacer(Modifier.height(16.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionPill(Icons.Filled.ExitToApp, s.open, Purple) {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(c.link)))
                    }
                    ActionPill(Icons.Filled.Share, s.share, BlueDeep) {
                        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, c.text + "\n\n" + c.link)
                        ctx.startActivity(Intent.createChooser(i, s.share))
                    }
                    if (c.deadline > 0) ActionPill(Icons.Filled.DateRange, s.addCalendar, Color(0xFF2E9E78)) { addToCalendar(ctx, c) }
                    ActionPill(if (c.fav) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, if (c.fav) s.favRemove else s.favAdd, PinkDeep) { onFav() }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(s.close, color = Purple) } },
    )
}

@Composable
fun ActionPill(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.12f)).clickable { onClick() }.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

fun addToCalendar(ctx: Context, c: Cons) {
    try {
        val i = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, "Date limite : " + c.text.take(80))
            .putExtra(CalendarContract.Events.DESCRIPTION, c.text + "\n" + c.link)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, c.deadline - 3600_000L)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, c.deadline)
        ctx.startActivity(i)
    } catch (_: Exception) { }
}

// ---------- Settings ----------
@Composable
fun SettingsScreen(checking: Boolean, onLang: (String) -> Unit, onSaved: () -> Unit, onCheck: () -> Unit) {
    val s = LocalS.current
    val ctx = LocalContext.current
    val p = Prefs.p(ctx)
    var keywords by remember { mutableStateOf(Prefs.keywordsRaw(ctx)) }
    var exclude by remember { mutableStateOf(Prefs.excludeRaw(ctx)) }
    var interval by remember { mutableIntStateOf(Prefs.interval(ctx)) }
    var notifyAo by remember { mutableStateOf(Prefs.notifyAo(ctx)) }
    var notifyBc by remember { mutableStateOf(Prefs.notifyBc(ctx)) }
    var remind by remember { mutableIntStateOf(Prefs.remindDays(ctx)) }
    var lang by remember { mutableStateOf(Prefs.lang(ctx)) }

    val fieldColors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Color.White, focusedContainerColor = Color.White)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Text(s.settings, Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 12.dp), fontWeight = FontWeight.Bold, fontSize = 20.sp,
            color = Ink, textAlign = androidx.compose.ui.text.style.TextAlign.Center)

        Section(s.keywords) {
            OutlinedTextField(keywords, { keywords = it }, placeholder = { Text(s.keywordsHint, fontSize = 13.sp) },
                minLines = 4, shape = RoundedCornerShape(16.dp), colors = fieldColors, modifier = Modifier.fillMaxWidth())
        }
        Section(s.exclude) {
            OutlinedTextField(exclude, { exclude = it }, placeholder = { Text(s.excludeHint, fontSize = 13.sp) },
                minLines = 2, shape = RoundedCornerShape(16.dp), colors = fieldColors, modifier = Modifier.fillMaxWidth())
        }
        Section(s.interval) {
            val opts = listOf(15, 30, 60, 120)
            Segmented(opts.map { s.minutes(it) }, opts.indexOf(interval).coerceAtLeast(0)) { interval = opts[it] }
        }
        Section(s.notifTypes) {
            SwitchRow(s.aoToday, notifyAo) { notifyAo = it }
            SwitchRow(s.bcToday, notifyBc) { notifyBc = it }
        }
        Section(s.remindBefore) {
            val opts = listOf(1, 2, 3, 7)
            Segmented(opts.map { s.days(it) }, opts.indexOf(remind).coerceAtLeast(0)) { remind = opts[it] }
        }
        Section(s.language) {
            Segmented(listOf("Français", "العربية"), if (lang == "ar") 1 else 0) {
                lang = if (it == 1) "ar" else "fr"
                p.edit().putString("lang", lang).apply()
                onLang(lang)
            }
        }

        Spacer(Modifier.height(18.dp))
        Button(
            onClick = {
                p.edit().putString("keywords", keywords).putString("exclude", exclude).putInt("interval", interval)
                    .putBoolean("notifyAo", notifyAo).putBoolean("notifyBc", notifyBc).putInt("remindDays", remind)
                    .putBoolean("active", true).apply()
                Store.rematch(ctx)
                Work.schedule(ctx)
                Toast.makeText(ctx, s.saved, Toast.LENGTH_SHORT).show()
                onSaved()
            },
            shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(54.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Purple),
        ) { Icon(Icons.Filled.Check, null); Spacer(Modifier.width(8.dp)); Text(s.save, fontSize = 16.sp) }

        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onCheck, enabled = !checking, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(50.dp)) {
            Icon(Icons.Filled.Refresh, null); Spacer(Modifier.width(8.dp)); Text(if (checking) s.checking else s.checkNow)
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = {
            try {
                ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName)))
            } catch (_: Exception) {
                ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(50.dp)) {
            Icon(Icons.Filled.Warning, null); Spacer(Modifier.width(8.dp)); Text(s.battery, maxLines = 1)
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Checker.BASE))) },
            shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(50.dp)) {
            Icon(Icons.Filled.ExitToApp, null); Spacer(Modifier.width(8.dp)); Text(s.portal, maxLines = 1)
        }

        val last = Prefs.lastCheck(ctx)
        Spacer(Modifier.height(14.dp))
        Text(if (last == 0L) s.never else s.lastCheck(SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE).format(Date(last)), Prefs.lastTotal(ctx)),
            color = Muted, fontSize = 12.sp)
        val err = Prefs.lastError(ctx)
        if (err.isNotEmpty()) Text(s.errorLabel + " : " + err, color = PinkDeep, fontSize = 12.sp)
        Text("v2.0", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp, bottom = 28.dp))
    }
}

@Composable
fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Spacer(Modifier.height(14.dp))
    Text(title, fontWeight = FontWeight.SemiBold, color = Ink, fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp))
    Column(content = content)
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(14.dp)).background(Color.White).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Ink, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedTrackColor = Purple))
    }
}
