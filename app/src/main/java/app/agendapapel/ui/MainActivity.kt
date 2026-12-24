package app.agendapapel.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.agendapapel.AgendaApp
import app.agendapapel.backup.Backup
import app.agendapapel.data.PageKeys
import app.agendapapel.data.RowEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

class MainActivity : ComponentActivity() {

    /** Pedidos que llegan desde notificaciones: abrir un día o la pregunta de pendientes. */
    private val openRequests = MutableStateFlow<Intent?>(null)

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openRequests.value = intent
        if (Build.VERSION.SDK_INT >= 33 && savedInstanceState == null) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent { AgendaTheme { App(openRequests) } }
        // pantalla completa: oculta también las barras del sistema
        val insets = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        insets.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        lifecycleScope.launch {
            AgendaApp.instance.prefs.fullScreen.collect { on ->
                if (on) insets.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                else insets.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openRequests.value = intent
    }

    override fun onStop() {
        super.onStop()
        val app = AgendaApp.instance
        app.appScope.launch { Backup.autoBackupIfNeeded(app) }
    }

    companion object {
        const val EXTRA_DATE = "date"
        const val EXTRA_CARRY = "carry"
    }
}

private enum class Tab(val label: String) { AGENDA("Agenda"), PENDING("Pendientes"), NOTEBOOKS("Libretas"), SETTINGS("Ajustes") }

@Composable
private fun App(openRequests: MutableStateFlow<Intent?>) {
    val app = AgendaApp.instance
    val repo = app.repo
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableStateOf(Tab.AGENDA) }
    var dateStr by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var notebookId by rememberSaveable { mutableStateOf<Long?>(null) }
    var focusRow by remember { mutableStateOf<Int?>(null) }
    var carryItems by remember { mutableStateOf<List<RowEntity>?>(null) }
    var carryForced by remember { mutableIntStateOf(0) }
    val pending by repo.pending().collectAsState(initial = emptyList())
    val overdueCount = pending.count { (PageKeys.dateOf(it.pageKey) ?: LocalDate.MAX) < LocalDate.now() }
    val date = LocalDate.parse(dateStr)

    // Notificación tocada
    val req by openRequests.collectAsState()
    LaunchedEffect(req) {
        val i = req ?: return@LaunchedEffect
        i.getStringExtra(MainActivity.EXTRA_DATE)?.let {
            dateStr = it; tab = Tab.AGENDA; notebookId = null
        }
        if (i.getBooleanExtra(MainActivity.EXTRA_CARRY, false)) carryForced++
        openRequests.value = null
    }

    // Una vez por día (o al tocar el resumen matinal): ¿qué pendientes pasás a hoy?
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(carryForced) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val today = LocalDate.now().toString()
            if (app.prefs.lastCarryDate != today || carryForced > 0) {
                val items = repo.overdue()
                if (items.isNotEmpty()) carryItems = items
                else app.prefs.lastCarryDate = today
            }
        }
    }

    val fullScreen by app.prefs.fullScreen.collectAsState()
    BackHandler(enabled = fullScreen || notebookId != null || tab != Tab.AGENDA) {
        if (fullScreen) app.prefs.setFullScreen(false)
        else if (notebookId != null) notebookId = null else tab = Tab.AGENDA
    }
    LaunchedEffect(tab, notebookId) {
        val showsPage = tab == Tab.AGENDA || (tab == Tab.NOTEBOOKS && notebookId != null)
        if (!showsPage) app.prefs.setFullScreen(false)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (!fullScreen) NavigationBar(containerColor = PaperDark) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = {
                            if (t == tab && t == Tab.NOTEBOOKS) notebookId = null
                            tab = t
                            focusRow = null
                        },
                        icon = {
                            when (t) {
                                Tab.AGENDA -> Icon(Icons.Filled.DateRange, null)
                                Tab.PENDING -> BadgedBox(badge = { if (overdueCount > 0) Badge { Text("$overdueCount") } }) {
                                    Icon(Icons.Filled.CheckCircle, null)
                                }
                                Tab.NOTEBOOKS -> Icon(Icons.AutoMirrored.Filled.List, null)
                                Tab.SETTINGS -> Icon(Icons.Filled.Settings, null)
                            }
                        },
                        label = { Text(t.label) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = Paper),
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when (tab) {
                Tab.AGENDA -> AgendaScreen(
                    date = date,
                    onDate = { dateStr = it.toString(); focusRow = null },
                    snackbar = snackbar,
                    scrollToRow = focusRow,
                )
                Tab.PENDING -> PendingScreen(
                    snackbar = snackbar,
                    onOpenDay = { d, row -> dateStr = d.toString(); focusRow = row; tab = Tab.AGENDA },
                    onOpenNotebook = { id, row -> notebookId = id; focusRow = row; tab = Tab.NOTEBOOKS },
                )
                Tab.NOTEBOOKS -> {
                    val id = notebookId
                    if (id == null) NotebooksScreen(onOpen = { notebookId = it; focusRow = null })
                    else NotebookScreen(id, snackbar, onBack = { notebookId = null }, scrollToRow = focusRow)
                }
                Tab.SETTINGS -> SettingsScreen(snackbar)
            }
        }
    }

    carryItems?.let { items ->
        CarryOverDialog(
            items = items,
            onConfirm = { chosen ->
                carryItems = null
                app.prefs.lastCarryDate = LocalDate.now().toString()
                carryForced = 0
                scope.launch {
                    val today = LocalDate.now()
                    chosen.forEach { repo.moveRow(it.pageKey, it.row, today) }
                    if (chosen.isNotEmpty()) {
                        dateStr = today.toString(); tab = Tab.AGENDA
                        snackbar.showSnackbar(if (chosen.size == 1) "1 tarea pasada a hoy" else "${chosen.size} tareas pasadas a hoy")
                    }
                }
            },
            onDismiss = {
                carryItems = null
                app.prefs.lastCarryDate = LocalDate.now().toString()
                carryForced = 0
            },
        )
    }
}
