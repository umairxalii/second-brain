package io.github.umairxalii.secondbrain.app

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlinx.coroutines.launch

class App : Application() { override fun onCreate() { super.onCreate(); boot(this) } }
fun boot(c: android.content.Context) { Net.cache = File(c.filesDir, "saved"); C.init(c); Secrets.init(c); Store.init(c); Sync.init(c); Claude.init(c); Cal.init(c); Recorder.init(c); Update.init(c); Reminders.init(c); Reminders.soon() }

object Nav {
    val stack = mutableStateListOf("home")
    val route get() = stack.last()
    val tabs = listOf("home", "myday", "tasks", "more")
    fun go(r: String) { if (r.substringBefore(':') == "settings") { look = false; settings = r.substringAfter(':', "general"); return }; settings = null; if (r == "appearance") look = true else if (r in tabs) { stack.clear(); if (r != "home") stack += "home"; stack += r } else if (route != r) stack += r }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    /** The Appearance sheet opens over the page you are on, with that page blurred behind it. */
    var look by mutableStateOf(false)
    /** The open Settings section, or null when Settings is closed. "settings:sync" opens a section directly. */
    var settings by mutableStateOf<String?>(null)
    var capture by mutableStateOf(false); var captureText by mutableStateOf("")
    val snack = SnackbarHostState()
    fun say(m: String, action: String? = null, onAction: (() -> Unit)? = null) {
        if (m.isEmpty()) return
        appScope.launch {
            snack.currentSnackbarData?.dismiss()
            val r = snack.showSnackbar(m, actionLabel = action, duration = if (action != null) SnackbarDuration.Long else SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) onAction?.invoke()
        }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) { super.onCreate(b); enableEdgeToEdge(); if (b == null) handle(intent); setContent { SecondBrain() } }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); handle(i) }
    private fun handle(i: Intent?) { i?.getStringExtra("route")?.let { if (it == "capture") { Nav.settings = null; Nav.capture = true } else { Nav.capture = false; Nav.go(it) } }; if (i?.action == Intent.ACTION_SEND) { Nav.settings = null; Nav.captureText = listOfNotNull(i.getStringExtra(Intent.EXTRA_SUBJECT), i.getStringExtra(Intent.EXTRA_TEXT)).joinToString(" ").take(2000); Nav.capture = true } }
    override fun onResume() { super.onResume(); Reminders.soon(); appScope.launch { Sync.run() }; appScope.launch { Cal.load() }; appScope.launch { Update.check() } }
    override fun onStop() { super.onStop(); appScope.launch { Store.saveNow(); Sync.run() } }
}

/** The clock and battery icons follow the app's own light or dark choice, not the phone's. Otherwise they are white on white when the phone is dark and the app is set to Light. */
@Composable private fun BarIcons() { val a = LocalContext.current as? ComponentActivity; val d = C.dark; LaunchedEffect(a, d) { a?.enableEdgeToEdge(SystemBarStyle.auto(0, 0) { d }, SystemBarStyle.auto(0xE6FFFFFF.toInt(), 0x801B1B1B.toInt()) { d }) } }
@Composable fun SecondBrain() = AppTheme { BarIcons()
    BackHandler(Nav.stack.size > 1) { Nav.back() }
    val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    Scaffold(if (Nav.look || Nav.settings != null) Modifier.blur(10.dp) else Modifier, containerColor = C.bg, snackbarHost = { if (Nav.settings == null) SnackbarHost(Nav.snack) }, bottomBar = { Tabs() }) { pad ->
        Box(Modifier.padding(pad).consumeWindowInsets(pad).imePadding().fillMaxSize()) { holder.SaveableStateProvider(Nav.route) { Screen(Nav.route) } } }
    if (Nav.capture) CaptureSheet()
    if (Nav.look) LookSheet { Nav.look = false }
    Nav.settings?.let { t -> SettingsSheet(t, { Nav.settings = it }) { Nav.settings = null } }
}
@Composable private fun Tabs() = Column {
    HorizontalDivider(thickness = 1.dp, color = C.line)
    NavigationBar(containerColor = C.card, tonalElevation = 0.dp) {
        @Composable fun RowScope.tab(r: String, l: String, i: androidx.compose.ui.graphics.vector.ImageVector) = NavigationBarItem(Nav.route == r, { Nav.go(r) }, { Icon(i, null) }, label = { Text(l, fontSize = 13.sp, maxLines = 1) }, modifier = Modifier.testTag("tab-$r"), colors = NavigationBarItemDefaults.colors(selectedIconColor = C.text, selectedTextColor = C.text, unselectedIconColor = C.muted, unselectedTextColor = C.muted, indicatorColor = C.soft))
        tab("home", "Home", Icons.Outlined.Home); tab("myday", "My Day", Icons.Outlined.WbSunny)
        NavigationBarItem(false, { Nav.capture = true }, { Icon(Icons.Outlined.AddCircle, null, tint = C.text, modifier = Modifier.size(32.dp)) }, label = { Text("Capture", fontSize = 13.sp, maxLines = 1) }, modifier = Modifier.testTag("capture"), colors = NavigationBarItemDefaults.colors(unselectedTextColor = C.muted))
        tab("tasks", "Tasks", Icons.Outlined.CheckBox); tab("more", "More", Icons.Outlined.Menu)
    }
}
@Composable fun Screen(r: String) = when {
    r.startsWith("item:") -> ItemScreen(r.drop(5)); r.startsWith("nb:") -> NotebookScreen(r.drop(3)); r.startsWith("chat:") -> ChatScreen(r.drop(5)); r.startsWith("job:") -> JobScreen(r.drop(4)); r.startsWith("quran:") -> QuranScreen(r.drop(6).toIntOrNull() ?: 1)
    else -> when (r) { "home" -> HomeScreen(); "myday" -> MyDayScreen(); "tasks" -> TasksScreen(); "more" -> MoreScreen(); "calendar" -> CalendarScreen(); "personal" -> PersonalScreen(); "inbox" -> InboxScreen(); "projects" -> ProjectsScreen(); "companies" -> CompaniesScreen(); "notes" -> NotesScreen(); "resources" -> ResourcesScreen(); "archive" -> ArchiveScreen(); "search" -> SearchScreen()
        "notetaker" -> NotetakerScreen(); "jobs" -> JobsScreen(); "interview" -> InterviewScreen(); "claude" -> ClaudeScreen(); "notebooks" -> NotebooksScreen(); "study" -> StudyScreen(); "habits" -> HabitsScreen(); "gym" -> GymScreen(); "food" -> FoodScreen(); "azkar" -> AzkarScreen(); "reminders" -> RemindersScreen(); "widgets" -> WidgetsScreen(); else -> HomeScreen() } }
