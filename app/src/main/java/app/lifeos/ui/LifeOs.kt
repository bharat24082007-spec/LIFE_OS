package app.lifeos.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import app.lifeos.capture.ImportBatch
import app.lifeos.ai.AiViewModel
import app.lifeos.R
import app.lifeos.automation.AutomationViewModel
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.lifeos.data.TaskState

private enum class Destination(val route: String, val label: Int, val icon: ImageVector) {
    TODAY("today", R.string.nav_today, Icons.Outlined.DateRange),
    INBOX("inbox", R.string.nav_inbox, Icons.AutoMirrored.Outlined.List),
    MEMORY("memory", R.string.nav_memory, Icons.Outlined.FavoriteBorder),
    ACTIONS("actions", R.string.nav_actions, Icons.Outlined.CheckCircle),
    AI("ai", R.string.nav_ai, Icons.Outlined.Search)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun LifeOs(model: LifeViewModel, ai: AiViewModel, automation: AutomationViewModel) {
    val display by model.display.collectAsStateWithLifecycle()
    val captures by model.captures.collectAsStateWithLifecycle()
    val tasks by model.tasks.collectAsStateWithLifecycle()
    LifeTheme(display) {
        val strings = uiResources()
        val nav = rememberNavController()
        val entry by nav.currentBackStackEntryAsState()
        val route = entry?.destination?.route ?: "today"
        val backLabel = uiText(R.string.back_label)
        val settingsLabel = uiText(R.string.settings_title)
        val globalSearchLabel = uiText(R.string.global_search_label)
        val captureLabel = uiText(R.string.capture_label)
        val newTaskLabel = uiText(R.string.new_task_label)
        val active = Destination.entries.firstOrNull { it.route == route }
        val snackbar = remember { SnackbarHostState() }
        val back: () -> Unit = { nav.popBackStack() }
        val note: () -> Unit = { nav.navigate("note/new") }
        val task: () -> Unit = { nav.navigate("task/new") }
        var showCapture by rememberSaveable { mutableStateOf(false) }
        var aiEventTitle by rememberSaveable { mutableStateOf("") }
        var voiceCapture by remember { mutableStateOf(false) }
        if (voiceCapture) VoiceCapture(model) { voiceCapture = false }
        var cameraKey by rememberSaveable { mutableStateOf<String?>(null) }
        var cameraError by rememberSaveable { mutableStateOf(false) }
        val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { accepted ->
            cameraKey?.let { key ->
                if (accepted) model.import(ImportBatch(files = listOf(model.stagedPhoto(key)), origin = "Camera", stagingKey = key))
                else model.discardPhoto(key)
            }
            cameraKey = null
        }
        if (cameraError) AlertDialog(
            onDismissRequest = { cameraError = false },
            title = { Text(uiText(R.string.ui_camera_unavailable)) },
            text = { Text(uiText(R.string.ui_use_the_system_photo_picker_to_import_an_existing_image)) },
            confirmButton = { TextButton(onClick = { cameraError = false }) { Text("OK") } }
        )
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
            if (uris.isNotEmpty()) model.import(ImportBatch(files = uris, origin = "Photo Picker"))
        }
        val documentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) model.import(ImportBatch(files = uris, origin = "Files picker"))
        }
        if (showCapture) AlertDialog(
            onDismissRequest = { showCapture = false },
            title = { Text(uiText(R.string.ui_quick_capture)) },
            text = {
                Column {
                    TextButton(onClick = { showCapture = false; note() }) { Text(uiText(R.string.ui_write_a_note)) }
                    TextButton(onClick = { showCapture = false; voiceCapture = true }) { Text(uiText(R.string.ui_record_voice_note)) }
                    TextButton(onClick = {
                        showCapture = false
                        try {
                            val (key, output) = model.preparePhoto()
                            cameraKey = key
                            camera.launch(output)
                        } catch (_: Exception) {
                            cameraKey?.let(model::discardPhoto)
                            cameraKey = null
                            cameraError = true
                        }
                    }) { Text(uiText(R.string.ui_photograph_a_document)) }
                    TextButton(onClick = {
                        showCapture = false
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) { Text(uiText(R.string.ui_import_screenshots)) }
                    TextButton(onClick = {
                        showCapture = false
                        documentPicker.launch(arrayOf("application/pdf", "text/plain", "text/markdown", "text/csv", "audio/*"))
                    }) { Text(uiText(R.string.ui_import_documents_or_audio)) }
                }
            },
            confirmButton = { TextButton(onClick = { showCapture = false }) { Text(uiText(R.string.ui_cancel)) } }
        )
        val openCapture: (Long) -> Unit = { nav.navigate("capture/$it") }
        val openTask: (Long) -> Unit = { nav.navigate("task/$it") }
        fun select(destination: Destination) = nav.navigate(destination.route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }

        LaunchedEffect(model, nav) {
            model.externalRoutes.collect { route ->
                if (route == "widget-photo") picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                else nav.navigate(route) { launchSingleTop = true }
            }
        }
        LaunchedEffect(model) {
            model.notices.collect { notice ->
                val result = snackbar.showSnackbar(
                    message = notice.text,
                    actionLabel = notice.undoId?.let { strings.getString(R.string.ui_undo) },
                    duration = SnackbarDuration.Short
                )
                if (result == SnackbarResult.ActionPerformed) notice.undoId?.let { model.restore(it) }
            }
        }

        Scaffold(
            modifier = Modifier.semantics { testTagsAsResourceId = true },
            topBar = {
                TopAppBar(
                    title = {
                        if (active != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                LifeMark()
                                Spacer(Modifier.width(10.dp))
                                Text("LifeOS", fontWeight = FontWeight.Bold)
                            }
                        } else Text(when (route) {
                            "settings" -> settingsLabel
                            "ai-settings" -> uiText(R.string.ui_ai_settings)
                            "automations" -> uiText(R.string.ui_automations)
                            "planner" -> uiText(R.string.ui_plan)
                            "event/{id}/{source}", "ai-event" -> uiText(R.string.ui_event)
                            "focus" -> uiText(R.string.ui_focus)
                            "notifications" -> uiText(R.string.ui_notifications)
                            "briefing" -> "DayBrief"
                            "privacy" -> uiText(R.string.ui_privacy_centre)
                            "backup" -> uiText(R.string.ui_encrypted_backup)
                            "bridge" -> uiText(R.string.ui_bridge)
                            "search" -> uiText(R.string.ui_search)
                            "capture/{id}" -> uiText(R.string.ui_capture_details)
                            "note/{id}" -> uiText(R.string.ui_note)
                            "task/{id}" -> uiText(R.string.ui_task)
                            else -> "LifeOS"
                        })
                    },
                    navigationIcon = {
                        if (active == null) IconButton(onClick = back) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, backLabel)
                        }
                    },
                    actions = {
                        if (active != null) {
                            IconButton(
                                onClick = { nav.navigate("search") },
                                modifier = Modifier.testTag("global-search").semantics { contentDescription = globalSearchLabel }
                            ) {
                                Icon(Icons.Outlined.Search, null)
                            }
                            IconButton(onClick = { nav.navigate("settings") }) {
                                Icon(Icons.Outlined.Settings, settingsLabel)
                            }
                        }
                    }
                )
            },
            bottomBar = {
                if (active != null) NavigationBar {
                    Destination.entries.forEach { destination ->
                        NavigationBarItem(
                            modifier = Modifier.testTag(destination.route),
                            selected = active == destination,
                            onClick = { select(destination) },
                            icon = { Icon(destination.icon, null) },
                            label = { Text(uiText(destination.label)) }
                        )
                    }
                }
            },
            floatingActionButton = {
                when (active) {
                    Destination.TODAY, Destination.INBOX -> ExtendedFloatingActionButton(
                        modifier = Modifier.testTag("capture").semantics { contentDescription = captureLabel }, onClick = { showCapture = true }, icon = { Icon(Icons.Outlined.Add, null) }, text = { Text(captureLabel) }
                    )
                    Destination.ACTIONS -> ExtendedFloatingActionButton(
                        modifier = Modifier.testTag("new-task").semantics { contentDescription = newTaskLabel }, onClick = task, icon = { Icon(Icons.Outlined.Add, null) }, text = { Text(newTaskLabel) }
                    )
                    else -> Unit
                }
            },
            snackbarHost = { SnackbarHost(snackbar) }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                NavHost(nav, startDestination = "today", modifier = Modifier.widthIn(max = 760.dp).fillMaxSize()) {
                    composable("today") {
                        val events by model.eventList.collectAsStateWithLifecycle()
                        TodayScreen(captures, tasks, (events as? Load.Data)?.value.orEmpty(), display.resurfacing, openCapture, openTask,
                            { select(Destination.ACTIONS) }, { select(Destination.INBOX) },
                            { id -> model.taskState(id, TaskState.COMPLETED) },
                            { nav.navigate("briefing") }, { nav.navigate("planner") })
                    }
                    composable("inbox") { InboxScreen(captures, openCapture, model) }
                    composable("memory") { MemoryScreen(captures, tasks, openCapture, openTask, model) }
                    composable("search") { MemoryScreen(captures, tasks, openCapture, openTask, model, searchOnly = true) }
                    composable("ai") {
                        AiScreen(ai, model, openCapture, openTask, { id -> nav.navigate("event/$id/none") },
                            { title -> aiEventTitle = title; nav.navigate("ai-event") }) { nav.navigate("ai-settings") }
                    }
                    composable("ai-event") {
                        EventScreen(null, null, model, back, openCapture, proposedTitle = aiEventTitle)
                    }
                    composable("ai-settings") { AiSettingsScreen(ai) }
                    composable("automations") { AutomationScreen(automation) }
                    composable("planner") {
                        PlannerScreen(model, openTask, { nav.navigate("focus") }, { nav.navigate("automations") },
                            { id -> nav.navigate("event/${id ?: "new"}/none") })
                    }
                    composable("focus") { FocusScreen(model) }
                    composable("event/{id}/{source}") {
                        EventScreen(it.arguments?.getString("id")?.toLongOrNull(),
                            it.arguments?.getString("source")?.toLongOrNull(), model, back, openCapture)
                    }
                    composable("actions") { ActionsScreen(tasks, openTask, model::taskState) }
                    composable("settings") {
                        SettingsScreen(display, model, { nav.navigate("planner") }, { nav.navigate("notifications") },
                            { nav.navigate("briefing") }, { nav.navigate("privacy") }, { nav.navigate("bridge") })
                    }
                    composable("privacy") { PrivacyScreen(model, ai::reset) { nav.navigate("backup") } }
                    composable("backup") { BackupScreen(model) }
                    composable("bridge") { BridgeScreen(model.bridgeClient) }
                    composable("notifications") { NotificationsScreen(captures, model, openCapture) }
                    composable("briefing") { BriefingScreen(captures, tasks, model, openCapture, openTask) { id -> nav.navigate("event/$id/none") } }
                    composable("capture/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                        val id = checkNotNull(it.arguments).getLong("id")
                        CaptureDetails(id, model, back, openCapture, { nav.navigate("event/new/$id") }) { nav.navigate("note/$id") }
                    }
                    composable("note/{id}") {
                        NoteRoute(it.arguments?.getString("id")?.toLongOrNull(), model, back)
                    }
                    composable("task/{id}") {
                        TaskRoute(it.arguments?.getString("id")?.toLongOrNull(), model, back, openCapture)
                    }
                }
            }
        }
    }
}

@Composable
fun LifeMark() {
    val ink = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(24.dp)) {
        val center = Offset(size.width * .5f, size.height * .5f)
        val shape = Path().apply {
            moveTo(center.x, 2.dp.toPx())
            lineTo(size.width - 2.dp.toPx(), center.y)
            lineTo(center.x, size.height - 2.dp.toPx())
            lineTo(2.dp.toPx(), center.y)
            close()
        }
        drawPath(shape, ink, style = Stroke(width = 1.8.dp.toPx()))
        drawLine(ink, Offset(center.x, 2.dp.toPx()), Offset(center.x, size.height - 2.dp.toPx()), 1.5.dp.toPx())
        drawCircle(ink, 3.dp.toPx(), center)
    }
}
