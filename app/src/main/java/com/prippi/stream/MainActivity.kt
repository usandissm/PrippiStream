package com.prippi.stream

import android.content.Intent
import android.content.Context
import android.content.pm.ActivityInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.Manifest
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.Image
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.role
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.prippi.stream.diagnostics.DiagnosticSanitizer
import com.prippi.stream.diagnostics.DiagnosticDelivery
import com.prippi.stream.playback.planAndroidPlayback
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import coil.compose.SubcomposeAsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

open class MainActivity : ComponentActivity() {
    private lateinit var model: MainViewModel
    private lateinit var deviceProfile: DeviceProfile
    private var focusRecoveryNonce by mutableIntStateOf(0)
    private var engineStarting = false
    private var mainUiInitialized = false
    @Volatile
    private var startupContentReady = false
    private val firstComposeContentReady = CompletableDeferred<Unit>()
    private var downloadRestoreScheduled = false
    private val homeSnapshotStore by lazy {
        HomeSnapshotStore(applicationContext)
    }
    protected open val forceTelevisionProfile: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { !startupContentReady }
        super.onCreate(savedInstanceState)
        val detectedProfile = DeviceProfile.detect(this)
        deviceProfile = if (forceTelevisionProfile) {
            detectedProfile.asTelevision()
        } else {
            detectedProfile
        }
        AppDiagnostics.event(
            "main_create form_factor=${deviceProfile.formFactor.name.lowercase()} " +
                "input=${deviceProfile.inputMode.name.lowercase()} " +
                "performance=${deviceProfile.performanceTier.name.lowercase()} " +
                "television=${deviceProfile.isTelevision} " +
                "low_power=${deviceProfile.isLowPower} " +
                "width_dp=${resources.configuration.screenWidthDp} " +
                "height_dp=${resources.configuration.screenHeightDp}",
        )
        if (deviceProfile.isTelevision) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowInsetsControllerCompat(window, window.decorView).apply {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2102)
        }
        startEngineAndUi()
    }

    private fun startEngineAndUi() {
        if (engineStarting || isFinishing || isDestroyed) return
        engineStarting = true
        lifecycleScope.launch {
            val initialRows = withContext(Dispatchers.IO) {
                homeSnapshotStore.load()
            }
            if (initialRows.isNotEmpty()) {
                // Con uno snapshot valido la Home è il primo contenuto Compose:
                // evita il flash del bootstrap e anticipa il primo frame utile.
                initializeMainUi(initialRows)
            } else {
                renderEngineBootstrap()
            }
            // Non basta attendere un tempo fisso dopo setContent: la prima
            // composizione può richiedere più tempo sui box lenti. Chaquopy
            // parte solo dopo che Compose ha realmente applicato il contenuto.
            firstComposeContentReady.await()
            delay(500)
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val tid = android.os.Process.myTid()
                    val previousPriority = android.os.Process.getThreadPriority(tid)
                    try {
                        android.os.Process.setThreadPriority(
                            android.os.Process.THREAD_PRIORITY_BACKGROUND,
                        )
                        PythonBridge.start(applicationContext)
                        PythonBridge.setDeviceProfile(deviceProfile)
                    } finally {
                        android.os.Process.setThreadPriority(previousPriority)
                    }
                }
            }
            engineStarting = false
            result.onSuccess {
                if (!mainUiInitialized) initializeMainUi(emptyList())
                model.onEngineReady()
                scheduleDownloadRestore()
            }.onFailure { error ->
                AppDiagnostics.event("engine_start_failed", error)
                if (!mainUiInitialized) {
                    renderEngineBootstrap(error.message ?: "Errore inizializzazione motore")
                }
            }
        }
    }

    private fun renderEngineBootstrap(error: String? = null) {
        setContent {
            PrippiTheme(deviceProfile) {
                EngineBootstrapScreen(error = error, onRetry = ::startEngineAndUi)
            }
            SideEffect { markStartupContentComposed() }
        }
    }

    private fun initializeMainUi(initialRows: List<HomeRow>) {
        if (mainUiInitialized || isFinishing || isDestroyed) return
        DownloadLibrary.configure(applicationContext)
        model = ViewModelProvider(
            this,
            MainViewModel.factory(
                ContentRepository(),
                WatchProgressStore(applicationContext),
                homeSnapshotStore,
                initialRows,
                lowPowerDevice = deviceProfile.isLowPower,
            ),
        )[MainViewModel::class.java]
        mainUiInitialized = true
        setContent {
            PrippiTheme(deviceProfile) {
                // One lifecycle observer shared across all visible rows and posters.
                val phase by lifecycle.currentStateAsState()
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalBadgesActive provides phase.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
                ) {
                    PrippiApp(model, deviceProfile = deviceProfile, focusRecoveryNonce = focusRecoveryNonce)
                }
            }
            SideEffect { markStartupContentComposed() }
        }
    }

    private fun markStartupContentComposed() {
        if (!startupContentReady) startupContentReady = true
        if (!firstComposeContentReady.isCompleted) firstComposeContentReady.complete(Unit)
    }

    private fun scheduleDownloadRestore() {
        if (downloadRestoreScheduled || !::model.isInitialized) return
        downloadRestoreScheduled = true
        // Il download manager importa una parte ampia del motore Python. Farlo
        // prima della Home teneva il GIL durante il primo paint e poteva
        // trasformare un host lento in decine di secondi di bootstrap. Il
        // ripristino resta automatico, ma parte soltanto quando la Home è utile.
        lifecycleScope.launch {
            var waitedMs = 0L
            while (model.state.homeRows.isEmpty() && waitedMs < 60_000L) {
                delay(1_000)
                waitedMs += 1_000
            }
            delay(if (deviceProfile.isLowPower) 20_000 else 8_000)
            // Android 12+ refuses a new foreground service once the app has
            // gone to the background during this delayed startup task.
            while (!isFinishing && !isDestroyed && !lifecycle.currentState.isAtLeast(
                    androidx.lifecycle.Lifecycle.State.RESUMED)) {
                delay(1_000)
            }
            if (!isFinishing && !isDestroyed) {
                DownloadForegroundService.start(
                    applicationContext,
                    restoreInterrupted = true,
                )
            }
        }
    }

    override fun onPause() {
        if (::model.isInitialized) model.setUiPaused(true)
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (deviceProfile.isTelevision) {
            WindowInsetsControllerCompat(window, window.decorView)
                .hide(WindowInsetsCompat.Type.systemBars())
        }
        // Il player usa il landscape. Tornando indietro, alcuni telefoni Samsung
        // mantengono quella rotazione anche se la UI principale è pensata in
        // verticale. TV/tablet restano invece liberi di usare il landscape.
        if (!deviceProfile.isTelevision &&
            resources.configuration.smallestScreenWidthDp < 600
        ) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        if (::model.isInitialized) {
            model.setUiPaused(false)
            model.refreshContinueWatching()
            model.syncProfileOnResume()
        }
    }

    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        return try {
            super.dispatchKeyEvent(event)
        } catch (error: IllegalStateException) {
            val detachedComposeFocus =
                deviceProfile.isTelevision &&
                    error.message?.contains(
                        "LayoutCoordinate operations are only valid when isAttached is true",
                    ) == true
            if (!detachedComposeFocus) throw error
            AppDiagnostics.event(
                "compose_detached_focus_recovered key=${event.keyCode} action=${event.action}",
                error,
            )
            // Fa ricomporre la pagina e richiede nuovamente il focus sulla
            // card stabile registrata, invece di terminare l'intero processo.
            focusRecoveryNonce += 1
            true
        }
    }

    override fun onDestroy() {
        if (isFinishing && !isChangingConfigurations) {
            AppDiagnostics.markCleanExit("MainActivity finishing")
        }
        super.onDestroy()
    }
}

@Composable
private fun EngineBootstrapScreen(error: String?, onRetry: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color(0xFF060A0F)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Image(
                painter = painterResource(R.drawable.prippistream_logo_banner),
                contentDescription = "PrippiStream",
                modifier = Modifier.width(300.dp),
            )
            if (error == null) {
                CircularProgressIndicator()
                Text(
                    "Preparazione dell'esperienza PrippiStream…",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color(0xFFB9C9DA),
                )
            } else {
                Text(
                    "Avvio non riuscito",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFB9C9DA),
                )
                Button(onClick = onRetry) { Text("Riprova") }
            }
        }
    }
}

private fun networkSummary(context: Context, includeAddresses: Boolean = true): String {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val network = manager?.activeNetwork
    val capabilities = network?.let(manager::getNetworkCapabilities)
    val links = network?.let(manager::getLinkProperties)
    val transport = when {
        capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
        capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Rete mobile"
        capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true -> "Ethernet"
        capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true -> "VPN"
        else -> "Non connesso"
    }
    val addresses = links?.linkAddresses?.joinToString { it.address.hostAddress.orEmpty() }.orEmpty()
    val dns = links?.dnsServers?.joinToString { it.hostAddress.orEmpty() }.orEmpty()
    return buildString {
        appendLine("PrippiStream ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Connessione: $transport")
        appendLine("Internet validato: ${capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true}")
        if (includeAddresses) {
            appendLine("Indirizzi IP: ${addresses.ifBlank { "non disponibili" }}")
            append("DNS: ${dns.ifBlank { "non disponibili" }}")
        } else {
            appendLine("Indirizzi IP: [oscurati]")
            append("DNS: [oscurati]")
        }
    }
}

private val diagnosticReportInProgress = AtomicBoolean(false)

private fun promptAndShareDiagnosticReport(context: Context) {
    val note = android.widget.EditText(context).apply {
        hint = "Nome e problema (facoltativo)"
        isSingleLine = false
        maxLines = 4
        setPadding(32, 20, 32, 20)
    }
    android.app.AlertDialog.Builder(context)
        .setTitle("Invia diagnostica")
        .setMessage(
            "Il report viene sanitizzato e inviato direttamente allo sviluppatore via Telegram.",
        )
        .setView(note)
        .setPositiveButton("Invia") { _, _ ->
            shareDiagnosticReport(context, note.text?.toString().orEmpty())
        }
        .setNegativeButton("Annulla", null)
        .show()
}

private fun shareDiagnosticReport(context: Context, note: String = "") {
    if (!diagnosticReportInProgress.compareAndSet(false, true)) {
        android.widget.Toast.makeText(
            context,
            "La diagnostica è già in preparazione.",
            android.widget.Toast.LENGTH_SHORT,
        ).show()
        return
    }
    android.widget.Toast.makeText(
        context,
        "Preparazione diagnostica…",
        android.widget.Toast.LENGTH_SHORT,
    ).show()
    Thread {
        runCatching {
            val directory = File(context.cacheDir, "diagnostics").apply { mkdirs() }
            val downloadTask = FutureTask { PythonBridge.downloads() }
            Thread(downloadTask, "prippi-diagnostic-downloads").apply {
                isDaemon = true
                start()
            }
            val downloads = runCatching {
                downloadTask.get(2_500, TimeUnit.MILLISECONDS)
            }.getOrElse {
                downloadTask.cancel(true)
                emptyList()
            }
            val downloadSnapshot = if (downloads.isEmpty()) {
                "Nessun download registrato."
            } else {
                downloads.joinToString("\n") { entry ->
                    buildString {
                        append(entry.optString("key"))
                        append(" · stato=").append(entry.optString("status"))
                        append(" · progresso=").append(entry.optDouble("progress", 0.0)).append('%')
                        append(" · byte=").append(entry.optLong("total_bytes", 0L))
                        entry.optString("error").takeIf(String::isNotBlank)
                            ?.let { append(" · errore=").append(it) }
                    }
                }
            }
            val generatedAt = SimpleDateFormat(
                "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                Locale.ROOT,
            ).format(Date())
            val reportBody = buildString {
                appendLine("Report generato: $generatedAt")
                appendLine(networkSummary(context, includeAddresses = false))
                appendLine()
                appendLine("--- APP / CRASH ---")
                appendLine(AppDiagnostics.report())
                appendLine()
                appendLine("--- STATO DOWNLOAD ---")
                appendLine(downloadSnapshot)
            }
            val report = File(directory, "PrippiStream-diagnostica-${System.currentTimeMillis()}.txt")
            val sanitized = DiagnosticSanitizer.sanitize(reportBody)
            report.writeText(sanitized)
            DiagnosticDelivery.deliverOrFallback(context, sanitized, report, note)
        }.onFailure { error ->
            android.os.Handler(context.mainLooper).post {
                android.widget.Toast.makeText(
                    context,
                    "Impossibile creare il report: ${error.message}",
                    android.widget.Toast.LENGTH_LONG,
                ).show()
            }
        }.also {
            diagnosticReportInProgress.set(false)
        }
    }.start()
}

private typealias PlaybackStarter = (ContentItem, List<PlaybackRequest>, Long) -> Unit

private val TvFocusBorder = Color(0xFFF4FAFF)
private val TvFocusBackground = Color(0xFF09569B)
private val TvFocusInk = Color(0xFF081522)

@Composable
private fun Modifier.tvFocusableFrame(
    enabled: Boolean,
    shape: RoundedCornerShape = RoundedCornerShape(10.dp),
    onFocused: () -> Unit = {},
): Modifier {
    if (!enabled) return this
    var focused by remember { mutableStateOf(false) }
    return this
        .onFocusChanged {
            focused = it.isFocused
            if (it.isFocused) onFocused()
        }
        .zIndex(if (focused) 1f else 0f)
        .border(
            width = if (focused) 2.dp else 0.dp,
            color = if (focused) TvFocusBorder else Color.Transparent,
            shape = shape,
        )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PrippiApp(
    model: MainViewModel,
    deviceProfile: DeviceProfile,
    focusRecoveryNonce: Int,
) {
    val state = model.state
    val context = androidx.compose.ui.platform.LocalContext.current
    if (!state.profileOnboarding) UpdateReminderDialog()
    if (state.profileOnboarding) ProfileAccessDialog(state.profileName, state.profileBusy, state.profileError,
        onSelect = model::changeProfile, onLocal = { model.changeProfile("") }, onDismiss = {}, onboarding = true)
    val isTelevision = deviceProfile.isTelevision
    val compactTvLandscape = isTelevision &&
        LocalConfiguration.current.screenHeightDp < 540
    var tvSearchVisible by rememberSaveable { mutableStateOf(false) }
    var tvHomeFocusedRow by rememberSaveable { mutableStateOf("") }
    var tvHomeFocusedItem by rememberSaveable { mutableStateOf("") }
    var tvLiveFocusedRow by rememberSaveable { mutableStateOf("") }
    var tvLiveFocusedItem by rememberSaveable { mutableStateOf("") }
    fun startPlayer(item: ContentItem, requests: List<PlaybackRequest>, startMs: Long) {
        val request = requests.first()
        AppDiagnostics.event("player_launch live=${item.isLive} candidates=${requests.size}")
        context.startActivity(Intent(context, PlayerActivity::class.java).apply {
            putExtra("television_player", isTelevision)
            putExtra("url", request.url)
            putExtra("bootstrap_url", request.bootstrapUrl)
            putExtra("manifest", request.manifest)
            putExtra("audio", request.audioLanguage)
            putExtra("headers", request.headersJson)
            putExtra("playback_candidates_json", JSONArray().apply {
                requests.forEach { put(it.toJson()) }
            }.toString())
            if (item.isLive) {
                val livePayload = item.toJson()
                putExtra("live_channel_title", item.title)
                putExtra("live_programme", item.plot)
                val queue = livePayload.optJSONArray("_app_live_row_items") ?: JSONArray()
                val queueKey = runCatching { LiveQueueStore.put(context.cacheDir, queue) }
                    .getOrElse {
                        AppDiagnostics.event("live_queue_save_failed", it)
                        ""
                    }
                putExtra("live_row_queue_key", queueKey)
                AppDiagnostics.event("live_queue_saved items=${queue.length()} stored=${queueKey.isNotBlank()}")
                putExtra("live_row_index", livePayload.optInt("_app_live_row_index", -1))
            } else {
                val episodePayload = item.toJson()
                val fullQueue = episodePayload.optJSONArray("_app_episode_queue")
                val fullIndex = episodePayload.optInt("_app_episode_index", -1)
                var episodeQueueKey = ""
                var episodeQueueSize = 0
                if (fullQueue != null && fullIndex in 0 until fullQueue.length()) {
                    episodeQueueKey = runCatching {
                        EpisodeQueueStore.put(context, fullQueue)
                    }.getOrElse {
                        android.util.Log.e("Prippi", "Salvataggio coda episodi", it)
                        ""
                    }
                    episodeQueueSize = if (episodeQueueKey.isNotBlank()) fullQueue.length() else 0
                }
                putExtra("episode_queue_key", episodeQueueKey)
                putExtra("episode_queue_size", episodeQueueSize)
                putExtra("episode_queue_index", if (episodeQueueSize > 0) fullIndex else -1)
                putExtra("progress_key", item.continueWatchingKey)
                putExtra("offline_download_key", episodePayload.optString("_app_offline_download_key"))
                putExtra(
                    "content_json",
                    JSONObject(item.rawJson).apply {
                        remove("_app_episode_queue")
                        remove("_app_episode_index")
                    }.toString(),
                )
                putExtra("start_position_ms", startMs)
            }
        })
    }
    val play: PlaybackStarter = { item, requests, startMs ->
        val policyOptions = runCatching { PythonBridge.playbackPolicyOptions() }
            .getOrDefault(JSONObject())
        val plan = planAndroidPlayback(
            context = context,
            profile = deviceProfile,
            requests = requests,
            allow4KOnMetered = policyOptions.optBoolean("allow_4k_metered", false),
            treatWifiAsMetered = policyOptions.optBoolean("treat_wifi_metered", false),
        )
        if (plan.ordered.isEmpty()) {
            android.widget.Toast.makeText(
                context,
                "Nessuna sorgente compatibile con rete e dispositivo.",
                android.widget.Toast.LENGTH_LONG,
            ).show()
        } else if (plan.askForConfirmation) {
            android.app.AlertDialog.Builder(context)
                .setTitle("Qualità di riproduzione — ${item.title}")
                .setItems(arrayOf("4K (Ultra HD)", "Full HD (1080p)")) { _, choice ->
                    startPlayer(
                        item,
                        if (choice == 0) plan.fourK else plan.standard,
                        startMs,
                    )
                }
                .setNegativeButton("Annulla", null)
                .show()
        } else {
            startPlayer(item, plan.ordered, startMs)
        }
    }
    val playOffline: PlaybackStarter = { item, requests, startMs -> startPlayer(item, requests, startMs) }
    val download: (ContentItem, PlaybackRequest) -> Unit = { item, request ->
        val alternatives=AlternativeQualityPolicy.sourceRows(OfflineVodPolicy.alternatives(item))
        val standardHeight=AlternativeQualityPolicy.standardHeight(request)
        val ordinary=if(request.manifest=="torrent")emptyList() else buildList {
            if(item.channel=="streamingcommunity") {
                if(standardHeight>480)add("Standard · HD 720p" to 720)
                if(standardHeight in 1..480 || request.manifest=="hls")add("SD · 480p" to 480)
                if(isEmpty())add("Standard" to 720)
            } else {
                if(standardHeight==0)add("Migliore disponibile" to 0)
                if(standardHeight>=2160)add("4K · 2160p" to 2160)
                if(standardHeight==0 || standardHeight>=1080)add("Full HD · 1080p" to 1080)
                if(standardHeight==0 || standardHeight>=720)add("HD · 720p" to 720)
                add("SD · 480p" to 480)
            }
        }.filterNot{(_,height)-> height>standardHeight && alternatives.any{it.height==height && it.range in setOf("sdr","unknown")}}
        val available=alternatives.filter{choice->ordinary.none{it.second==choice.height &&
            choice.height<=standardHeight && choice.range in setOf("sdr","unknown")}}
        val order=AlternativeQualityPolicy.qualityOrder(ordinary.map{it.second}+available.map{it.height})
        val allLabels=ordinary.map{it.first}+available.mapIndexed{index,choice->
            choice.title+" · P2P "+(available.take(index).count{it.height==choice.height}+1)+" · "+choice.rangeLabel
        }
        val labels=order.map{allLabels[it]}.toTypedArray()
        var selectedIndex = 0
        val selector=android.app.AlertDialog.Builder(context)
            .setTitle("Qualità download — ${item.title}")
            .setSingleChoiceItems(labels, selectedIndex) { dialog, index ->
                selectedIndex = index
                if (isTelevision) (dialog as android.app.AlertDialog).getButton(android.app.AlertDialog.BUTTON_POSITIVE).requestFocusFromTouch()
            }
            .setPositiveButton("Scarica") { _, _ ->
                val choiceIndex=order[selectedIndex]
                val alternate=available.getOrNull(choiceIndex-ordinary.size)?.sources?.firstOrNull()
                if(alternate!=null){
                    model.enqueueOfflineVod(item,alternate){
                        DownloadForegroundService.start(context)
                        android.widget.Toast.makeText(context,"Download aggiunto alla coda",android.widget.Toast.LENGTH_SHORT).show()
                    }
                    return@setPositiveButton
                }
                android.widget.Toast.makeText(
                    context,
                    "Preparazione download…",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
                runCatching {
                    val storedKey = DownloadPreparationStore.put(context, JSONObject().apply {
                        put("item", item.toJson().apply {
                            put("channel", item.channel)
                            if(item.channel=="streamingcommunity")put("_app_sc_standard_download",true)
                        }.toString())
                        put("candidates", JSONArray().apply {
                            put(request.toJson())
                            if (request.scFreeFallbackJson.isNotBlank()) put(request.copy(
                                url = "", bootstrapUrl = "", manifest = "sc_free_fallback",
                            ).toJson())
                        }.toString())
                    })
                    context.startActivity(Intent(context, DownloadPreparationActivity::class.java).apply {
                    putExtra(DownloadPreparationStore.EXTRA_KEY, storedKey)
                    putExtra("url", request.url)
                    putExtra("bootstrap_url", request.bootstrapUrl)
                    putExtra("manifest", request.manifest)
                    putExtra("headers", request.headersJson)
                    putExtra("download_target_height", ordinary[choiceIndex].second)
                    })
                }.onFailure {
                    AppDiagnostics.event("download_preparation_launch_failed", it)
                    android.widget.Toast.makeText(context, "Impossibile preparare il download", android.widget.Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Annulla", null)
            .create()
        if(labels.isNotEmpty()){
            selector.setOnShowListener { if(isTelevision)selector.getButton(android.app.AlertDialog.BUTTON_POSITIVE).requestFocus() }
            selector.show()
        }
    }
    LaunchedEffect(state.page) {
        if (state.page in setOf(AppPage.DOWNLOADS, AppPage.DETAIL)) {
            while (true) {
                model.refreshDownloads()
                delay(2_000)
            }
        }
    }
    BackHandler(enabled = state.page != AppPage.HOME) { model.back() }

    if (isTelevision) {
        TelevisionApp(
            model = model,
            state = state,
            play = play,
            playOffline = playOffline,
            download = download,
            focusRecoveryNonce = focusRecoveryNonce,
            homeFocusedRow = remember(state.page, focusRecoveryNonce) { tvHomeFocusedRow },
            homeFocusedItem = remember(state.page, focusRecoveryNonce) { tvHomeFocusedItem },
            liveFocusedRow = remember(state.page, focusRecoveryNonce) { tvLiveFocusedRow },
            liveFocusedItem = remember(state.page, focusRecoveryNonce) { tvLiveFocusedItem },
            onHomeFocus = { rowId, itemKey ->
                tvHomeFocusedRow = rowId
                tvHomeFocusedItem = itemKey
                AppDiagnostics.focus("home", rowId, itemKey)
            },
            onLiveFocus = { rowId, itemKey ->
                model.lockLiveFocus()
                tvLiveFocusedRow = rowId
                tvLiveFocusedItem = itemKey
                AppDiagnostics.focus("live", rowId, itemKey)
            },
        )
        return
    }

    val homeColumn = rememberPageScrollState("home-mobile")
    val homeScope = rememberCoroutineScope()
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Image(
                        painter = painterResource(R.drawable.prippistream_logo_banner),
                        contentDescription = "PrippiStream",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.width(280.dp).height(58.dp),
                    )
                },
                navigationIcon = {
                    if (state.page != AppPage.HOME) {
                        IconButton(onClick = { model.back() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                        }
                    }
                },
                actions = {
                    if (isTelevision && state.page in setOf(AppPage.HOME, AppPage.SEARCH)) {
                        IconButton(onClick = { tvSearchVisible = !tvSearchVisible }) {
                            Icon(Icons.Default.Search, contentDescription = "Cerca")
                        }
                    }
                    if (state.page == AppPage.HOME) {
                        IconButton(onClick = model::refreshHome) {
                            Icon(Icons.Default.Refresh, contentDescription = "Aggiorna")
                        }
                    } else {
                        IconButton(onClick = model::showHome) {
                            Icon(Icons.Default.Home, contentDescription = "Home")
                        }
                    }
                },
            )
        },
        bottomBar = {
            val tvRootPage = state.page in setOf(
                AppPage.HOME,
                AppPage.CHANNELS,
                AppPage.LIVE,
                AppPage.DOWNLOADS,
            )
            if (state.page != AppPage.SETTINGS && (!isTelevision || tvRootPage)) {
                val selectedRoot = when (state.page) {
                    AppPage.BROWSE -> state.browseRootPage
                    AppPage.DETAIL -> when (state.returnPage) {
                        AppPage.BROWSE -> state.browseRootPage
                        AppPage.SEARCH -> AppPage.HOME
                        else -> state.returnPage
                    }
                    AppPage.SEARCH -> AppPage.HOME
                    else -> state.page
                }
                NavigationBar(
                    modifier = if (compactTvLandscape) {
                        Modifier.height(56.dp)
                    } else {
                        Modifier
                    },
                ) {
                    NavigationBarItem(
                        selected = selectedRoot == AppPage.HOME,
                        onClick = {
                            if (state.page == AppPage.HOME) {
                                homeScope.launch { homeColumn.scrollToItem(0) }
                            } else model.showHome()
                        },
                        icon = { Icon(Icons.Default.Home, contentDescription = null) },
                        label = { Text("Home") },
                    )
                    NavigationBarItem(
                        selected = selectedRoot == AppPage.CHANNELS,
                        onClick = model::showChannels,
                        icon = { Icon(Icons.Default.List, contentDescription = null) },
                        label = { Text("Sfoglia") },
                    )
                    NavigationBarItem(
                        selected = selectedRoot == AppPage.LIVE,
                        onClick = model::showLive,
                        icon = { Icon(Icons.Default.LiveTv, contentDescription = null) },
                        label = { Text("Live") },
                    )
                    NavigationBarItem(
                        selected = selectedRoot == AppPage.DOWNLOADS,
                        onClick = model::showDownloads,
                        icon = { Icon(Icons.Default.Download, contentDescription = null) },
                        label = { Text("Download") },
                    )
                    NavigationBarItem(
                        selected = false,
                        onClick = model::showSettings,
                        icon = { Icon(Icons.Default.Settings, contentDescription = "Impostazioni") },
                        label = null,
                        alwaysShowLabel = false,
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.page in setOf(AppPage.HOME, AppPage.SEARCH) &&
                (!isTelevision || tvSearchVisible || state.page == AppPage.SEARCH)
            ) {
            SearchBar(
                state.query,
                model::setQuery,
                model::search,
                requestInitialFocus = isTelevision && tvSearchVisible,
                television = isTelevision,
            )
            }
            if (state.page == AppPage.HOME && state.searchHistory.isNotEmpty() &&
                (!isTelevision || tvSearchVisible)
            ) {
                SearchHistoryRow(
                    values = state.searchHistory,
                    onSelect = model::searchFromHistory,
                    onClear = model::clearSearchHistory,
                )
            }
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { ErrorState(it, model::loadHome) }
            when (state.page) {
                AppPage.HOME -> HomePage(
                    homeColumn,
                    state.homeRows,
                    state.loading || state.homeUpdating,
                    { item ->
                        model.openHomeItem(item)
                    },
                    model::refreshHome,
                    state.homeCanLoadMore,
                    model::loadMoreHome,
                    isTelevision,
                    tvHomeFocusedRow,
                    tvHomeFocusedItem,
                    focusRecoveryNonce,
                    { rowId, itemKey ->
                        tvHomeFocusedRow = rowId
                        tvHomeFocusedItem = itemKey
                        AppDiagnostics.focus("home", rowId, itemKey)
                    },
                )
                AppPage.SEARCH -> SearchResults(
                    items = state.results,
                    query = state.query,
                    filter = state.searchFilter,
                    loading = state.loading,
                    onFilter = model::selectSearchFilter,
                    onClick = model::showDetail,
                )
                AppPage.CHANNELS -> BrowseLanding(
                    macros = state.browseMacros,
                    loading = state.loading,
                    onMacro = model::openBrowseItem,
                )
                AppPage.LIVE -> LiveRefreshPanel(state.liveReloading, model::reloadLive, false) {
                    LivePage(
                    rows = state.liveRows,
                    loading = state.loading,
                    onLive = { model.playLive(it, play) },
                    isTelevision = isTelevision,
                    focusedRowId = tvLiveFocusedRow,
                    focusedItemKey = tvLiveFocusedItem,
                    focusRecoveryNonce = focusRecoveryNonce,
                    onItemFocused = { rowId, itemKey ->
                        model.lockLiveFocus()
                        tvLiveFocusedRow = rowId
                        tvLiveFocusedItem = itemKey
                        AppDiagnostics.focus("live", rowId, itemKey)
                    },
                )
                    }
                AppPage.DOWNLOADS -> {
                    var addYoutube by rememberSaveable { mutableStateOf(false) }
                    DownloadsPage(
                    entries = state.downloads,
                    loading = state.loading || state.downloadsLoading,
                    isTelevision = false,
                    onAddYoutube = { addYoutube = true },
                    onPlay = { model.playDownload(it, playOffline) },
                    onPause = model::pauseDownload,
                    onResume = {
                        // Sincronizza prima il gate: il worker non deve avere
                        // neppure una breve finestra per partire senza rete.
                        PythonBridge.syncDownloadNetwork(context)
                        DownloadForegroundService.start(context)
                        model.resumeDownload(it)
                    },
                    onRemove = model::removeDownload,
                    )
                    if (addYoutube) YoutubeDownloadDialog(
                        inspect = model::inspectYoutube,
                        enqueue = { options, height ->
                            PythonBridge.syncDownloadNetwork(context)
                            model.enqueueYoutube(options, height) { DownloadForegroundService.start(context) }
                        },
                        dismiss = { addYoutube = false },
                    )
                }
                AppPage.BROWSE -> ResultList(state.browseItems, state.loading, model::openBrowseItem, browsePositionKey(state))
                AppPage.SETTINGS -> SettingsPage(state.settings, model::updateSetting,
                    state.profileName, state.profileStatus, state.profileBusy, model::changeProfile, state.profileError)
                AppPage.DETAIL -> state.selectedItem?.let { selected ->
                    DetailPage(
                        item = selected,
                        downloads = state.downloads,
                        progressItem = state.selectedProgressItem,
                        overview = state.detailOverview,
                        episodes = state.episodes,
                        selectedSeason = state.selectedSeason,
                        loading = state.loading,
                        onSeason = model::selectSeason,
                        onPlay = { item, resume -> model.play(item, resume, play) },
                        onDownload = { item -> model.prepareDownload(item, download) },
                        onTrailer = { item ->
                            model.openTrailer(item) { urls ->
                                context.startActivity(Intent(context, TrailerActivity::class.java).apply {
                                    putExtra(TrailerActivity.EXTRA_URLS, JSONArray(urls).toString())
                                    putExtra(TrailerActivity.EXTRA_TITLE, item.title)
                                })
                            }
                        },
                        onRemoveProgress = model::removeProgress,
                        isTelevision = isTelevision,
                    )
                }
            }
        }
    }
}

@Composable
private fun TelevisionApp(
    model: MainViewModel,
    state: AppUiState,
    play: PlaybackStarter,
    playOffline: PlaybackStarter,
    download: (ContentItem, PlaybackRequest) -> Unit,
    focusRecoveryNonce: Int,
    homeFocusedRow: String,
    homeFocusedItem: String,
    liveFocusedRow: String,
    liveFocusedItem: String,
    onHomeFocus: (String, String) -> Unit,
    onLiveFocus: (String, String) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    val firstHistory = remember { FocusRequester() }
    LaunchedEffect(state.page) {
        if (state.page == AppPage.SEARCH) searchOpen = false
    }
    BackHandler(enabled = searchOpen && state.page != AppPage.SEARCH) {
        searchOpen = false
    }
    val selectedRoot = when (state.page) {
        AppPage.BROWSE -> AppPage.BROWSE
        AppPage.DETAIL -> state.returnPage
        AppPage.SEARCH -> AppPage.SEARCH
        else -> state.page
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalContentColor provides Color.White) {
        Row(
            Modifier.fillMaxSize().background(Color(0xFF060A0F)),
        ) {
            TelevisionRail(
            selected = if (searchOpen) AppPage.SEARCH else selectedRoot,
            searchSelected = searchOpen ||
                state.page == AppPage.SEARCH ||
                (state.page == AppPage.DETAIL && state.returnPage == AppPage.SEARCH),
            onHome = { searchOpen = false; model.showHome() },
            onSearch = { searchOpen = true },
            onBrowse = { searchOpen = false; model.showBrowseCatalog() },
            onLive = { searchOpen = false; model.showLive() },
            onDownloads = { searchOpen = false; model.showDownloads() },
            onSettings = { searchOpen = false; model.showSettings() },
        )
            Box(Modifier.weight(1f).fillMaxSize()) {
                Column(Modifier.fillMaxSize()) {
                if (searchOpen || state.page == AppPage.SEARCH) {
                    val dimensions = LocalPrippiDimensions.current
                    Row(
                        Modifier.fillMaxWidth()
                            .background(Color(0xE6101720))
                            .padding(
                                start = dimensions.screenHorizontalPadding,
                                end = dimensions.screenHorizontalPadding +
                                    (196f * dimensions.uiScale).dp,
                                top = (14f * dimensions.uiScale).dp,
                                bottom = (14f * dimensions.uiScale).dp,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SearchBar(
                            state.query,
                            model::setQuery,
                            model::search,
                            requestInitialFocus = searchOpen,
                            television = true,
                            historyFocus = firstHistory.takeIf { state.page != AppPage.SEARCH && state.searchHistory.isNotEmpty() },
                        )
                    }
                }
                if (state.loading) {
                    LinearProgressIndicator(
                        Modifier.fillMaxWidth(),
                        color = Color(0xFF5CB3FF),
                    )
                }
                state.error?.let { ErrorState(it, model::loadHome) }
                if (searchOpen && state.page != AppPage.SEARCH) {
                    TelevisionSearchLanding(
                        firstHistory = firstHistory,
                        values = state.searchHistory,
                        onSelect = model::searchFromHistory,
                        onClear = model::clearSearchHistory,
                    )
                } else when (state.page) {
                    AppPage.HOME -> TelevisionHome(
                        rows = state.homeRows,
                        loading = state.loading || state.homeUpdating,
                        onClick = { item ->
                            model.openHomeItem(item)
                        },
                        onPlay = { item -> model.play(item, false, play) },
                        onRetry = model::refreshHome,
                        canLoadMore = state.homeCanLoadMore,
                        onLoadMore = model::loadMoreHome,
                        focusedRowId = homeFocusedRow,
                        focusedItemKey = homeFocusedItem,
                        focusRecoveryNonce = focusRecoveryNonce,
                        onFocused = onHomeFocus,
                    )
                    AppPage.SEARCH -> TelevisionSearchResults(
                        items = state.results,
                        query = state.resultsQuery,
                        filter = state.searchFilter,
                        loading = state.loading,
                        onFilter = model::selectSearchFilter,
                        onClick = {
                            searchOpen = false
                            model.showDetail(it)
                        },
                    )
                    AppPage.CHANNELS -> TelevisionBrowseLanding(
                        state.browseMacros,
                        state.loading,
                        model::openBrowseItem,
                    )
                    AppPage.LIVE -> LiveRefreshPanel(state.liveReloading, model::reloadLive, true) {
                        TelevisionLive(
                        rows = state.liveRows,
                        loading = state.loading,
                        onLive = { model.playLive(it, play) },
                        focusedRowId = liveFocusedRow,
                        focusedItemKey = liveFocusedItem,
                        focusRecoveryNonce = focusRecoveryNonce,
                        onFocused = onLiveFocus,
                    )
                        }
                    AppPage.DOWNLOADS -> DownloadsPage(
                        entries = state.downloads,
                        loading = state.loading || state.downloadsLoading,
                        isTelevision = true,
                        onPlay = { model.playDownload(it, playOffline) },
                        onPause = model::pauseDownload,
                        onResume = {
                            PythonBridge.syncDownloadNetwork(context)
                            DownloadForegroundService.start(context)
                            model.resumeDownload(it)
                        },
                        onRemove = model::removeDownload,
                    )
                    AppPage.BROWSE -> TelevisionBrowseCatalog(
                        macros = state.browseMacros,
                        items = state.browseItems,
                        selectedFilterKey = state.browseSelectedFilterKey,
                        positionKey = browsePositionKey(state),
                        loading = state.loading,
                        onClick = model::openBrowseItem,
                    )
                    AppPage.SETTINGS -> TelevisionSettingsPage(
                        state.settings,
                        model::updateSetting,
                        state.profileName, state.profileStatus, state.profileBusy, model::changeProfile, state.profileError,
                    )
                    AppPage.DETAIL -> state.selectedItem?.let { item ->
                        var previewUrls by remember(item.stableKey) {
                            mutableStateOf<List<String>>(emptyList())
                        }
                        val automaticPreview = remember(context) {
                            val activityManager =
                                context.getSystemService(android.app.ActivityManager::class.java)
                            DeviceProfile.supportsAutomaticTrailerPreview(
                                memoryClassMb = activityManager?.memoryClass ?: 0,
                                isLowRamDevice = activityManager?.isLowRamDevice ?: true,
                            )
                        }
                        LaunchedEffect(item.stableKey, automaticPreview) {
                            previewUrls = emptyList()
                            if (automaticPreview) {
                                delay(2_500)
                                previewUrls = model.prefetchTrailer(item)
                            }
                        }
                        TelevisionDetail(
                            item = item,
                            downloads = state.downloads,
                            progressItem = state.selectedProgressItem,
                            overview = state.detailOverview,
                            episodes = state.episodes,
                            selectedSeason = state.selectedSeason,
                            loading = state.loading,
                            onBack = { model.back() },
                            onSeason = model::selectSeason,
                            onPlay = { target, resume -> model.play(target, resume, play) },
                            onDownload = { target -> model.prepareDownload(target, download) },
                            onTrailer = { target ->
                                model.openTrailer(target) { urls ->
                                    context.startActivity(
                                        Intent(context, TrailerActivity::class.java).apply {
                                            putExtra(
                                                TrailerActivity.EXTRA_URLS,
                                                JSONArray(urls).toString(),
                                            )
                                            putExtra(TrailerActivity.EXTRA_TITLE, target.title)
                                        },
                                    )
                                }
                            },
                            onRemoveProgress = model::removeProgress,
                            previewUrls = previewUrls,
                            onPreviewUnavailable = { previewUrls = emptyList() },
                        )
                    }
                    }
                }
                TelevisionBrandHeader(
                    Modifier.align(Alignment.TopEnd).zIndex(20f),
                )
            }
        }
    }
}

@Composable
private fun TelevisionBrandHeader(
    modifier: Modifier = Modifier,
) {
    val dimensions = LocalPrippiDimensions.current
    Box(
        modifier.padding(
            end = dimensions.screenHorizontalPadding,
            top = dimensions.screenVerticalPadding,
        ).background(
            Color(0x99060A0F),
            RoundedCornerShape((10f * dimensions.uiScale).dp),
        ).padding(
            horizontal = (12f * dimensions.uiScale).dp,
            vertical = (7f * dimensions.uiScale).dp,
        ),
    ) {
        Image(
            painter = painterResource(R.drawable.prippistream_logo_banner),
            contentDescription = "PrippiStream",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .width((104f * dimensions.uiScale).dp)
                .height((23f * dimensions.uiScale).dp),
        )
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun TelevisionRail(
    selected: AppPage,
    searchSelected: Boolean,
    onHome: () -> Unit,
    onSearch: () -> Unit,
    onBrowse: () -> Unit,
    onLive: () -> Unit,
    onDownloads: () -> Unit,
    onSettings: () -> Unit,
) {
    val dimensions = LocalPrippiDimensions.current
    val homeFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    val browseFocus = remember { FocusRequester() }
    val liveFocus = remember { FocusRequester() }
    val downloadsFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    BoxWithConstraints(Modifier.width(dimensions.railWidth).fillMaxHeight()) {
    val scale = minOf(dimensions.uiScale, maxHeight.value / 600f)
    Column(
        Modifier.fillMaxSize()
            .focusProperties {
                enter = {
                    when (selected) {
                        AppPage.SEARCH -> searchFocus
                        AppPage.BROWSE, AppPage.CHANNELS -> browseFocus
                        AppPage.LIVE -> liveFocus
                        AppPage.DOWNLOADS -> downloadsFocus
                        AppPage.SETTINGS -> settingsFocus
                        else -> homeFocus
                    }
                }
            }.focusGroup()
            .background(Color(0xF20B1119))
            .padding(vertical = (12f * scale).dp, horizontal = (12f * scale).dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy((9f * scale).dp),
    ) {
        Box(
            Modifier.size((44f * scale).dp)
                .background(
                    Color(0xFF183B58),
                    RoundedCornerShape((14f * scale).dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.PlayArrow,
                contentDescription = "PrippiStream",
                modifier = Modifier.size((31f * scale).dp),
                tint = Color.White,
            )
        }
        Spacer(Modifier.height((4f * scale).dp))
        TelevisionRailButton(Icons.Default.Home, "Home", selected == AppPage.HOME, onHome, Modifier.focusRequester(homeFocus).focusProperties { down = searchFocus }, scale = scale)
        TelevisionRailButton(Icons.Default.Search, "Cerca", searchSelected, onSearch, Modifier.focusRequester(searchFocus).focusProperties { up = homeFocus; down = browseFocus }, scale = scale)
        TelevisionRailButton(Icons.Default.List, "Sfoglia", selected == AppPage.CHANNELS || selected == AppPage.BROWSE, onBrowse, Modifier.focusRequester(browseFocus).focusProperties { up = searchFocus; down = liveFocus }, scale = scale)
        TelevisionRailButton(Icons.Default.LiveTv, "Live", selected == AppPage.LIVE, onLive, Modifier.focusRequester(liveFocus).focusProperties { up = browseFocus; down = downloadsFocus }, scale = scale)
        TelevisionRailButton(
            Icons.Default.Download,
            "Download",
            selected == AppPage.DOWNLOADS,
            onDownloads,
            Modifier.focusRequester(downloadsFocus).focusProperties { up = liveFocus; down = settingsFocus },
            scale = scale,
        )
        Spacer(Modifier.weight(1f))
        TelevisionRailButton(
            Icons.Default.Settings,
            "Impostazioni",
            selected == AppPage.SETTINGS,
            onSettings,
            showLabel = false,
            modifier = Modifier.focusRequester(settingsFocus).focusProperties { up = downloadsFocus },
            scale = scale,
        )
    }
    }
}

@Composable
private fun TelevisionRailButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
    scale: Float,
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier.width((80f * scale).dp)
            .semantics { this.selected = selected; role = androidx.compose.ui.semantics.Role.Tab }
            .onFocusChanged { focused = it.isFocused }
            .border(
                if (focused) (4f * scale).dp else 0.dp,
                if (focused) TvFocusBorder else Color.Transparent,
                RoundedCornerShape((14f * scale).dp),
            )
            .background(
                when {
                    focused -> TvFocusBorder
                    selected -> Color(0xFF183B58)
                    else -> Color.Transparent
                },
                RoundedCornerShape((14f * scale).dp),
            )
            .clickable(onClick = onClick)
            .padding(
                vertical = (if (showLabel) 7f * scale else 11f * scale).dp,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            icon,
            contentDescription = if (showLabel) null else label,
            tint = if (focused) TvFocusInk else Color.White,
            modifier = Modifier.size((27f * scale).dp),
        )
        if (showLabel) {
            Spacer(Modifier.height((2f * scale).dp))
            val labelStyle = MaterialTheme.typography.labelSmall
            val labelScale = scale / LocalPrippiDimensions.current.uiScale
            Text(
                label,
                color = if (focused) TvFocusInk else Color.White,
                style = labelStyle.copy(
                    fontSize = labelStyle.fontSize * labelScale,
                    lineHeight = labelStyle.lineHeight * labelScale,
                ),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun TelevisionHome(
    rows: List<HomeRow>,
    loading: Boolean,
    onClick: (ContentItem) -> Unit,
    onPlay: (ContentItem) -> Unit,
    onRetry: () -> Unit,
    canLoadMore: Boolean,
    onLoadMore: () -> Unit,
    focusedRowId: String,
    focusedItemKey: String,
    focusRecoveryNonce: Int,
    onFocused: (String, String) -> Unit,
) {
    val dimensions = LocalPrippiDimensions.current
    if (rows.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (loading) CircularProgressIndicator()
            else TextButton(onClick = onRetry) { Text("Riprova") }
        }
        return
    }
    val initialHero = rows.firstNotNullOfOrNull { it.items.firstOrNull() }
    val pendingHero = remember { mutableStateOf(initialHero) }
    // Home entry always starts at CW, or the first non-empty row.
    val (restoreRowId, restoreItemKey) = remember(focusRecoveryNonce) { focusedRowId to focusedItemKey }
    val restoredRow = remember(rows, restoreRowId, restoreItemKey) {
        rows.indexOfFirst { it.id == restoreRowId && it.items.any { item -> item.stableKey == restoreItemKey } }
    }
    val targetRow = restoredRow.takeIf { it >= 0 } ?: rows.indexOfFirst { it.id == "continue_watching" && it.items.isNotEmpty() }
        .takeIf { it >= 0 } ?: rows.indexOfFirst { it.items.isNotEmpty() }.coerceAtLeast(0)
    val targetItem = remember(rows, restoredRow, restoreItemKey) {
        if (restoredRow >= 0) rows[targetRow].items.indexOfFirst { it.stableKey == restoreItemKey }.coerceAtLeast(0) else 0
    }
    val rowIds = remember(rows) { rows.map { it.id } }
    // A progressive refresh can insert rows. Keep existing scroll owners and requesters.
    val rowOwners = remember { mutableMapOf<String, Pair<FocusRequester, androidx.compose.foundation.lazy.LazyListState>>() }
    val owners = remember(rowIds) { rowIds.map { id ->
        rowOwners.getOrPut(id) {
            val saved = homeScrollPositions["home-tv-row:$id"]
            FocusRequester() to androidx.compose.foundation.lazy.LazyListState(saved?.first ?: 0, saved?.second ?: 0)
        }
    } }
    val rowFocus = remember(owners) { owners.map { it.first } }
    val rowScroll = remember(owners) { owners.map { it.second } }
    val firstFocus = remember(focusRecoveryNonce) { FocusRequester() }
    val homeListState = rememberPageScrollState("home-tv")
    HomePaging(homeListState, rows.size, canLoadMore, onLoadMore)
    DisposableEffect(rowIds, rowScroll) {
        onDispose { rows.forEachIndexed { index, row ->
            homeScrollPositions["home-tv-row:" + row.id] = rowScroll[index].firstVisibleItemIndex to rowScroll[index].firstVisibleItemScrollOffset
        } }
    }
    val homeScrollScope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val density = LocalDensity.current
    val preload = remember { mutableStateOf(-1 to 1) }
    LaunchedEffect(rows, dimensions, density) {
        val app = context.applicationContext as? PrippiApplication ?: return@LaunchedEffect
        val low = app.profile.isLowPower
        val w = with(density) { (dimensions.mediaCardWidth - (14f * dimensions.uiScale).dp).roundToPx() }
        val h = with(density) { dimensions.mediaCardImageHeight.roundToPx() }
        snapshotFlow { preload.value }.collectLatest { (index, step) ->
            if (index < 0) return@collectLatest
            // Wait for the remote to settle. Visible lazy rows already request their own artwork.
            delay(if (low) 850 else 520)
            val visible = homeListState.layoutInfo.visibleItemsInfo
            val edge = if (step > 0) visible.lastOrNull() else visible.firstOrNull()
            val next = adjacentRow(rows, edge?.index ?: index, step) ?: return@collectLatest
            val manager = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            val memory = android.app.ActivityManager.MemoryInfo()
            manager.getMemoryInfo(memory)
            if (memory.lowMemory || memory.availMem <= memory.threshold * 2) return@collectLatest
            val network = context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            if (runCatching { network.isActiveNetworkMetered }.getOrDefault(true)) return@collectLatest
            for (item in rows[next].items.take(if (low) 2 else 4)) {
                val lifecycle = (context as? androidx.activity.ComponentActivity)?.lifecycle ?: break
                if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) break
                val url = item.backdropUrl.ifBlank { item.posterUrl }
                if (!url.startsWith("https://") && !url.startsWith("http://")) continue
                context.imageLoader.execute(artworkRequest(context, url).size(w, h)
                    .scale(coil.size.Scale.FILL).precision(coil.size.Precision.INEXACT).build())
            }
        }
    }
    var scrollJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // Reserve the safe top inset with list padding, not a negative item offset.
    var focusedRow by remember(focusRecoveryNonce) { mutableStateOf(rows[targetRow].id) }
    DisposableEffect(rowIds) { onDispose { scrollJob?.cancel() } }
    LaunchedEffect(rows.isNotEmpty(), focusRecoveryNonce) {
        if (rows.any { it.items.isNotEmpty() }) {
            // Restore the existing viewport. Scroll only if the saved card is
            // not laid out (e.g. the catalogue changed while detail was open).
            withFrameNanos { }
            if (homeListState.layoutInfo.visibleItemsInfo.none { it.index == targetRow }) {
                homeListState.scrollToItem(targetRow)
            }
            withFrameNanos { }
            val horizontal = rowScroll[targetRow]
            if (horizontal.layoutInfo.visibleItemsInfo.none { it.index == targetItem }) {
                horizontal.scrollToItem(targetItem)
            }
            withFrameNanos { }
            runCatching { firstFocus.requestFocus() }
        }
    }
    Column(Modifier.fillMaxSize()) {
        // The hero is deliberately outside the vertical lazy list: it remains
        // visible and cannot be recycled together with focusable row nodes.
        HomeHeroSlot(rows, pendingHero, onPlay, onClick)
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f).onPreviewKeyEvent { event ->
                val key = event.nativeKeyEvent.keyCode
                val vertical = key == android.view.KeyEvent.KEYCODE_DPAD_UP || key == android.view.KeyEvent.KEYCODE_DPAD_DOWN
                if (!vertical) false else {
                    val step = if (key == android.view.KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1
                    val current = rowIds.indexOf(focusedRow).takeIf { it >= 0 } ?: targetRow
                    val next = adjacentRow(rows, current, step)
                    if (next == null) false else {
                        if (event.nativeKeyEvent.action == android.view.KeyEvent.ACTION_DOWN) {
                            if (event.nativeKeyEvent.repeatCount > 0 && scrollJob?.isActive == true)
                                return@onPreviewKeyEvent true
                            scrollJob?.cancel()
                            scrollJob = homeScrollScope.launch {
                                homeListState.scrollToItem(next)
                                val horizontal = rowScroll[next]
                                if (horizontal.firstVisibleItemIndex != 0 || horizontal.firstVisibleItemScrollOffset != 0) {
                                    horizontal.scrollToItem(0)
                                }
                                withFrameNanos { }
                                runCatching { rowFocus[next].requestFocus() }
                            }
                        }
                        true
                    }
                }
            }.focusGroup(),
            state = homeListState,
            contentPadding = PaddingValues(
                top = (20f * dimensions.uiScale).dp,
                bottom = (76f * dimensions.uiScale).dp,
            ),
            verticalArrangement = Arrangement.spacedBy(
                dimensions.rowSpacing + (8f * dimensions.uiScale).dp,
            ),
        ) {
            itemsIndexed(
                items = rows,
                key = { _, row -> row.id },
                // Rows own independent nested LazyRows and focus state. Giving
                // each one a distinct type prevents unsafe node reuse.
                contentType = { _, row -> "home-row:${row.id}" },
            ) { rowIndex, row ->
                if (row.items.isNotEmpty()) {
                    Column(
                        modifier = Modifier.padding(vertical = (4f * dimensions.uiScale).dp),
                        verticalArrangement =
                            Arrangement.spacedBy((10f * dimensions.uiScale).dp),
                    ) {
                        Text(
                            row.title.replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(
                                horizontal = dimensions.screenHorizontalPadding,
                            ),
                        )
                        LazyRow(
                            state = rowScroll[rowIndex],
                            modifier = Modifier.padding(end = (16f * dimensions.uiScale).dp).focusGroup(),
                            contentPadding = PaddingValues(
                                horizontal = dimensions.screenHorizontalPadding,
                                vertical = (14f * dimensions.uiScale).dp,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(dimensions.cardSpacing),
                        ) {
                            itemsIndexed(
                                items = row.items,
                                key = { index, item -> "${item.stableKey}:$index" },
                                contentType = { _, item ->
                                    if (item.isLive) "live-card" else "media-card"
                                },
                            ) { itemIndex, item ->
                                TelevisionMediaCard(
                                    item = item,
                                    isContinueWatching = row.id == "continue_watching",
                                    modifier = if (
                                        rowIndex == targetRow &&
                                        itemIndex == targetItem
                                    ) {
                                        if (itemIndex == 0) Modifier.focusRequester(firstFocus).focusRequester(rowFocus[rowIndex])
                                        else Modifier.focusRequester(firstFocus)
                                    }
                                    else if (itemIndex == 0) Modifier.focusRequester(rowFocus[rowIndex]) else Modifier,
                                    onFocused = {
                                        pendingHero.value = item
                                        onFocused(row.id, item.stableKey)
                                        if (focusedRow != row.id) {
                                            preload.value = rowIndex to if (rowIndex > rowIds.indexOf(focusedRow)) 1 else -1
                                            focusedRow = row.id
                                        }
                                    },
                                    onClick = { onClick(item) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeHeroSlot(
    rows: List<HomeRow>,
    pending: androidx.compose.runtime.State<ContentItem?>,
    onPlay: (ContentItem) -> Unit,
    onClick: (ContentItem) -> Unit,
) {
    val ms = LocalPrippiDimensions.current.heroDebounceMillis
    var hero by remember { mutableStateOf(pending.value) }
    LaunchedEffect(rows, ms) {
        snapshotFlow { pending.value }.collectLatest { candidate ->
            if (candidate?.stableKey != hero?.stableKey) delay(ms)
            val all = rows.asSequence().flatMap { it.items.asSequence() }
            hero = all.firstOrNull { it.stableKey == candidate?.stableKey } ?: all.firstOrNull()
        }
    }
    hero?.let { TelevisionHero(it, { onPlay(it) }, { onClick(it) }) }
}

@Composable
private fun TelevisionHero(
    item: ContentItem,
    onPlay: () -> Unit,
    onDetails: () -> Unit,
) {
    val dimensions = LocalPrippiDimensions.current
    val scale = dimensions.uiScale
    Box(
        Modifier.fillMaxWidth().height(dimensions.heroHeight)
            .background(Color(0xFF0A1017)),
    ) {
        AppImage(
            model = item.backdropUrl.ifBlank { item.posterUrl },
            fallbackModel = item.posterUrl,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                .fillMaxWidth(.55f).padding(end = (156f * scale).dp),
        )
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
            0f to Color(0xFF060A0F), .48f to Color(0xFF060A0F),
            .57f to Color.Transparent, .78f to Color.Transparent, .84f to Color(0xFF0A1017)
        )))
        Column(
            Modifier.align(Alignment.CenterStart).width((560f * scale).dp)
                .padding(
                    start = dimensions.screenHorizontalPadding,
                    top = (12f * scale).dp,
                    bottom = (10f * scale).dp,
                ),
            verticalArrangement = Arrangement.spacedBy((7f * scale).dp),
        ) {
            val heroTitle = if (item.isEpisode) item.continueWatchingTitle else item.title
            Text(
                heroTitle,
                style = if (heroTitle.length > 24) {
                    MaterialTheme.typography.headlineMedium
                } else {
                    MaterialTheme.typography.headlineLarge
                },
                fontWeight = FontWeight.Black,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                item.continueWatchingSubtitle.takeIf { it.isNotBlank() },
                item.year.takeIf { it > 0 }?.toString(),
                item.certification.takeIf { it.isNotBlank() },
                item.runtimeMinutes.takeIf { it > 0 }?.let(::formatRuntimeMinutes),
                item.genres.takeIf { it.isNotBlank() },
                item.rating.takeIf { it > 0 }?.let {
                    "★ ${String.format(Locale.US, "%.1f", it)}"
                },
            ).joinToString("  ·  ")
            if (meta.isNotBlank()) {
                Text(
                    meta,
                    color = Color(0xFFBBD7EF),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                item.plot.ifBlank { "Apri la scheda per scoprire tutti i dettagli." },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFE0E7EF),
            )
            Row(horizontalArrangement = Arrangement.spacedBy((10f * scale).dp)) {
                if (!item.isSeries) {
                    TelevisionDetailActionButton("Riproduci", Icons.Default.PlayArrow, primary = true, onClick = onPlay)
                }
                TelevisionDetailActionButton("Dettagli", Icons.Default.Info, onClick = onDetails)
            }
        }
    }
}

@Composable
private fun TelevisionMediaCard(
    item: ContentItem,
    isContinueWatching: Boolean = false,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    val dimensions = LocalPrippiDimensions.current
    val scale = dimensions.uiScale
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier.width(dimensions.mediaCardWidth)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .clickable(onClick = onClick)
            .padding(horizontal = (7f * scale).dp)
            .then(if (focused) Modifier.scale(dimensions.focusScale) else Modifier)
            .zIndex(if (focused) 2f else 0f)
            .then(if (focused) Modifier.border(
                (4f * scale).dp, TvFocusBorder, RoundedCornerShape((12f * scale).dp)
            ) else Modifier)
            .background(Color(0xFF111B25), RoundedCornerShape((12f * scale).dp)),
    ) {
        Box {
            AppImage(
                model = item.backdropUrl.ifBlank { item.posterUrl },
                fallbackModel = item.posterUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(dimensions.mediaCardImageHeight)
                    .clip(
                        RoundedCornerShape(
                            topStart = (12f * scale).dp,
                            topEnd = (12f * scale).dp,
                        ),
                    ),
            )
            PosterQualityBadge(item, Modifier.align(Alignment.BottomEnd), seriesCard = isContinueWatching)
            if (item.progressFraction > 0f) {
                LinearProgressIndicator(
                    progress = { item.progressFraction },
                    modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter),
                )
            }
        }
        Column(
            Modifier.padding(
                horizontal = (12f * scale).dp,
                vertical = (9f * scale).dp,
            ),
            verticalArrangement = Arrangement.spacedBy((2f * scale).dp),
        ) {
            Text(
                if (isContinueWatching) item.continueWatchingTitle else item.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            val metadata = if (isContinueWatching && item.continueWatchingSubtitle.isNotBlank()) {
                item.continueWatchingSubtitle
            } else listOfNotNull(
                item.year.takeIf { it > 0 }?.toString(),
                item.mediaType.takeIf { it.isNotBlank() }?.let(::displayMediaType),
                item.runtimeMinutes.takeIf { it > 0 }?.let(::formatRuntimeMinutes),
                item.rating.takeIf { it > 0 }?.let {
                    "★ ${String.format(Locale.US, "%.1f", it)}"
                },
            ).joinToString(" · ")
            if (metadata.isNotBlank()) {
                Text(
                    metadata,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFBBD0E2),
                )
            }
        }
    }
}

@Composable
private fun LiveRefreshPanel(
    refreshing: Boolean,
    onReload: () -> Unit,
    television: Boolean,
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val label = if (refreshing) "Aggiornamento Live…" else "Ricarica Live"
            if (television) {
                TelevisionDetailActionButton(label = label, icon = Icons.Default.Refresh,
                    onClick = { if (!refreshing) onReload() })
            } else {
                Button(onClick = { if (!refreshing) onReload() }) {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(label)
                }
            }
        }
        if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
        Box(Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun TelevisionLive(
    rows: List<HomeRow>,
    loading: Boolean,
    onLive: (ContentItem) -> Unit,
    focusedRowId: String,
    focusedItemKey: String,
    focusRecoveryNonce: Int,
    onFocused: (String, String) -> Unit,
) {
    val dimensions = LocalPrippiDimensions.current
    val scale = dimensions.uiScale
    if (rows.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Row(horizontalArrangement = Arrangement.spacedBy((14f * scale).dp)) {
                CircularProgressIndicator(Modifier.size((30f * scale).dp))
                Text("Preparazione canali e guida TV…", style = MaterialTheme.typography.titleLarge)
            }
        }
        return
    }
    var highlighted by remember { mutableStateOf(rows.first().items.firstOrNull()) }
    LaunchedEffect(rows) {
        val key = highlighted?.stableKey
        highlighted = rows.asSequence().flatMap { it.items.asSequence() }
            .firstOrNull { it.stableKey == key } ?: rows.first().items.firstOrNull()
    }
    val (restoreRowId, restoreItemKey) = remember(focusRecoveryNonce) { focusedRowId to focusedItemKey }
    val targetRow = rows.indexOfFirst { it.id == restoreRowId }.coerceAtLeast(0)
    val targetItem = remember(rows, targetRow, restoreItemKey) {
        rows[targetRow].items.indexOfFirst { it.stableKey == restoreItemKey }.coerceAtLeast(0)
    }
    val rowStates = remember { mutableMapOf<String, androidx.compose.foundation.lazy.LazyListState>() }
    val restore = remember(focusRecoveryNonce) { FocusRequester() }
    val liveListState = rememberPageScrollState("tv-live")
    val firstInRow = remember(rows.map { it.id }) { rows.map { FocusRequester() } }
    val navScope = rememberCoroutineScope()
    var liveMove by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    DisposableEffect(rows) { onDispose { liveMove?.cancel() } }
    LaunchedEffect(focusRecoveryNonce, rows.any { it.id == restoreRowId }) {
        if (rows[targetRow].items.isNotEmpty()) {
            val horizontal = rowStates.getOrPut(rows[targetRow].id) { androidx.compose.foundation.lazy.LazyListState() }
            withFrameNanos { }
            if (liveListState.layoutInfo.visibleItemsInfo.none { it.index == targetRow + 1 }) liveListState.scrollToItem(targetRow + 1)
            withFrameNanos { }
            if (horizontal.layoutInfo.visibleItemsInfo.none { it.index == targetItem }) horizontal.scrollToItem(targetItem)
            withFrameNanos { }
            runCatching { restore.requestFocus() }
        }
    }
    LazyColumn(
        Modifier.fillMaxSize().focusGroup(),
        state = liveListState,
        contentPadding = PaddingValues(
            top = (26f * scale).dp,
            bottom = (40f * scale).dp,
        ),
        verticalArrangement = Arrangement.spacedBy((24f * scale).dp),
    ) {
        item(key = "live-title") {
            Row(
                Modifier.fillMaxWidth().padding(
                    horizontal = dimensions.screenHorizontalPadding,
                ),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        highlighted?.takeIf { it.isEvent }?.title ?: "Live TV",
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Black,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        highlighted?.plot?.lineSequence()?.firstOrNull()
                            ?: "Canali verificati nella sessione",
                        color = Color(0xFFB9C9DA),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    highlighted?.takeIf { it.isEvent }?.let {
                        Text(it.eventLeague, color = Color(0xFFB9C9DA))
                    }
                }
                highlighted?.takeIf { it.isEvent }?.let {
                    EventArtwork(it, Modifier.width((300f * scale).dp).height((135f * scale).dp))
                }
                if (loading) Text("Aggiornamento…", color = Color(0xFF86C9FF))
            }
        }
        itemsIndexed(rows, key = { _, row -> row.id }) { rowIndex, row ->
            Column(verticalArrangement = Arrangement.spacedBy((10f * scale).dp)) {
                Text(
                    row.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(
                        horizontal = dimensions.screenHorizontalPadding,
                    ),
                )
                LazyRow(
                    state = rowStates.getOrPut(row.id) { androidx.compose.foundation.lazy.LazyListState() },
                    modifier = Modifier.padding(end = (16f * scale).dp).onPreviewKeyEvent { key ->
                        val step = when (key.nativeKeyEvent.keyCode) {
                            android.view.KeyEvent.KEYCODE_DPAD_UP -> -1
                            android.view.KeyEvent.KEYCODE_DPAD_DOWN -> 1
                            else -> return@onPreviewKeyEvent false
                        }
                        val next = adjacentRow(rows, rowIndex, step) ?: return@onPreviewKeyEvent false
                        if (key.nativeKeyEvent.action == android.view.KeyEvent.ACTION_DOWN) {
                            liveMove?.cancel()
                            liveMove = navScope.launch {
                                val horizontal = rowStates.getOrPut(rows[next].id) { androidx.compose.foundation.lazy.LazyListState() }
                                val info = liveListState.layoutInfo
                                val visible = info.visibleItemsInfo.firstOrNull { it.index == next + 1 }
                                if (visible == null || visible.offset < 0 || visible.offset + visible.size > info.viewportEndOffset) {
                                    liveListState.scrollToItem(if (next == 0) 0 else next + 1)
                                }
                                horizontal.scrollToItem(0)
                                withFrameNanos { }
                                runCatching { firstInRow[next].requestFocus() }
                            }
                        }
                        true
                    }.focusGroup(),
                    contentPadding = PaddingValues(
                        horizontal = dimensions.screenHorizontalPadding,
                        vertical = (8f * scale).dp,
                    ),
                    horizontalArrangement =
                        Arrangement.spacedBy(dimensions.cardSpacing),
                ) {
                    itemsIndexed(
                        row.items,
                        key = { index, item -> "${item.stableKey}:$index" },
                    ) { itemIndex, item ->
                        TelevisionLiveCard(
                            item = item,
                            modifier = Modifier
                                .then(if (itemIndex == 0) Modifier.focusRequester(firstInRow[rowIndex]) else Modifier)
                                .then(if (rowIndex == targetRow && itemIndex == targetItem) Modifier.focusRequester(restore) else Modifier),
                            onFocused = {
                                highlighted = item
                                onFocused(row.id, item.stableKey)
                            },
                            onClick = { onLive(item) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EventArtwork(item: ContentItem, modifier: Modifier = Modifier) {
    Box(modifier.background(Color(0xFF080C11)), contentAlignment = Alignment.Center) {
        if (item.eventMultigol) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("⚽", style = MaterialTheme.typography.headlineLarge)
                Text("MULTIGOL", fontWeight = FontWeight.Bold, color = Color.White)
            }
        } else {
            Row(
                Modifier.fillMaxSize().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EventCrest(item.eventHomeBadge, item.eventHomeInitials, Modifier.weight(1f).fillMaxHeight())
                Text("VS", fontWeight = FontWeight.Bold, color = Color(0xFFB9C9DA), modifier = Modifier.padding(5.dp))
                EventCrest(item.eventAwayBadge, item.eventAwayInitials, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun EventCrest(url: String, initials: String, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        if (url.isBlank()) {
            Text(initials, fontWeight = FontWeight.Bold, color = Color.White)
        } else {
            AppImage(
                model = url, fallbackModel = null, contentDescription = initials,
                contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(5.dp),
            )
        }
    }
}

@Composable
private fun TelevisionLiveCard(
    item: ContentItem,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    val dimensions = LocalPrippiDimensions.current
    val scale = dimensions.uiScale
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier.width((252f * scale).dp)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .clickable(onClick = onClick)
            .padding(horizontal = (7f * scale).dp)
            .then(if (focused) Modifier.scale(dimensions.focusScale) else Modifier)
            .zIndex(if (focused) 2f else 0f)
            .then(if (focused) Modifier.border(
                (4f * scale).dp, TvFocusBorder, RoundedCornerShape((12f * scale).dp)
            ) else Modifier)
            .background(Color(0xFF111B25), RoundedCornerShape((12f * scale).dp)),
    ) {
        if (item.isEvent) EventArtwork(
            item, Modifier.fillMaxWidth().height((112f * scale).dp),
        ) else AppImage(
            model = item.posterUrl,
            fallbackModel = item.backdropUrl.takeIf { it.isNotBlank() },
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth().height((112f * scale).dp)
                .background(Color(0xFF080C11))
                .clip(
                    RoundedCornerShape(
                        topStart = (12f * scale).dp,
                        topEnd = (12f * scale).dp,
                    ),
                ),
        )
        Text(
            item.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(
                start = (12f * scale).dp,
                end = (12f * scale).dp,
                top = (9f * scale).dp,
            ),
        )
        Text(
            if (item.isEvent) item.eventStatus else item.plot.lineSequence().drop(1).firstOrNull()
                ?: item.plot.lineSequence().firstOrNull()
                ?: "Diretta",
            maxLines = if (item.isEvent) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            color = Color(0xFFB9C9DA),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(
                start = (12f * scale).dp,
                end = (12f * scale).dp,
                bottom = (10f * scale).dp,
            ),
        )
    }
}

@Composable
private fun TelevisionSearchLanding(
    firstHistory: FocusRequester,
    values: List<String>,
    onSelect: (String) -> Unit,
    onClear: () -> Unit,
) {
    val scale = LocalPrippiDimensions.current.uiScale
    Box(
        Modifier.fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF101B27), Color(0xFF060A0F)),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                Icons.Default.Search,
                contentDescription = null,
                tint = Color(0xFF86C9FF),
                modifier = Modifier.size((72f * scale).dp),
            )
            Spacer(Modifier.height((18f * scale).dp))
            Text(
                "Cosa vuoi guardare?",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Black,
            )
            Text(
                "Cerca film, serie TV e anime in un unico catalogo.",
                color = Color(0xFFB9C9DA),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = (8f * scale).dp),
            )
            if (values.isNotEmpty()) {
                Spacer(Modifier.height((34f * scale).dp))
                Text(
                    "Ricerche recenti",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                LazyRow(
                    modifier = Modifier.fillMaxWidth().padding(top = (14f * scale).dp).focusRequester(firstHistory).focusGroup(),
                    contentPadding = PaddingValues(horizontal = (56f * scale).dp),
                    horizontalArrangement = Arrangement.spacedBy((12f * scale).dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(values, key = { "tv-history:${it.lowercase(Locale.ROOT)}" }) { query ->
                        TelevisionFilterButton(label = query, selected = false, onClick = { onSelect(query) })
                    }
                    item(key = "tv-history:clear") {
                        TextButton(
                            onClick = onClear,
                            modifier = Modifier.tvFocusableFrame(
                                true,
                                RoundedCornerShape((22f * scale).dp),
                            ),
                        ) { Text("Cancella cronologia") }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelevisionSearchResults(
    items: List<ContentItem>,
    query: String,
    filter: String,
    loading: Boolean,
    onFilter: (String) -> Unit,
    onClick: (ContentItem) -> Unit,
) {
    val dimensions = LocalPrippiDimensions.current
    val scale = dimensions.uiScale
    val choices = listOf(
        "all" to "Tutti",
        "film" to "Film",
        "serie" to "Serie",
        "anime" to "Anime",
    )
    val shown = remember(filter, items) { if (filter == "all") items else items.filter { it.searchType == filter } }
    val positionKey = "tv-search:$query:$filter"
    val gridState = rememberGridPosition(positionKey)
    val rememberedKey = remember(positionKey) { tvSearchSelectedCards[positionKey] }
    val restoreIndex = remember(positionKey, shown) {
        shown.indexOfFirst { it.stableKey == rememberedKey }
            .takeIf { it >= 0 } ?: gridState.firstVisibleItemIndex.coerceIn(0, shown.lastIndex.coerceAtLeast(0))
    }
    val firstResultFocus = remember(positionKey) { FocusRequester() }
    LaunchedEffect(positionKey, shown.isNotEmpty()) {
        if (shown.isNotEmpty()) {
            withFrameNanos { }
            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == restoreIndex }) {
                gridState.scrollToItem(restoreIndex)
            }
            withFrameNanos { }
            runCatching { firstResultFocus.requestFocus() }
        }
    }
    Column(Modifier.fillMaxSize().focusGroup()) {
        Row(
            Modifier.fillMaxWidth().padding(
                start = dimensions.screenHorizontalPadding,
                end = dimensions.screenHorizontalPadding,
                top = (18f * scale).dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Risultati",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Black,
            )
            Text(
                "${shown.size}",
                color = Color(0xFF86C9FF),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = (14f * scale).dp),
            )
        }
        LazyRow(
            modifier = Modifier.focusGroup(),
            contentPadding = PaddingValues(
                horizontal = dimensions.screenHorizontalPadding,
                vertical = (12f * scale).dp,
            ),
            horizontalArrangement = Arrangement.spacedBy((12f * scale).dp),
        ) {
            items(choices, key = { it.first }) { (value, label) ->
                TelevisionFilterButton(
                    label = label,
                    selected = filter == value,
                    onClick = { onFilter(value) },
                )
            }
        }
        if (shown.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (loading) CircularProgressIndicator()
                else Text("Nessun risultato per questa categoria")
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive((190f * scale).dp),
                state = gridState,
                modifier = Modifier.weight(1f).fillMaxWidth().focusGroup(),
                contentPadding = PaddingValues(
                    start = dimensions.screenHorizontalPadding,
                    end = dimensions.screenHorizontalPadding,
                    top = (6f * scale).dp,
                    bottom = (36f * scale).dp,
                ),
                verticalArrangement = Arrangement.spacedBy((18f * scale).dp),
                horizontalArrangement = Arrangement.spacedBy((18f * scale).dp),
            ) {
                gridItemsIndexed(
                    items = shown,
                    key = { index, item -> "search:$index:${item.stableKey}" },
                    contentType = { _, _ -> "search-poster" },
                ) { index, item ->
                    TelevisionPosterCard(
                        item,
                        modifier = if (index == restoreIndex.coerceIn(0, shown.lastIndex)) Modifier.focusRequester(firstResultFocus) else Modifier,
                        onClick = { tvSearchSelectedCards[positionKey] = item.stableKey; onClick(item) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TelevisionBrowseLanding(
    macros: List<ContentItem>,
    loading: Boolean,
    onMacro: (ContentItem) -> Unit,
) {
    val dimensions = LocalPrippiDimensions.current
    Column(Modifier.fillMaxSize().focusGroup()) {
        Text(
            "Sfoglia",
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Black,
            modifier = Modifier.padding(
                horizontal = dimensions.screenHorizontalPadding,
                vertical = (28f * dimensions.uiScale).dp,
            ),
        )
        TelevisionCatalog(macros, loading, onMacro)
    }
}

@Composable
private fun TelevisionBrowseCatalog(
    macros: List<ContentItem>,
    items: List<ContentItem>,
    selectedFilterKey: String,
    positionKey: String,
    loading: Boolean,
    onClick: (ContentItem) -> Unit,
) {
    val dimensions = LocalPrippiDimensions.current
    val scale = dimensions.uiScale
    val filters = remember(items) { items.filter(::isBrowseControl).distinctBy { "${it.action}:${it.title}" } }
    val content = remember(items) { items.filterNot(::isBrowseControl) }
    val more = items.firstOrNull { it.action == "_app_macro_more" }
    val gridState = rememberGridPosition("tv:$positionKey")
    BrowseAutoPaging(gridState, more, content.size, loading, onClick)
    val activeMacro = remember(items) {
        items.firstOrNull()?.toJson()?.optString("_app_macro").orEmpty()
    }
    val firstBrowseFocus = remember(positionKey) { FocusRequester() }
    val savedCard = remember(positionKey) { tvSearchSelectedCards["tv:$positionKey"] }
    val startIndex = remember(positionKey) { gridState.firstVisibleItemIndex }
    val restoreIndex = remember(positionKey, content) {
        content.indexOfFirst { it.stableKey == savedCard }.takeIf { it >= 0 }
            ?: startIndex.coerceIn(0, content.lastIndex.coerceAtLeast(0))
    }
    LaunchedEffect(positionKey, content.isNotEmpty()) {
        if (content.isNotEmpty()) {
            withFrameNanos { }
            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == restoreIndex }) {
                gridState.scrollToItem(restoreIndex)
            }
            withFrameNanos { }
            runCatching { firstBrowseFocus.requestFocus() }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Text(
            "Sfoglia",
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Black,
            modifier = Modifier.padding(
                start = dimensions.screenHorizontalPadding,
                end = dimensions.screenHorizontalPadding,
                top = (20f * scale).dp,
            ),
        )
        LazyRow(
            modifier = Modifier.focusGroup(),
            contentPadding = PaddingValues(
                horizontal = dimensions.screenHorizontalPadding,
                vertical = (10f * scale).dp,
            ),
            horizontalArrangement = Arrangement.spacedBy((10f * scale).dp),
        ) {
            itemsIndexed(
                items = macros,
                key = { index, macro -> "browse-macro:$index:${macro.stableKey}" },
                contentType = { _, _ -> "browse-macro" },
            ) { _, macro ->
                val macroId = macro.toJson().optString("_app_macro")
                TelevisionFilterButton(
                    label = macro.title,
                    selected = macroId.isNotBlank() && macroId == activeMacro,
                    onClick = { onClick(macro) },
                )
            }
        }
        if (filters.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.focusGroup(),
                contentPadding = PaddingValues(
                    horizontal = dimensions.screenHorizontalPadding,
                    vertical = (4f * scale).dp,
                ),
                horizontalArrangement = Arrangement.spacedBy((8f * scale).dp),
            ) {
                items(filters, key = { "filter:${it.action}:${it.title}" }) { filter ->
                    TelevisionFilterButton(
                        label = filter.title,
                        selected = filter.stableKey == selectedFilterKey,
                        compact = true,
                        onClick = { onClick(filter) },
                    )
                }
            }
        }
        if (content.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (loading) CircularProgressIndicator()
                else Text("Nessun contenuto disponibile")
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive((190f * scale).dp),
                state = gridState,
                modifier = Modifier.weight(1f).fillMaxWidth().focusGroup(),
                contentPadding = PaddingValues(
                    start = dimensions.screenHorizontalPadding,
                    end = dimensions.screenHorizontalPadding,
                    top = (10f * scale).dp,
                    bottom = (36f * scale).dp,
                ),
                verticalArrangement = Arrangement.spacedBy((18f * scale).dp),
                horizontalArrangement = Arrangement.spacedBy((18f * scale).dp),
            ) {
                gridItemsIndexed(
                    items = content,
                    key = { index, item -> "browse:$index:${item.stableKey}" },
                    contentType = { _, _ -> "browse-poster" },
                ) { index, item ->
                    TelevisionPosterCard(
                        item,
                        modifier = if (index == restoreIndex.coerceIn(0, content.lastIndex)) Modifier.focusRequester(firstBrowseFocus) else Modifier,
                        onClick = { tvSearchSelectedCards["tv:$positionKey"] = item.stableKey; onClick(item) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TelevisionFilterButton(
    label: String,
    selected: Boolean,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val scale = LocalPrippiDimensions.current.uiScale
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier.heightIn(min = (if (compact) 40f * scale else 46f * scale).dp)
            .semantics { this.selected = selected; role = androidx.compose.ui.semantics.Role.Tab }
            .onFocusChanged { focused = it.isFocused }
            .border(
                (if (focused) 4f * scale else 1f * scale).dp,
                if (focused) TvFocusBorder else if (selected) Color(0xFF88D6FF) else Color(0xFF60798F),
                RoundedCornerShape((20f * scale).dp),
            )
            .background(
                when {
                    focused -> TvFocusBorder
                    selected -> Color(0xFF1D527D)
                    else -> Color(0xFF111B25)
                },
                RoundedCornerShape((20f * scale).dp),
            )
            .clickable(onClick = onClick)
            .padding(
                horizontal = (if (compact) 14f * scale else 18f * scale).dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (focused) TvFocusInk else Color.White,
            style = if (compact) {
                MaterialTheme.typography.labelMedium
            } else {
                MaterialTheme.typography.labelLarge
            },
            maxLines = 1,
        )
    }
}

@Composable
private fun TelevisionPosterCard(
    item: ContentItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val dimensions = LocalPrippiDimensions.current
    val scale = dimensions.uiScale
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier.fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .then(if (focused) Modifier.scale(dimensions.focusScale) else Modifier)
            .zIndex(if (focused) 2f else 0f)
            .then(if (focused) Modifier.border(
                (4f * scale).dp, TvFocusBorder, RoundedCornerShape((12f * scale).dp)
            ) else Modifier)
            .background(Color(0xFF111B25), RoundedCornerShape((12f * scale).dp))
            .clickable(onClick = onClick),
    ) {
        Box {
            AppImage(
                model = item.posterUrl.ifBlank { item.backdropUrl },
                fallbackModel = item.backdropUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                    .clip(
                        RoundedCornerShape(
                            topStart = (12f * scale).dp,
                            topEnd = (12f * scale).dp,
                        ),
                    ),
            )
            PosterQualityBadge(item, Modifier.align(Alignment.BottomEnd))
        }
        Text(
            item.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(
                start = (9f * scale).dp,
                end = (9f * scale).dp,
                top = (8f * scale).dp,
            ).heightIn(min = (52f * scale).dp),
        )
        Text(
            posterMetadata(item),
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFFB8C7D7),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(
                start = (9f * scale).dp,
                end = (9f * scale).dp,
                bottom = (9f * scale).dp,
            ),
        )
    }
}

@Composable
private fun TelevisionCatalog(
    items: List<ContentItem>,
    loading: Boolean,
    onClick: (ContentItem) -> Unit,
) {
    val dimensions = LocalPrippiDimensions.current
    val scale = dimensions.uiScale
    if (items.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (loading) CircularProgressIndicator() else Text("Nessun contenuto disponibile")
        }
        return
    }
    val firstCatalogFocus = remember(items) { FocusRequester() }
    LaunchedEffect(items) {
        delay(120)
        runCatching { firstCatalogFocus.requestFocus() }
    }
    LazyColumn(
        Modifier.fillMaxSize().focusGroup(),
        contentPadding = PaddingValues(
            horizontal = dimensions.screenHorizontalPadding,
            vertical = (12f * scale).dp,
        ),
        verticalArrangement = Arrangement.spacedBy((18f * scale).dp),
    ) {
        itemsIndexed(items.chunked(4), key = { index, _ -> "catalog-row:$index" }) { rowIndex, row ->
            Row(
                Modifier.focusGroup(),
                horizontalArrangement = Arrangement.spacedBy((18f * scale).dp),
            ) {
                row.forEachIndexed { columnIndex, item ->
                    val itemIndex = rowIndex * 4 + columnIndex
                    if (item.posterUrl.isBlank() && item.backdropUrl.isBlank()) {
                        TelevisionActionCard(
                            item,
                            modifier = if (itemIndex == 0) Modifier.focusRequester(firstCatalogFocus) else Modifier,
                            onClick = { onClick(item) },
                        )
                    } else {
                        TelevisionMediaCard(
                            item = item,
                            modifier = if (itemIndex == 0) Modifier.focusRequester(firstCatalogFocus) else Modifier,
                            onFocused = {},
                            onClick = { onClick(item) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TelevisionActionCard(
    item: ContentItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val dimensions = LocalPrippiDimensions.current
    val scale = dimensions.uiScale
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier.width((230f * scale).dp).height((170f * scale).dp)
            .onFocusChanged { focused = it.isFocused }
            .then(if (focused) Modifier.scale(dimensions.focusScale) else Modifier)
            .zIndex(if (focused) 2f else 0f)
            .border(
                (if (focused) 4f * scale else 1f * scale).dp,
                if (focused) TvFocusBorder else Color(0xFF32475B),
                RoundedCornerShape((14f * scale).dp),
            )
            .background(
                if (focused) TvFocusBackground else Color(0xFF111B25),
                RoundedCornerShape((14f * scale).dp),
            )
            .clickable(onClick = onClick)
            .padding((18f * scale).dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Icon(
            Icons.Default.List,
            contentDescription = null,
            modifier = Modifier.size((34f * scale).dp),
        )
        Text(
            item.title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun rememberOfflineMovie(item: ContentItem, downloads: List<DownloadEntry>): Boolean {
    if (item.isSeries || item.isEpisode || item.isLive) return false
    val revision = remember(downloads) { OfflinePlaybackPolicy.availabilityRevision(downloads) }
    var saved by remember(item.continueWatchingKey) { mutableStateOf(false) }
    LaunchedEffect(item.continueWatchingKey, revision) {
        saved = withContext(Dispatchers.Default) { OfflinePlaybackPolicy.find(item, downloads) != null }
    }
    return saved
}

@Composable
private fun rememberOfflineEpisodes(episodes: List<ContentItem>, downloads: List<DownloadEntry>): Set<Int> {
    // Keep the last result visible during refresh; reset only for a new episode
    // list, whose indices refer to different rows (e.g. a season change).
    var available by remember(episodes) { mutableStateOf(emptySet<Int>()) }
    val revision = remember(downloads) { OfflinePlaybackPolicy.availabilityRevision(downloads) }
    LaunchedEffect(episodes, revision) {
        available = withContext(Dispatchers.Default) {
            val index = OfflinePlaybackPolicy.Availability(downloads)
            episodes.indices.filterTo(mutableSetOf()) { index.contains(episodes[it]) }
        }
    }
    return available
}

// Position only, bounded and process-local: never store media URLs or CW here.
private val pageScrollPositions = object : LinkedHashMap<String, Pair<Int, Int>>(24, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Int, Int>>?) = size > 24
}
// Home has many rows: it must not compete with detail pages for the small LRU.
private val homeScrollPositions = mutableMapOf<String, Pair<Int, Int>>()
private val gridPositions = object : LinkedHashMap<String, Pair<Int, Int>>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Int, Int>>?) = size > 64
}
private val tvSearchSelectedCards = object : LinkedHashMap<String, String>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 64
}

private fun browsePositionKey(state: AppUiState): String = buildString {
    append("browse:").append(state.browseRootPage).append(':')
    state.browseStack.forEach { append(it.channel).append(':').append(it.title).append('/') }
    append(state.pageTitle).append(':').append(state.browseSelectedFilterKey)
}

@Composable
private fun rememberGridPosition(key: String): androidx.compose.foundation.lazy.grid.LazyGridState {
    val state = remember(key) {
        val saved = gridPositions[key]
        androidx.compose.foundation.lazy.grid.LazyGridState(saved?.first ?: 0, saved?.second ?: 0)
    }
    DisposableEffect(key, state) {
        onDispose { gridPositions[key] = state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
    }
    return state
}

@Composable
private fun rememberPageScrollState(key: String): androidx.compose.foundation.lazy.LazyListState {
    val positions = if (key.startsWith("home-")) homeScrollPositions else pageScrollPositions
    val state = remember(key) {
        val saved = positions[key]
        androidx.compose.foundation.lazy.LazyListState(saved?.first ?: 0, saved?.second ?: 0)
    }
    DisposableEffect(key, state) {
        onDispose { positions[key] = state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
    }
    return state
}

@Composable
private fun TelevisionDetail(
    item: ContentItem,
    downloads: List<DownloadEntry>,
    progressItem: ContentItem?,
    overview: String,
    episodes: List<ContentItem>,
    selectedSeason: Int,
    loading: Boolean,
    onBack: () -> Unit,
    onSeason: (Int) -> Unit,
    onPlay: (ContentItem, Boolean) -> Unit,
    onDownload: (ContentItem) -> Unit,
    onTrailer: (ContentItem) -> Unit,
    onRemoveProgress: (ContentItem) -> Unit,
    previewUrls: List<String>,
    onPreviewUnavailable: () -> Unit,
) {
    val dimensions = LocalPrippiDimensions.current
    val scale = dimensions.uiScale
    val visibleEpisodes = remember(episodes, selectedSeason) {
        episodes.filter { selectedSeason <= 0 || it.season == selectedSeason }
    }
    val offlineEpisodes = rememberOfflineEpisodes(visibleEpisodes, downloads)
    val offlineMovie = rememberOfflineMovie(item, downloads)
    val detailScroll = rememberLazyListState()
    val primaryActionFocus = remember(item.stableKey) { FocusRequester() }
    LaunchedEffect(item.stableKey) {
        withFrameNanos { }
        runCatching { primaryActionFocus.requestFocus() }
    }
    LazyColumn(
        Modifier.fillMaxSize().focusGroup(),
        state = detailScroll,
        contentPadding = PaddingValues(bottom = (44f * scale).dp),
        verticalArrangement = Arrangement.spacedBy((20f * scale).dp),
    ) {
        item(key = "detail-hero") {
            Box(Modifier.fillMaxWidth().height((390f * scale).dp)) {
                AppImage(
                    model = item.backdropUrl.ifBlank { item.posterUrl },
                    fallbackModel = item.posterUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(.62f),
                )
                if (previewUrls.isNotEmpty()) {
                    Box(
                        Modifier.align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .fillMaxWidth(0.62f),
                    ) {
                        TelevisionTrailerPreview(
                            urls = previewUrls,
                            onUnavailable = onPreviewUnavailable,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Text(
                            "ANTEPRIMA TRAILER · AUDIO DISATTIVATO",
                            color = Color(0xFFC4D4E4),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.align(Alignment.BottomEnd)
                                .padding(
                                    end = (28f * scale).dp,
                                    bottom = (18f * scale).dp,
                                )
                                .background(
                                    Color(0xB3060A0F),
                                    RoundedCornerShape((6f * scale).dp),
                                )
                                .padding(
                                    horizontal = (10f * scale).dp,
                                    vertical = (6f * scale).dp,
                                ),
                        )
                    }
                }
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFF060A0F), Color(0xE6060A0F), Color(0x30060A0F)),
                        ),
                    ),
                )
                Column(
                    Modifier.align(Alignment.CenterStart)
                        .fillMaxWidth().padding(horizontal = dimensions.screenHorizontalPadding),
                    verticalArrangement = Arrangement.spacedBy((12f * scale).dp),
                ) {
                    Text(
                        item.episodeHeading,
                        modifier = Modifier.width((600f * scale).dp),
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Black,
                        maxLines = 2,
                    )
                    Text(
                        listOfNotNull(
                            item.episodeSeriesLabel.takeIf { it.isNotBlank() },
                            item.year.takeIf { it > 0 }?.toString(),
                            item.certification.takeIf { it.isNotBlank() },
                            item.runtimeMinutes.takeIf { it > 0 }?.let(::formatRuntimeMinutes),
                            item.genres.takeIf { it.isNotBlank() },
                            item.rating.takeIf { it > 0 }?.let {
                                "★ ${String.format(Locale.US, "%.1f", it)}"
                            },
                        ).joinToString("  ·  "),
                        color = Color(0xFFBBD7EF),
                        modifier = Modifier.width((600f * scale).dp),
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        overview.ifBlank { item.plot },
                        modifier = Modifier.width((600f * scale).dp),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color(0xFFE4EBF3),
                    )
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).focusGroup().padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy((12f * scale).dp),
                    ) {
                        TelevisionDetailActionButton(
                            label = continueWatchingActionLabel(item, progressItem),
                            icon = Icons.Default.PlayArrow,
                            primary = true,
                            modifier = Modifier.focusRequester(primaryActionFocus),
                            onClick = { onPlay(item, progressItem != null) },
                        )
                        TelevisionDetailActionButton(
                            label = "Trailer",
                            icon = Icons.Default.PlayArrow,
                            onClick = { onTrailer(item) },
                        )
                        TelevisionDetailActionButton(
                            label = if (offlineMovie) "Disponibile offline" else "Scarica",
                            icon = if (offlineMovie) Icons.Default.CheckCircle else Icons.Default.Download,
                            onClick = { if (offlineMovie) onPlay(item, true) else onDownload(item) },
                        )
                        if (progressItem != null) {
                            TelevisionDetailActionButton(
                                label = "Rimuovi da CW",
                                icon = Icons.Default.DeleteOutline,
                                onClick = { onRemoveProgress(item) },
                            )
                        }
                        TelevisionDetailActionButton(
                            label = "Indietro",
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            onClick = onBack,
                        )
                    }
                }
            }
        }
        if (item.hasEditorialCredits()) {
            item(key = "detail-credits") {
                EditorialCreditsPanel(
                    item = item,
                    modifier = Modifier.fillMaxWidth().padding(
                        horizontal = dimensions.screenHorizontalPadding,
                    ),
                    television = true,
                )
            }
        }
        if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        if (episodes.isNotEmpty()) {
            item(key = "seasons") {
                val seasons = episodes.map { it.season }.filter { it > 0 }.distinct().sorted()
                LazyRow(
                    contentPadding = PaddingValues(
                        horizontal = dimensions.screenHorizontalPadding,
                    ),
                    horizontalArrangement = Arrangement.spacedBy((10f * scale).dp),
                ) {
                    items(seasons, key = { it }) { season ->
                        TelevisionFilterButton(
                            label = "Stagione $season",
                            selected = selectedSeason == season,
                            onClick = { onSeason(season) },
                        )
                    }
                }
            }
            item(key = "episode-title") {
                Text(
                    "Episodi",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(
                        horizontal = dimensions.screenHorizontalPadding,
                    ),
                )
            }
            item(key = "episodes") {
                LazyRow(
                    contentPadding = PaddingValues(
                        horizontal = dimensions.screenHorizontalPadding,
                        vertical = (8f * scale).dp,
                    ),
                    horizontalArrangement =
                        Arrangement.spacedBy(dimensions.cardSpacing),
                ) {
                    itemsIndexed(
                        visibleEpisodes,
                        key = { index, episode -> "${episode.stableKey}:$index" },
                    ) { index, episode ->
                        val offline = index in offlineEpisodes
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            TelevisionMediaCard(
                                item = episode,
                                onFocused = {},
                                onClick = { onPlay(episode, true) },
                            )
                            TelevisionDetailActionButton(
                                label = if (offline) "Disponibile offline" else "Scarica puntata",
                                icon = if (offline) Icons.Default.CheckCircle else Icons.Default.Download,
                                onClick = { if (offline) onPlay(episode, true) else onDownload(episode) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelevisionDetailActionButton(
    label: String,
    icon: ImageVector,
    primary: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scale = LocalPrippiDimensions.current.uiScale
    var focused by remember { mutableStateOf(false) }
    val normalBackground = if (primary) Color(0xFF164773) else Color(0xFF172431)
    val normalForeground = Color.White
    val background = if (focused) Color.White else normalBackground
    val foreground = if (focused) Color(0xFF071019) else normalForeground
    Row(
        modifier
            .heightIn(min = (52f * scale).dp)
            .onFocusChanged { focused = it.isFocused }
            .scale(if (focused) 1.025f else 1f)
            .zIndex(if (focused) 3f else 0f)
            .border(
                width = if (focused) (4f * scale).dp else (1f * scale).dp,
                color = if (focused) TvFocusBorder else Color(0xFF52677A),
                shape = RoundedCornerShape((12f * scale).dp),
            )
            .background(background, RoundedCornerShape((12f * scale).dp))
            .clickable(onClick = onClick)
            .padding(horizontal = (22f * scale).dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((8f * scale).dp),
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = foreground,
            modifier = Modifier.size((24f * scale).dp),
        )
        Text(
            label,
            color = foreground,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@android.annotation.SuppressLint("SetJavaScriptEnabled")
@Composable
private fun TelevisionTrailerPreview(
    urls: List<String>,
    onUnavailable: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val videoIds = remember(urls) {
        urls.mapNotNull(::trailerYoutubeId).distinct()
    }
    if (videoIds.isEmpty()) return

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var lifecycleResumed by remember(lifecycleOwner) {
        mutableStateOf(
            lifecycleOwner.lifecycle.currentState.isAtLeast(
                androidx.lifecycle.Lifecycle.State.RESUMED,
            ),
        )
    }
    var webView by remember(videoIds) {
        mutableStateOf<android.webkit.WebView?>(null)
    }
    val rendererGoneViews = remember(videoIds) {
        java.util.Collections.newSetFromMap(
            java.util.WeakHashMap<android.webkit.WebView, Boolean>(),
        )
    }
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, _ ->
            lifecycleResumed = lifecycleOwner.lifecycle.currentState.isAtLeast(
                androidx.lifecycle.Lifecycle.State.RESUMED,
            )
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    if (!lifecycleResumed) return

    androidx.compose.ui.viewinterop.AndroidView(
        modifier = modifier,
        factory = { context ->
            android.webkit.WebView(context).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.allowContentAccess = false
                settings.allowFileAccess = false
                isFocusable = false
                isFocusableInTouchMode = false
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                setOnTouchListener { _, _ -> true }
                webViewClient = renderAwareWebViewClient { failedView ->
                    rendererGoneViews.add(failedView)
                    android.util.Log.w(
                        "PrippiTrailer",
                        "Renderer preview terminato; fallback al backdrop",
                    )
                    failedView.post(onUnavailable)
                }
                loadDataWithBaseURL(
                    "$TRAILER_PLAYER_ORIGIN/",
                    trailerPlayerHtml(
                        JSONArray(videoIds).toString(),
                        showNativeControls = false,
                        muted = true,
                    ),
                    "text/html",
                    "UTF-8",
                    null,
                )
                webView = this
            }
        },
        onRelease = { released ->
            if (webView === released) webView = null
            if (!rendererGoneViews.remove(released)) {
                released.stopLoading()
                released.loadUrl("about:blank")
            }
            released.removeAllViews()
            released.destroy()
        },
    )
    LaunchedEffect(videoIds, webView) {
        val activeWebView = webView ?: return@LaunchedEffect
        delay(10_000)
        if (rendererGoneViews.contains(activeWebView)) return@LaunchedEffect
        activeWebView.evaluateJavascript(
            "Boolean(window.__prippiTrailerPlaying)",
        ) { result ->
            if (result != "true") onUnavailable()
        }
    }
}

@Composable
private fun BrowseLanding(
    macros: List<ContentItem>,
    loading: Boolean,
    onMacro: (ContentItem) -> Unit,
) {
    if (macros.isEmpty() && loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val dimensions = LocalPrippiDimensions.current
    Column(Modifier.fillMaxSize()) {
        Text(
            "Sfoglia",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Black,
            modifier = Modifier.padding(
                start = dimensions.screenHorizontalPadding,
                end = dimensions.screenHorizontalPadding,
                top = 18.dp,
                bottom = 4.dp,
            ),
        )
        Text(
            "Scegli un catalogo, poi esplora generi e poster.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = dimensions.screenHorizontalPadding),
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 168.dp),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(
                start = dimensions.screenHorizontalPadding,
                end = dimensions.screenHorizontalPadding,
                top = 18.dp,
                bottom = 28.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(dimensions.cardSpacing),
            verticalArrangement = Arrangement.spacedBy(dimensions.cardSpacing),
        ) {
            gridItemsIndexed(
                macros,
                key = { index, item -> "macro:${item.title}:$index" },
            ) { index, macro ->
                BrowseMacroCard(macro, index, onMacro)
            }
        }
    }
}

@Composable
private fun BrowseMacroCard(
    macro: ContentItem,
    index: Int,
    onClick: (ContentItem) -> Unit,
) {
    val accents = listOf(
        Color(0xFF12395A) to Color(0xFF1F6A8A),
        Color(0xFF3B234F) to Color(0xFF764A78),
        Color(0xFF173E35) to Color(0xFF33745E),
        Color(0xFF4A2C20) to Color(0xFF8A5A38),
    )
    val (start, end) = accents[index % accents.size]
    Card(
        modifier = Modifier.fillMaxWidth().height(138.dp).clickable { onClick(macro) },
        shape = RoundedCornerShape(16.dp),
    ) {
        Box(
            Modifier.fillMaxSize().background(Brush.linearGradient(listOf(start, end))),
        ) {
            Icon(
                Icons.Default.List,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.18f),
                modifier = Modifier.align(Alignment.TopEnd).padding(14.dp).size(54.dp),
            )
            Column(
                Modifier.align(Alignment.BottomStart).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    macro.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Black,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "Generi e catalogo",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.78f),
                )
            }
        }
    }
}

@Composable
private fun DownloadSeriesHeader(group: List<DownloadEntry>, expanded: Boolean, tv: Boolean, toggle: () -> Unit) {
    val first = group.first()
    val complete = group.count { it.isComplete }
    val active = group.count { it.isActive }
    val bytes = group.sumOf { it.totalBytes }
    val summary = buildList {
        add(if (complete == group.size) "$complete episodi" else "$complete di ${group.size} disponibili")
        val seasons = group.map { it.season }.distinct().size
        if (seasons > 1) add("$seasons stagioni")
        if (bytes > 0) add(formatBytes(bytes))
    }.joinToString(" · ")
    val shape = RoundedCornerShape(16.dp)
    var focused by remember { mutableStateOf(false) }
    val foreground = if (focused) Color(0xFF091728) else Color.White
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)
        .onFocusChanged { focused = tv && it.isFocused }
        .clip(shape).background(if (focused) Color.White else if (expanded) Color(0xFF1B334C) else Color(0xFF142437))
        .clickable(onClickLabel = if (expanded) "Comprimi episodi" else "Mostra episodi", onClick = toggle)
        .padding(12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AppImage(model = first.thumbnail, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.size(52.dp, 72.dp).clip(RoundedCornerShape(8.dp)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(first.showTitle.ifBlank { first.title }, color = foreground, fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(summary, color = foreground.copy(alpha = 0.83f), style = MaterialTheme.typography.bodySmall)
            if (complete != group.size) {
                val issue = group.count { it.status == "error" || it.status == "done" && !it.offlineAvailable }
                Text(buildList {
                    if (active > 0) add("$active in corso o in coda")
                    if (issue > 0) add("$issue con errori")
                    if (group.any { it.status == "paused" }) add("In pausa")
                }.joinToString(" · "), color = if (focused) foreground else Color(0xFFB7D9FF),
                    style = MaterialTheme.typography.labelMedium)
            }
        }
        Icon(if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = null, tint = foreground, modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun CompletedDownloadInfo(entry: DownloadEntry) {
    var details by remember(entry.key, entry.mediaPath) { mutableStateOf<DownloadMediaInfo?>(null) }
    LaunchedEffect(entry.key, entry.mediaPath, entry.totalBytes) {
        details = withContext(Dispatchers.IO) { DownloadMediaInfo.read(entry) }
    }
    val size = details?.bytes ?: entry.totalBytes
    Text(buildList {
        if (size > 0) add(formatBytes(size))
        details?.let { add(if (it.durationMs > 0) formatDuration(it.durationMs) else "Durata non disponibile") }
    }.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadsPage(
    entries: List<DownloadEntry>,
    loading: Boolean,
    isTelevision: Boolean = false,
    onAddYoutube: (() -> Unit)? = null,
    onPlay: (DownloadEntry) -> Unit,
    onPause: (DownloadEntry) -> Unit,
    onResume: (DownloadEntry) -> Unit,
    onRemove: (DownloadEntry) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scale = LocalPrippiDimensions.current.uiScale
    val motion = android.os.Build.VERSION.SDK_INT < 26 || android.animation.ValueAnimator.areAnimatorsEnabled()
    var pendingRemoval by remember { mutableStateOf<DownloadEntry?>(null) }
    var exportTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val copyProgress by DownloadExport.progress.collectAsState()
    val pendingKeys by DownloadExport.pendingKeys.collectAsState()
    val copyResult by DownloadExport.result.collectAsState()
    val exportedKeys by DownloadExport.exportedKeys.collectAsState()
    LaunchedEffect(context) { DownloadExport.restoreExported(context) }
    val picker = downloadFolderPicker { tree ->
        entries.firstOrNull { it.key == exportTarget }?.let { entry ->
            val queued = runCatching { DownloadExport.enqueue(context, tree, entry) }.isSuccess
            if (queued) DownloadForegroundService.start(context)
            android.widget.Toast.makeText(context,
                if (queued) "Copia esterna aggiunta alla coda" else "Impossibile accodare la copia",
                android.widget.Toast.LENGTH_SHORT).show()
        }
        exportTarget = null
    }
    val cancelRemovalFocusRequester = remember { FocusRequester() }
    LaunchedEffect(pendingRemoval?.key) {
        if (isTelevision && pendingRemoval != null) {
            withFrameNanos { }
            runCatching { cancelRemovalFocusRequester.requestFocus() }
        }
    }
    pendingRemoval?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text("Eliminare il download?") },
            text = {
                Text("Vuoi eliminare \"${entry.displayTitle}\" e rimuovere il file scaricato dal dispositivo?")
            },
            confirmButton = {
                TextButton(
                    modifier = Modifier.tvFocusableFrame(isTelevision),
                    onClick = {
                        pendingRemoval = null
                        // The external copy stays where it is; only the green mark belongs to this download.
                        DownloadExport.forgetExported(context, entry.key)
                        onRemove(entry)
                    },
                ) { Text("Elimina") }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingRemoval = null },
                    modifier = Modifier.focusRequester(cancelRemovalFocusRequester).tvFocusableFrame(isTelevision),
                ) { Text("Annulla") }
            },
        )
    }
    val groups = remember(entries) { DownloadOrdering.groups(entries) }
    var expandedSeries by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val freeBytes = remember(entries) {
        runCatching { StatFs(context.filesDir.absolutePath).availableBytes }.getOrDefault(0L)
    }
    val freeLabel = String.format(Locale.ROOT, "%.1f GB liberi", freeBytes / 1_073_741_824.0)
    if (entries.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (loading) CircularProgressIndicator() else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    Icons.Default.Download,
                    contentDescription = null,
                    modifier = Modifier.size((52f * scale).dp),
                )
                Spacer(Modifier.height((8f * scale).dp))
                Text("Non hai ancora scaricato contenuti")
                Text("Apri un film o un episodio e premi Scarica", style = MaterialTheme.typography.bodySmall)
                if (!isTelevision && onAddYoutube != null) {
                    Button(onClick = onAddYoutube) { Text("Aggiungi da YouTube") }
                }
                Text(
                    freeLabel,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = (8f * scale).dp),
                )
            }
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize().focusGroup(), state = rememberPageScrollState("downloads")) {
        copyProgress?.let { progress ->
            item(key = "download-export-progress") {
                ListItem(
                    headlineContent = { Text("Salvataggio esterno · ${progress.percentage}%") },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(progress.title)
                            LinearProgressIndicator(progress = { progress.percentage / 100f }, modifier = Modifier.fillMaxWidth())
                            Text("${progress.phase} · ${exportEta(progress.remainingSeconds)}")
                        }
                    },
                )
            }
        }
        if (pendingKeys.isNotEmpty()) item(key = "download-export-queue") {
            Text("Copie esterne in coda o in corso: ${pendingKeys.size}", Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        }
        if (copyProgress == null && pendingKeys.isEmpty()) copyResult?.let { message ->
            item(key = "download-export-result") { Text(message, Modifier.padding(16.dp)) }
        }
        if (!isTelevision && onAddYoutube != null) item(key = "download-add-youtube") {
            Button(onClick = onAddYoutube, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("Aggiungi da YouTube")
            }
        }
        item(key = "download-storage") {
            ListItem(
                headlineContent = { Text("Spazio disponibile") },
                supportingContent = { Text(freeLabel) },
                leadingContent = { Icon(Icons.Default.Info, contentDescription = null) },
            )
            HorizontalDivider()
        }
        groups.forEach { group ->
            val grouped = group.size > 1
            if (grouped) {
                val id = group.first().seriesId
                val open = id in expandedSeries
                item(key = "series:$id") {
                    DownloadSeriesHeader(group, open, isTelevision) {
                        expandedSeries = ArrayList(expandedSeries).apply { if (open) remove(id) else add(id) }
                    }
                }
                if (!open) return@forEach
            }
        items(group, key = { it.key }) { entry ->
            var active by remember(entry.key) { mutableStateOf(false) }
            var speedBytesPerSecond by remember(entry.key) { mutableStateOf(0.0) }
            var previousBytes by remember(entry.key) { mutableStateOf(entry.totalBytes) }
            var previousSampleAt by remember(entry.key) { mutableStateOf(SystemClock.elapsedRealtime()) }
            LaunchedEffect(entry.totalBytes, entry.status) {
                val now = SystemClock.elapsedRealtime()
                val elapsedSeconds = (now - previousSampleAt) / 1000.0
                if (entry.status == "downloading" && elapsedSeconds > 0.25 && entry.totalBytes >= previousBytes) {
                    speedBytesPerSecond = (entry.totalBytes - previousBytes) / elapsedSeconds
                } else if (entry.status != "downloading") {
                    speedBytesPerSecond = 0.0
                }
                previousBytes = entry.totalBytes
                previousSampleAt = now
            }
            ListItem(
                headlineContent = {
                    Text(
                        if (grouped) entry.displayTitle.removePrefix(entry.showTitle + " · ") else entry.displayTitle,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip,
                        // The running title is equally useful with touch and a TV remote:
                        // it starts only when its container is too narrow to show it all.
                        modifier = Modifier
                            .fillMaxWidth()
                            .basicMarquee(
                                iterations = if (!motion || (isTelevision && !active)) 0 else Int.MAX_VALUE,
                                animationMode = androidx.compose.foundation.MarqueeAnimationMode.Immediately,
                                initialDelayMillis = 1200,
                                delayMillis = 900,
                            ),
                    )
                },
                supportingContent = {
                    Column {
                        val status = when (entry.status) {
                            "queued" -> "In coda"
                            "downloading" -> "Download ${entry.progress.toInt()}%"
                            "waiting_network" -> "In attesa della rete · ${entry.progress.toInt()}%"
                            "done" -> if (!entry.offlineAvailable) "File non disponibile" else
                                "Disponibile offline${entry.quality.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()}"
                            "paused" -> "In pausa · ${entry.progress.toInt()}%"
                            "error" -> "Errore${entry.error.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()}"
                            else -> entry.status
                        }
                        Text(status, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (entry.isComplete) CompletedDownloadInfo(entry)
                        if (entry.status in setOf("downloading", "paused") && (entry.totalBytes > 0L || entry.expectedBytes>0L)) {
                            val estimatedTotal = if(entry.expectedBytes>0)entry.expectedBytes else if (entry.progress > 0f) {
                                (entry.totalBytes / (entry.progress / 100.0)).toLong()
                            } else 0L
                            val details = buildList {
                                add("${formatBytes(entry.totalBytes)} scaricati")
                                if (estimatedTotal > entry.totalBytes) add("su ${if(entry.expectedBytes>0)"" else "~"}${formatBytes(estimatedTotal)}")
                                val speed=if(entry.expectedBytes>0)entry.speedBytesPerSecond else speedBytesPerSecond.toLong()
                                if (speed > 0 && entry.status == "downloading") {
                                    add("${formatBytes(speed)}/s")
                                    OfflineVodPolicy.etaSeconds(entry.totalBytes,estimatedTotal,speed)?.let {
                                        add("~${formatDuration(it*1000)} rimanenti")
                                    }
                                }
                            }.joinToString(" · ")
                            Text(details, style = MaterialTheme.typography.bodySmall)
                        }
                        if (entry.progress > 0f && !entry.isComplete) {
                            LinearProgressIndicator(
                                progress = { entry.progress / 100f },
                                modifier = Modifier.fillMaxWidth()
                                    .padding(top = (6f * scale).dp),
                            )
                        }
                    }
                },
                leadingContent = {
                    AppImage(
                        model = entry.thumbnail,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(
                                width = (52f * scale).dp,
                                height = (76f * scale).dp,
                            )
                            .clip(RoundedCornerShape((6f * scale).dp)),
                    )
                },
                trailingContent = {
                    Row {
                        when {
                            entry.isComplete -> IconButton(modifier = Modifier.tvFocusableFrame(isTelevision, RoundedCornerShape(24.dp)), onClick = { onPlay(entry) }) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "Riproduci offline")
                            }
                            entry.isActive -> IconButton(modifier = Modifier.tvFocusableFrame(isTelevision, RoundedCornerShape(24.dp)), onClick = { onPause(entry) }) {
                                Icon(Icons.Default.Pause, contentDescription = "Pausa")
                            }
                            entry.canResume -> IconButton(modifier = Modifier.tvFocusableFrame(isTelevision, RoundedCornerShape(24.dp)), onClick = { onResume(entry) }) {
                                Icon(Icons.Default.Replay, contentDescription = "Riprendi download")
                            }
                        }
                        if (entry.isComplete) {
                            IconButton(
                                enabled = entry.key !in pendingKeys,
                                modifier = Modifier.tvFocusableFrame(isTelevision, RoundedCornerShape(24.dp)),
                                onClick = { exportTarget = entry.key; picker() },
                            ) {
                                val exported = entry.key in exportedKeys
                                Icon(
                                    imageVector = if (exported) Icons.Default.CheckCircle else Icons.Default.Download,
                                    contentDescription = if (exported) "Già esportato. Salva un’altra copia"
                                        else "Salva una copia fuori dall’app",
                                    tint = if (exported) Color(0xFF81E3A0) else LocalContentColor.current,
                                )
                            }
                        }
                        if (!entry.isActive && entry.key !in pendingKeys) {
                            IconButton(modifier = Modifier.tvFocusableFrame(isTelevision, RoundedCornerShape(24.dp)), onClick = { pendingRemoval = entry }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Elimina download")
                            }
                        }
                    }
                },
                modifier = Modifier.onFocusChanged { active = it.hasFocus }.tvFocusableFrame(
                    isTelevision,
                    RoundedCornerShape((10f * scale).dp),
                ).clickable(
                    enabled = entry.isComplete,
                    onClickLabel = "Riproduci offline",
                ) { onPlay(entry) },
            )
            HorizontalDivider()
        }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1_024L) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    while (value >= 1_024.0 && unit < units.lastIndex) {
        value /= 1_024.0
        unit++
    }
    return if (value >= 100.0) String.format(Locale.ROOT, "%.0f %s", value, units[unit])
    else String.format(Locale.ROOT, "%.1f %s", value, units[unit])
}

@Composable
private fun ChannelPage(
    channels: List<ChannelInfo>,
    loading: Boolean,
    heading: String,
    onClick: (ChannelInfo) -> Unit,
) {
    if (channels.isEmpty() && loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text(
                heading,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(16.dp),
            )
        }
        items(channels, key = { it.id }) { channel ->
            ListItem(
                headlineContent = { Text(channel.title) },
                supportingContent = {
                    Text(channel.categories.joinToString(" · ").ifBlank { "Provider" })
                },
                leadingContent = {
                    AppImage(
                        model = channel.thumbnail,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)),
                    )
                },
                trailingContent = { Text("Apri") },
                modifier = Modifier.clickable { onClick(channel) },
            )
            HorizontalDivider()
        }
    }
}

@Composable
private fun TelevisionSettingsPage(
    categories: List<SettingCategory>,
    onChange: (AppSetting, Any) -> Unit,
    profileName: String, profileStatus: String, profileBusy: Boolean, onProfile: (String, String) -> Unit, profileError: String?,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val dimensions = LocalPrippiDimensions.current
    val scale = dimensions.uiScale
    fun runAction(setting: AppSetting) {
        when (setting.id) {
            "network_info" -> android.app.AlertDialog.Builder(context)
                .setTitle("Rete e dispositivo")
                .setMessage(networkSummary(context))
                .setPositiveButton("OK", null)
                .show()
            "send_log_to_dev" -> promptAndShareDiagnosticReport(context)
            else -> android.widget.Toast.makeText(
                context,
                "Azione non necessaria su Android",
                android.widget.Toast.LENGTH_SHORT,
            ).show()
        }
    }
    val settingsScroll = rememberPageScrollState("tv-settings")
    val checkFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        if (settingsScroll.firstVisibleItemIndex <= 1) runCatching { checkFocus.requestFocus() }
    }
    LazyColumn(
        Modifier.fillMaxSize().focusGroup(),
        state = settingsScroll,
        contentPadding = PaddingValues(
            start = dimensions.screenHorizontalPadding,
            end = dimensions.screenHorizontalPadding,
            top = (24f * scale).dp,
            bottom = (40f * scale).dp,
        ),
        verticalArrangement = Arrangement.spacedBy((12f * scale).dp),
    ) {
        item(key = "settings-title") {
            Text(
                "Impostazioni",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Black,
            )
        }
        item(key = "settings-update") { AppUpdatePanel(checkFocus) }
        item(key = "settings-live-access") { LiveAccessPanel() }
        item(key = "settings-profile") { ProfilePanel(profileName, profileStatus, profileBusy, onProfile, true, profileError) }
        item(key = "settings-download-destination") { DownloadExportSetting { it.tvFocusableFrame(true) } }
        categories.forEach { category ->
            item(key = "tv-category:${category.label}") {
                Text(
                    category.label,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(
                        top = (12f * scale).dp,
                        bottom = (2f * scale).dp,
                    ),
                )
            }
            items(category.settings, key = { "tv-setting:${it.channel}:${it.id}" }) { setting ->
                TelevisionSettingRow(setting, onChange, ::runAction)
            }
        }
    }
}

@Composable
private fun TelevisionSettingRow(
    setting: AppSetting,
    onChange: (AppSetting, Any) -> Unit,
    onAction: (AppSetting) -> Unit,
) {
    val dimensions = LocalPrippiDimensions.current
    val scale = dimensions.uiScale
    var focused by remember { mutableStateOf(false) }
    val valueLabel = when (setting.type) {
        "bool" -> if (setting.boolValue) "Attivo" else "Disattivato"
        "action" -> "Apri"
        else -> setting.value.ifBlank { setting.defaultValue }
    }
    fun activate() {
        when (setting.type) {
            "bool" -> onChange(setting, !setting.boolValue)
            "select", "list" -> if (setting.values.isNotEmpty()) {
                val current = setting.values.indexOf(setting.value).takeIf { it >= 0 } ?: -1
                onChange(setting, setting.values[(current + 1) % setting.values.size])
            }
            "slider" -> {
                val current = setting.value.toIntOrNull() ?: setting.defaultValue.toIntOrNull() ?: 0
                val minimum = setting.range.getOrNull(0) ?: current
                val step = setting.range.getOrNull(1) ?: 1
                val maximum = setting.range.getOrNull(2) ?: current
                onChange(setting, if (current + step <= maximum) current + step else minimum)
            }
            "action" -> onAction(setting)
            else -> Unit
        }
    }
    Row(
        Modifier.fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .border(
                (if (focused) 4f * scale else 1f * scale).dp,
                if (focused) TvFocusBorder else Color(0xFF2D4357),
                RoundedCornerShape((14f * scale).dp),
            )
            .background(
                if (focused) TvFocusBackground else Color(0xFF101923),
                RoundedCornerShape((14f * scale).dp),
            )
            .clickable(enabled = setting.enabled, onClick = ::activate)
            .padding(
                horizontal = (20f * scale).dp,
                vertical = (15f * scale).dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            setting.label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        Text(
            valueLabel,
            color = if (focused) Color.White else if (setting.enabled) Color(0xFF91CEFF) else Color(0xFFA6B5C4),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = (24f * scale).dp),
        )
    }
}

@Composable
private fun SettingsPage(
    categories: List<SettingCategory>,
    onChange: (AppSetting, Any) -> Unit,
    profileName: String, profileStatus: String, profileBusy: Boolean, onProfile: (String, String) -> Unit, profileError: String?,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    fun runAction(setting: AppSetting) {
        when (setting.id) {
            "network_info" -> android.app.AlertDialog.Builder(context)
                .setTitle("Rete e dispositivo")
                .setMessage(networkSummary(context))
                .setPositiveButton("OK", null)
                .show()
            "send_log_to_dev" -> promptAndShareDiagnosticReport(context)
            else -> android.widget.Toast.makeText(
                context, "Azione non necessaria su Android", android.widget.Toast.LENGTH_SHORT,
            ).show()
        }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item(key = "app-update") { AppUpdatePanel() }
        item(key = "live-access") { LiveAccessPanel() }
        item(key = "profile-sync") { ProfilePanel(profileName, profileStatus, profileBusy, onProfile, false, profileError) }
        item(key = "download-destination") { DownloadExportSetting() }
        categories.forEach { category ->
            item(key = "category:${category.label}") {
                Text(
                    category.label,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 8.dp),
                )
            }
            items(category.settings, key = { "setting:${it.channel}:${it.id}" }) { setting ->
                SettingRow(setting, onChange, ::runAction)
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun LiveAccessPanel() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var device by remember { mutableStateOf(LiveDeviceAccess.Status("loading")) }
    var requesting by remember { mutableStateOf(false) }
    var accessError by remember { mutableStateOf(false) }
    LaunchedEffect(context) {
        while (true) {
            if (!requesting) {
                try {
                    val next = withContext(Dispatchers.IO) { LiveDeviceAccess.check(context) }
                    if (!requesting) {
                        val becameActive = device.state == "pending" && next.state == "approved"
                        device = next
                        accessError = false
                        if (becameActive) withContext(Dispatchers.IO) { PythonBridge.reloadLive() }
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    accessError = true
                }
            }
            delay(5_000)
        }
    }
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Accesso Live", style = MaterialTheme.typography.titleMedium)
            Text(when (device.state) {
                "pending" -> "In attesa di approvazione dalla dashboard · Rif. ${device.hint}"
                "approved" -> "Questo dispositivo è abilitato · Rif. ${device.hint}"
                "revoked" -> "L’accesso di questo dispositivo è stato revocato."
                "busy" -> "Troppe richieste in attesa. Riprova tra poco."
                else -> "Richiedi l’accesso e approva il dispositivo dalla dashboard. Non servono codici."
            })
            if (accessError) Text("Servizio di associazione non raggiungibile. Riprova.")
            if (device.state !in setOf("pending", "approved")) {
                Button(modifier = Modifier.tvFocusableFrame(LocalPrippiDimensions.current.railWidth > 0.dp), enabled = !requesting, onClick = {
                    requesting = true
                    val replace = device.state == "revoked"
                    scope.launch {
                        try {
                            device = withContext(Dispatchers.IO) {
                                LiveDeviceAccess.request(context, replace)
                            }
                            accessError = false
                            if (device.state in setOf("pending", "approved")) {
                                withContext(Dispatchers.IO) { PythonBridge.reloadLive() }
                            }
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            accessError = true
                        } finally {
                            requesting = false
                        }
                    }
                }) { Text(if (requesting) "Invio richiesta…" else "Richiedi accesso") }
            }
            Button(modifier = Modifier.tvFocusableFrame(LocalPrippiDimensions.current.railWidth > 0.dp), onClick = {
                val input = android.widget.EditText(context).apply {
                    isSingleLine = true
                    inputType = android.text.InputType.TYPE_CLASS_TEXT or
                        android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                    importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
                    hint = "Codice di accesso"
                }
                val dialog = android.app.AlertDialog.Builder(context)
                    .setTitle("Associa accesso Live").setView(input)
                    .setNegativeButton("Annulla", null).setPositiveButton("Salva", null)
                    .create()
                dialog.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                dialog.setOnShowListener {
                    dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val parts = input.text.toString().trim().split(':')
                        val token = Regex("[A-Za-z0-9_-]{43}")
                        if (parts.size != 2 || parts.any { !token.matches(it) }) {
                            input.error = "Codice non valido"
                        } else if (runCatching {
                                java.io.File(context.filesDir, "live-catalog.token").writeText(parts[0])
                                java.io.File(context.filesDir, "live-play.token").writeText(parts[1])
                                android.util.AtomicFile(java.io.File(context.filesDir, "live-device.pending.token")).delete()
                                android.util.AtomicFile(java.io.File(context.filesDir, "live-device.token")).delete()
                            }.isSuccess) {
                            input.text.clear()
                            dialog.dismiss()
                            android.widget.Toast.makeText(context, "Accesso salvato. Ricarica la sezione Live.",
                                android.widget.Toast.LENGTH_LONG).show()
                        } else {
                            input.error = "Impossibile salvare l’accesso"
                        }
                    }
                }
                dialog.show()
            }) { Text("Usa un codice esistente") }
        }
    }
}

@Composable
private fun AppUpdatePanel(checkFocus: FocusRequester? = null) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Controllo GitHub Releases…") }
    var update by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var downloadProgress by remember { mutableStateOf<AppUpdateProgress?>(null) }

    fun check() {
        checking = true
        scope.launch {
            try {
                val result = AppUpdateManager.checkForUpdate()
                update = result.info
                status = result.message
            } catch (error: Exception) {
                status = "Controllo non riuscito: ${error.message ?: "errore di rete"}"
            } finally {
                checking = false
            }
        }
    }

    LaunchedEffect(Unit) { check() }
    Card(Modifier.fillMaxWidth().padding(16.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Aggiornamenti app", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(status)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    modifier = (checkFocus?.let { Modifier.focusRequester(it) } ?: Modifier)
                        .tvFocusableFrame(checkFocus != null),
                    enabled = !checking || checkFocus != null,
                    onClick = { if (!checking) check() },
                ) { Text(if (checking) "Controllo…" else "Controlla ora") }
                update?.let { info ->
                    Button(
                        modifier = Modifier.tvFocusableFrame(LocalPrippiDimensions.current.railWidth > 0.dp),
                        enabled = !checking,
                        onClick = {
                            checking = true
                            downloadProgress = null
                            status = "Download di PrippiStream ${info.version}…"
                            scope.launch {
                                try {
                                    val apk = AppUpdateManager.download(context, info) { progress ->
                                        withContext(Dispatchers.Main.immediate) {
                                            downloadProgress = progress
                                        }
                                    }
                                    val launched = AppUpdateManager.requestInstall(context, apk)
                                    status = if (launched) {
                                        "APK scaricato: completa l'installazione nella schermata Android."
                                    } else {
                                        "Consenti l'installazione da questa sorgente, poi premi di nuovo Aggiorna."
                                    }
                                } catch (error: Exception) {
                                    status = "Aggiornamento non riuscito: ${error.message ?: "errore"}"
                                } finally {
                                    checking = false
                                }
                            }
                        },
                    ) { Text("Aggiorna") }
                }
            }
            if (checking && update != null) {
                UpdateDownloadProgress(downloadProgress)
            }
            if (BuildConfig.DEBUG) {
                TextButton(
                    onClick = {
                        val candidates = listOf(
                            PlaybackRequest(
                                url = "http://127.0.0.1:9/missing.m3u8",
                                bootstrapUrl = "",
                                manifest = "hls",
                                audioLanguage = "it",
                                headersJson = "{}",
                                label = "Sorgente guasta",
                            ),
                            PlaybackRequest(
                                url = "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_ts/master.m3u8",
                                bootstrapUrl = "",
                                manifest = "hls",
                                audioLanguage = "en",
                                headersJson = "{}",
                                label = "HLS di verifica",
                                subtitleUrls = listOf(
                                    "https://storage.googleapis.com/exoplayer-test-media-1/webvtt/numeric-lines.vtt",
                                ),
                            ),
                        )
                        context.startActivity(Intent(context, PlayerActivity::class.java).apply {
                            putExtra("url", candidates.first().url)
                            putExtra("manifest", "hls")
                            putExtra("headers", "{}")
                            putExtra("playback_candidates_json", JSONArray().apply {
                                candidates.forEach { put(it.toJson()) }
                            }.toString())
                        })
                    },
                ) { Text("Diagnostica fallback player") }
            }
        }
    }
}

/**
 * Checks once per app opening and keeps the update prompt available until the
 * user installs the newer release. Dismissing it only postpones it for the
 * current opening; the next opening checks again.
 */
@Composable
private fun UpdateReminderDialog() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var update by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var installing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableStateOf<AppUpdateProgress?>(null) }
    var updateFocused by remember { mutableStateOf(false) }
    var laterFocused by remember { mutableStateOf(false) }
    val updateFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        try {
            val result = AppUpdateManager.checkForUpdate()
            update = result.info
        } catch (error: Exception) {
            errorMessage = error.message
        } finally {
        }
    }

    val info = update ?: return
    LaunchedEffect(info.version, installing) {
        if (!installing) {
            withFrameNanos { }
            runCatching { updateFocusRequester.requestFocus() }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!installing) update = null },
        title = { Text("Nuovo aggiornamento disponibile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("È disponibile PrippiStream ${info.version}.")
                Text("Aggiorna l'app per ricevere le ultime correzioni e migliorie.")
                if (installing) {
                    UpdateDownloadProgress(downloadProgress)
                }
                if (errorMessage != null) {
                    Text(
                        errorMessage!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !installing,
                modifier = Modifier
                    .focusRequester(updateFocusRequester)
                    .onFocusChanged { updateFocused = it.isFocused }
                    .border(
                        width = if (updateFocused) 3.dp else 1.dp,
                        color = if (updateFocused) Color.White else Color(0xFF62B5F5),
                        shape = RoundedCornerShape(10.dp),
                    ),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (updateFocused) Color(0xFFFFD54F) else Color(0xFF006CB7),
                    contentColor = if (updateFocused) Color.Black else Color.White,
                    disabledContainerColor = Color(0xFF384754),
                    disabledContentColor = Color(0xFFB9C5CE),
                ),
                onClick = {
                    installing = true
                    errorMessage = null
                    downloadProgress = null
                    scope.launch {
                        try {
                            val apk = AppUpdateManager.download(context, info) { progress ->
                                withContext(Dispatchers.Main.immediate) {
                                    downloadProgress = progress
                                }
                            }
                            AppUpdateManager.requestInstall(context, apk)
                        } catch (error: Exception) {
                            errorMessage = "Aggiornamento non riuscito: ${error.message ?: "errore"}"
                            installing = false
                        }
                    }
                },
            ) { Text(if (installing) "Download…" else "Aggiorna") }
        },
        dismissButton = {
            Button(
                enabled = !installing,
                modifier = Modifier
                    .onFocusChanged { laterFocused = it.isFocused }
                    .border(
                        width = if (laterFocused) 3.dp else 1.dp,
                        color = if (laterFocused) Color.White else Color(0xFF707B85),
                        shape = RoundedCornerShape(10.dp),
                    ),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (laterFocused) Color(0xFFFFD54F) else Color(0xFF343B43),
                    contentColor = if (laterFocused) Color.Black else Color.White,
                    disabledContainerColor = Color(0xFF252A2F),
                    disabledContentColor = Color(0xFF7D878F),
                ),
                onClick = { update = null },
            ) {
                Text("Più tardi")
            }
        },
    )
}

@Composable
private fun UpdateDownloadProgress(progress: AppUpdateProgress?) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val fraction = progress?.fraction
        if (fraction != null) {
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = Color(0xFFFFD54F),
                trackColor = Color(0xFF34414C),
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = Color(0xFFFFD54F),
                trackColor = Color(0xFF34414C),
            )
        }
        if (progress == null) {
            Text("Connessione al server…", style = MaterialTheme.typography.bodySmall)
        } else {
            val percent = fraction?.let { (it * 100f).toInt().coerceIn(0, 100) }
            val amount = if (progress.totalBytes > 0L) {
                "${formatBytes(progress.downloadedBytes)} / ${formatBytes(progress.totalBytes)}"
            } else {
                formatBytes(progress.downloadedBytes)
            }
            Text(
                listOfNotNull(percent?.let { "$it%" }, amount).joinToString(" · "),
                fontWeight = FontWeight.SemiBold,
            )
            val speed = progress.bytesPerSecond.takeIf { it > 0L }
                ?.let { "${formatBytes(it)}/s" }
            val remaining = progress.remainingSeconds
                ?.takeIf { it > 0L }
                ?.let { "${formatUpdateRemaining(it)} rimanenti" }
            val detail = listOfNotNull(speed, remaining).joinToString(" · ")
            Text(
                when {
                    fraction != null && fraction >= 1f -> "Download completato, verifica dell'APK…"
                    detail.isNotBlank() -> detail
                    else -> "Download in corso…"
                },
                color = Color(0xFFB9D9F2),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun formatUpdateRemaining(seconds: Long): String = when {
    seconds < 60L -> "${seconds}s"
    seconds < 3_600L -> "${seconds / 60L}min ${seconds % 60L}s"
    else -> "${seconds / 3_600L}h ${(seconds % 3_600L) / 60L}min"
}

@Composable
private fun SettingRow(
    setting: AppSetting,
    onChange: (AppSetting, Any) -> Unit,
    onAction: (AppSetting) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val internalDownloads = File(context.filesDir, "downloads").absolutePath
    val externalDownloads = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
        ?.let { File(it, "PrippiStream").absolutePath }
    val usesExternalDownloads = setting.id == "downloadpath" &&
        externalDownloads != null && setting.value == externalDownloads
    ListItem(
        headlineContent = { Text(setting.label) },
        supportingContent = {
            when (setting.type) {
                "folder" -> Text(
                    when {
                        setting.id != "downloadpath" -> setting.value.ifBlank { "Cartella privata dell'app" }
                        usesExternalDownloads -> "Memoria esterna dell'app"
                        else -> "Memoria interna dell'app"
                    },
                )
                "action" -> Text("Tocca per eseguire")
                "select", "list" -> Text(setting.value)
                "slider" -> Text("Valore: ${setting.value}")
                else -> if (setting.type != "bool" && setting.value.isNotBlank()) Text(setting.value)
            }
        },
        trailingContent = {
            when (setting.type) {
                "bool" -> Switch(
                    checked = setting.boolValue,
                    enabled = setting.enabled,
                    onCheckedChange = { onChange(setting, it) },
                )
                "select", "list" -> TextButton(
                    enabled = setting.enabled && setting.values.isNotEmpty(),
                    onClick = {
                        val index = setting.values.indexOf(setting.value).takeIf { it >= 0 } ?: -1
                        onChange(setting, setting.values[(index + 1) % setting.values.size])
                    },
                ) { Text("Cambia") }
                "slider" -> {
                    val current = setting.value.toIntOrNull() ?: setting.defaultValue.toIntOrNull() ?: 1
                    val min = setting.range.getOrNull(0) ?: 1
                    val step = setting.range.getOrNull(1) ?: 1
                    val max = setting.range.getOrNull(2) ?: current
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(enabled = current > min, onClick = { onChange(setting, current - step) }) {
                            Text("−")
                        }
                        Text(current.toString())
                        TextButton(enabled = current < max, onClick = { onChange(setting, current + step) }) {
                            Text("+")
                        }
                    }
                }
                "action" -> TextButton(
                    enabled = setting.enabled,
                    onClick = { onAction(setting) },
                ) { Text("Apri") }
                "folder" -> if (setting.id == "downloadpath") {
                    TextButton(
                        enabled = setting.enabled && externalDownloads != null,
                        onClick = {
                            onChange(
                                setting,
                                if (usesExternalDownloads) internalDownloads else externalDownloads!!,
                            )
                        },
                    ) { Text(if (usesExternalDownloads) "Usa interna" else "Usa esterna") }
                } else Unit
                else -> Unit
            }
        },
    )
}

@Composable
private fun SearchBar(
    query: String,
    onQuery: (String) -> Unit,
    onSearch: () -> Unit,
    requestInitialFocus: Boolean = false,
    television: Boolean = false,
    historyFocus: FocusRequester? = null,
) {
    val fieldFocus = remember { FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val submitSearch = {
        if (query.isNotBlank()) {
            keyboard?.hide()
            focusManager.clearFocus()
            onSearch()
        }
    }
    LaunchedEffect(requestInitialFocus) {
        if (requestInitialFocus) {
            delay(80)
            runCatching { fieldFocus.requestFocus() }
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            label = { Text("Cerca film, serie o anime") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = { submitSearch() },
            ),
            modifier = Modifier
                .weight(1f)
                .focusRequester(fieldFocus)
                .onPreviewKeyEvent { event ->
                    val key = event.nativeKeyEvent
                    if (television && key.keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN &&
                        key.action == android.view.KeyEvent.ACTION_DOWN
                    ) {
                        keyboard?.hide()
                        if (historyFocus != null) {
                            historyFocus.requestFocus()
                            true
                        } else focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
                    } else false
                },
            shape = if (television) RoundedCornerShape(14.dp) else OutlinedTextFieldDefaults.shape,
            colors = if (television) OutlinedTextFieldDefaults.colors(
                focusedBorderColor = TvFocusBorder,
                unfocusedBorderColor = Color(0xFF62788F),
                focusedContainerColor = Color(0xFF17314C),
                unfocusedContainerColor = Color(0xFF101B28),
                focusedLabelColor = TvFocusBorder,
                cursorColor = TvFocusBorder,
            ) else OutlinedTextFieldDefaults.colors(),
        )
        Spacer(Modifier.width(8.dp))
        Button(
            onClick = submitSearch,
            enabled = query.isNotBlank(),
            modifier = Modifier.tvFocusableFrame(television, RoundedCornerShape(22.dp)),
        ) {
            Icon(Icons.Default.Search, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text("Cerca")
        }
    }
}

@Composable
private fun SearchHistoryRow(
    values: List<String>,
    onSelect: (String) -> Unit,
    onClear: () -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(values, key = { it.lowercase(Locale.ROOT) }) { query ->
            FilterChip(
                selected = false,
                onClick = { onSelect(query) },
                label = { Text(query) },
            )
        }
        item {
            TextButton(onClick = onClear) { Text("Cancella cronologia") }
        }
    }
}

@Composable
private fun HomePaging(
    columnState: androidx.compose.foundation.lazy.LazyListState,
    rowCount: Int,
    canLoadMore: Boolean,
    onLoadMore: () -> Unit,
) {
    val loadMore by rememberUpdatedState(onLoadMore)
    LaunchedEffect(columnState, rowCount, canLoadMore) {
        if (!canLoadMore || rowCount == 0) return@LaunchedEffect
        snapshotFlow { columnState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collectLatest { last ->
                if (last >= 0 && last >= rowCount - 3) {
                    delay(200)
                    loadMore()
                }
            }
    }
}

@Composable
private fun HomePage(
    columnState: androidx.compose.foundation.lazy.LazyListState,
    rows: List<HomeRow>,
    loading: Boolean,
    onClick: (ContentItem) -> Unit,
    onRetry: () -> Unit,
    canLoadMore: Boolean,
    onLoadMore: () -> Unit,
    isTelevision: Boolean,
    focusedRowId: String,
    focusedItemKey: String,
    focusRecoveryNonce: Int,
    onItemFocused: (String, String) -> Unit,
) {
    if (rows.isEmpty() && loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    if (rows.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("La Home non ha ancora contenuti")
                TextButton(onClick = onRetry) { Text("Riprova") }
            }
        }
        return
    }
    HomePaging(columnState, rows.size, canLoadMore, onLoadMore)
    // Same Home entry policy for compact TV layouts.
    val targetRowIndex = rows.indexOfFirst { it.id == "continue_watching" && it.items.isNotEmpty() }
        .takeIf { it >= 0 } ?: rows.indexOfFirst { it.items.isNotEmpty() }.coerceAtLeast(0)
    val targetItemIndex = 0
    val rowIds = remember(rows) { rows.map { it.id } }
    val rowOwners = remember { mutableMapOf<String, Pair<FocusRequester, androidx.compose.foundation.lazy.LazyListState>>() }
    val owners = remember(rowIds) { rowIds.map { id ->
        rowOwners.getOrPut(id) {
            val saved = homeScrollPositions["home-mobile-row:$id"]
            FocusRequester() to androidx.compose.foundation.lazy.LazyListState(saved?.first ?: 0, saved?.second ?: 0)
        }
    } }
    val rowFirstFocus = remember(owners) { owners.map { it.first } }
    val rowStates = remember(owners) { owners.map { it.second } }
    DisposableEffect(rows.map { it.id }, rowStates) {
        onDispose { rows.forEachIndexed { index, row ->
            homeScrollPositions["home-mobile-row:" + row.id] = rowStates[index].firstVisibleItemIndex to rowStates[index].firstVisibleItemScrollOffset
        } }
    }
    val navigationScope = rememberCoroutineScope()
    var activeRow by remember { mutableIntStateOf(targetRowIndex) }
    val restoredCardFocus = remember { FocusRequester() }
    LaunchedEffect(
        isTelevision,
        rows.isNotEmpty(),
        focusRecoveryNonce,
    ) {
        if (isTelevision && rows.firstOrNull()?.items?.isNotEmpty() == true) {
            columnState.scrollToItem(targetRowIndex)
            delay(120)
            runCatching { restoredCardFocus.requestFocus() }
        }
    }
    LazyColumn(
        modifier = Modifier.onPreviewKeyEvent { event ->
            val key = event.nativeKeyEvent.keyCode
            if (!isTelevision || (key != android.view.KeyEvent.KEYCODE_DPAD_UP && key != android.view.KeyEvent.KEYCODE_DPAD_DOWN)) false
            else {
                val step = if (key == android.view.KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1
                var next = activeRow + step
                while (next in rows.indices && rows[next].items.isEmpty()) next += step
                if (next !in rows.indices) false else {
                    if (event.nativeKeyEvent.action == android.view.KeyEvent.ACTION_DOWN) navigationScope.launch {
                        columnState.scrollToItem(next)
                        rowStates[next].scrollToItem(0)
                        withFrameNanos { }
                        runCatching { rowFirstFocus[next].requestFocus() }
                    }
                    true
                }
            }
        },
        state = columnState,
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        itemsIndexed(rows, key = { _, row -> row.id }) { rowIndex, row ->
            Column {
                Text(
                    row.title.replaceFirstChar { it.uppercase() },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
                LazyRow(
                    state = rowStates[rowIndex],
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (row.items.isEmpty()) {
                        item(key = "${row.id}:empty") {
                            Card(Modifier.width(260.dp)) {
                                Row(
                                    Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(if (loading) "Caricamento…" else "Nessun contenuto disponibile")
                                    if (!loading) TextButton(onClick = onRetry) { Text("Riprova") }
                                }
                            }
                        }
                    } else {
                        itemsIndexed(
                            row.items,
                            key = { index, item -> "${row.id}:${item.stableKey}:$index" },
                        ) { itemIndex, item ->
                            PosterCard(
                                item = item,
                                isContinueWatching = row.id == "continue_watching",
                                onClick = { onClick(item) },
                                isTelevision = isTelevision,
                                onFocused = { activeRow = rowIndex; onItemFocused(row.id, item.stableKey) },
                                modifier = if (
                                    rowIndex == targetRowIndex &&
                                    itemIndex == targetItemIndex
                                ) {
                                    Modifier.focusRequester(restoredCardFocus).focusRequester(rowFirstFocus[rowIndex])
                                } else {
                                    if (itemIndex == 0) Modifier.focusRequester(rowFirstFocus[rowIndex]) else Modifier
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun artworkRequest(context: android.content.Context, model: Any?) =
    ImageRequest.Builder(context).data(model)
        .setHeader("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
        .apply {
            (model as? String)?.takeIf { it.startsWith("http") }?.let {
                val uri = Uri.parse(it)
                setHeader("Referer", "${uri.scheme}://${uri.host}/")
            }
        }

@Composable
private fun AppImage(
    model: Any?,
    fallbackModel: Any? = null,
    contentDescription: String?,
    contentScale: ContentScale,
    modifier: Modifier = Modifier,
) {
    var activeModel by remember(model, fallbackModel) { mutableStateOf(model) }
    val imageContext = androidx.compose.ui.platform.LocalContext.current
    val lowPowerImages = remember(imageContext) {
        val profile = (imageContext.applicationContext as? PrippiApplication)?.profile
            ?: DeviceProfile.detect(imageContext)
        profile.isLowPower || profile.isTelevision
    }
    val request = remember(activeModel, lowPowerImages, imageContext) {
        artworkRequest(imageContext, activeModel)
            .crossfade(!lowPowerImages && (android.os.Build.VERSION.SDK_INT < 26 ||
                android.animation.ValueAnimator.areAnimatorsEnabled())).build()
    }
    if (lowPowerImages) {
        // Avoid a nested composition for every visible card on TV.
        coil.compose.AsyncImage(
            model = request,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier,
            error = androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Default.Info),
            onError = {
                if (fallbackModel != null && fallbackModel != activeModel) activeModel = fallbackModel
            },
        )
        return
    }
    val placeholder: @Composable () -> Unit = {
        Box(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    SubcomposeAsyncImage(
        model = request,
        contentDescription = contentDescription,
        contentScale = contentScale,
        modifier = modifier,
        loading = { placeholder() },
        onError = {
            android.util.Log.w("PrippiImage", "Immagine non caricata: $activeModel")
            if (fallbackModel != null && fallbackModel != activeModel) activeModel = fallbackModel
        },
        error = { placeholder() },
    )
}

@Composable
private fun LivePage(
    rows: List<HomeRow>,
    loading: Boolean,
    onLive: (ContentItem) -> Unit,
    isTelevision: Boolean,
    focusedRowId: String,
    focusedItemKey: String,
    focusRecoveryNonce: Int,
    onItemFocused: (String, String) -> Unit,
) {
    if (rows.isEmpty()) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Text("Preparazione canali e guida TV…", modifier = Modifier.padding(16.dp))
        }
        return
    }
    val restoreRowId = remember(rows.isNotEmpty(), focusRecoveryNonce) { focusedRowId }
    val restoreItemKey = remember(rows.isNotEmpty(), focusRecoveryNonce) { focusedItemKey }
    val targetRowIndex = rows.indexOfFirst { it.id == restoreRowId }
        .takeIf { it >= 0 } ?: 0
    val targetRow = rows.getOrNull(targetRowIndex)
    val targetItemIndex = targetRow?.items?.indexOfFirst {
        it.stableKey == restoreItemKey
    }?.takeIf { it >= 0 } ?: 0
    val restoredCardFocus = remember { FocusRequester() }
    val columnState = rememberLazyListState()
    LaunchedEffect(
        isTelevision,
        rows.isNotEmpty(),
        focusRecoveryNonce,
    ) {
        if (isTelevision && targetRow?.items?.isNotEmpty() == true) {
            columnState.scrollToItem(targetRowIndex)
            delay(120)
            runCatching { restoredCardFocus.requestFocus() }
        }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = columnState,
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        if (!isTelevision) {
            // Se EVENTI o TV arrivano prima di SKY, restare in cima deve
            // mostrare anche le righe inserite sopra, senza spostare chi scorre.
            item(key = "live-top") { Spacer(Modifier.height(1.dp)) }
        }
        itemsIndexed(rows, key = { _, row -> row.id }) { rowIndex, row ->
            Column(
                Modifier.padding(bottom = if (rowIndex < rows.lastIndex) 16.dp else 0.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    row.title.replaceFirstChar { it.uppercase() },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                LazyRow(
                    state = rememberLazyListState(
                        initialFirstVisibleItemIndex = if (rowIndex == targetRowIndex) {
                            targetItemIndex
                        } else {
                            0
                        },
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(
                        row.items,
                        key = { index, item -> "${row.id}:${item.stableKey}:$index" },
                    ) { itemIndex, item ->
                        LiveCard(
                            item = item,
                            isTelevision = isTelevision,
                            modifier = if (
                                rowIndex == targetRowIndex &&
                                itemIndex == targetItemIndex
                            ) {
                                Modifier.focusRequester(restoredCardFocus)
                            } else {
                                Modifier
                            },
                            onFocused = { onItemFocused(row.id, item.stableKey) },
                            onClick = { onLive(item) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveCard(
    item: ContentItem,
    isTelevision: Boolean,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
) {
    val compactLandscape = LocalConfiguration.current.screenHeightDp < 540
    Card(
        modifier = modifier
            .width(
                when {
                    !isTelevision -> 132.dp
                    compactLandscape -> 110.dp
                    else -> 166.dp
                },
            )
            .tvFocusableFrame(isTelevision, onFocused = onFocused)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
    ) {
        Column {
            if (item.isEvent) EventArtwork(
                item, Modifier.fillMaxWidth().aspectRatio(2f / 3f),
            ) else AppImage(
                model = item.posterUrl,
                fallbackModel = item.backdropUrl.takeIf { it.isNotBlank() },
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                    .background(Color(0xFF0D0D0D))
                    .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)),
            )
            Text(
                item.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp),
            )
            Text(
                item.plot.ifBlank { "Diretta verificata" },
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(10.dp).height(52.dp),
            )
        }
    }
}

@Composable
private fun PosterCard(
    item: ContentItem,
    onClick: () -> Unit,
    isTelevision: Boolean = false,
    isContinueWatching: Boolean = false,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
) {
    val compactLandscape = LocalConfiguration.current.screenHeightDp < 540
    Card(
        modifier = modifier
            .width(
                when {
                    !isTelevision -> 148.dp
                    compactLandscape -> 100.dp
                    else -> 174.dp
                },
            )
            .tvFocusableFrame(isTelevision, onFocused = onFocused)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
    ) {
        Column {
            Box {
                AppImage(
                    model = item.posterUrl,
                    fallbackModel = item.backdropUrl.takeIf { it.isNotBlank() },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)),
                )
                PosterQualityBadge(item, Modifier.align(Alignment.BottomEnd), seriesCard = isContinueWatching)
                if (item.progressFraction > 0f) {
                    LinearProgressIndicator(
                        progress = { item.progressFraction },
                        modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter),
                    )
                }
            }
            Text(
                if (isContinueWatching) item.continueWatchingTitle else item.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 9.dp, end = 9.dp, top = 8.dp).height(40.dp),
            )
            val type = when {
                item.isEpisode -> "Episodio"
                item.isSeries -> "Serie"
                else -> "Film"
            }
            val metadata = if (isContinueWatching && item.continueWatchingSubtitle.isNotBlank()) {
                item.continueWatchingSubtitle
            } else {
                listOfNotNull(
                    type,
                    item.year.takeIf { it > 0 }?.toString(),
                    item.rating.takeIf { it > 0 }?.let { "★ ${String.format(Locale.US, "%.1f", it)}" },
                ).joinToString(" · ")
            }
            Text(
                metadata,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 9.dp, end = 9.dp, bottom = 9.dp),
            )
        }
    }
}

@Composable
private fun ResultList(items: List<ContentItem>, loading: Boolean, onClick: (ContentItem) -> Unit, positionKey: String) {
    if (items.isEmpty() && !loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Nessun contenuto trovato") }
        return
    }
    val controls = items.filter(::isBrowseControl)
    val media = items - controls.toSet()
    Column(Modifier.fillMaxSize()) {
        if (controls.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(
                    controls,
                    key = { index, item -> "control:${item.action}:${item.title}:$index" },
                ) { _, item ->
                    FilterChip(
                        selected = false,
                        onClick = { onClick(item) },
                        label = { Text(item.title) },
                        leadingIcon = {
                            Icon(
                                if (item.action == "_app_macro_more") {
                                    Icons.Default.Add
                                } else {
                                    Icons.Default.Sort
                                },
                                contentDescription = null,
                            )
                        },
                    )
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AdaptivePosterGrid(media, loading, onClick, items.firstOrNull { it.action == "_app_macro_more" }, "mobile:$positionKey")
        }
    }
}

private fun isBrowseControl(item: ContentItem): Boolean =
    item.channel == "_app_macro" || (
        item.posterUrl.isBlank() && item.backdropUrl.isBlank() &&
            item.action !in setOf("findvideos", "play", "episodios", "epmenu", "epMenu", "seasons", "get_seasons")
    )

@Composable
private fun SearchResults(
    items: List<ContentItem>,
    query: String,
    filter: String,
    loading: Boolean,
    onFilter: (String) -> Unit,
    onClick: (ContentItem) -> Unit,
) {
    val choices = listOf(
        "all" to "Tutti",
        "film" to "Film",
        "serie" to "Serie",
        "anime" to "Anime",
    )
    val shown = remember(filter, items) { if (filter == "all") items else items.filter { it.searchType == filter } }
    Column(Modifier.fillMaxSize()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(choices, key = { it.first }) { (value, label) ->
                FilterChip(
                    selected = filter == value,
                    onClick = { onFilter(value) },
                    label = { Text(label) },
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Risultati",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
            )
            Text(
                shown.size.toString(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 10.dp),
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AdaptivePosterGrid(shown, loading, onClick, positionKey = "search:$query:$filter")
        }
    }
}

@Composable
private fun AdaptivePosterGrid(
    items: List<ContentItem>,
    loading: Boolean,
    onClick: (ContentItem) -> Unit,
    more: ContentItem? = null,
    positionKey: String = "grid",
) {
    if (items.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (loading) CircularProgressIndicator() else Text("Nessun contenuto trovato")
        }
        return
    }
    val dimensions = LocalPrippiDimensions.current
    val tablet = LocalConfiguration.current.smallestScreenWidthDp >= 600
    val gridState = rememberGridPosition(positionKey)
    BrowseAutoPaging(gridState, more, items.size, loading, onClick)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = if (tablet) 172.dp else 142.dp),
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = dimensions.screenHorizontalPadding,
            end = dimensions.screenHorizontalPadding,
            top = 10.dp,
            bottom = 28.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(dimensions.cardSpacing),
        verticalArrangement = Arrangement.spacedBy(dimensions.cardSpacing),
    ) {
        gridItemsIndexed(
            items,
            key = { index, item -> "${item.stableKey}:${item.action}:$index" },
        ) { _, item ->
            AdaptivePosterGridCard(item) { onClick(item) }
        }
    }
}

@Composable
private fun BrowseAutoPaging(
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    more: ContentItem?,
    count: Int,
    loading: Boolean,
    onClick: (ContentItem) -> Unit,
) {
    val session = more?.toJson()?.optString("_app_browse_session").orEmpty()
    var lastRequested by remember(session) { mutableIntStateOf(-1) }
    LaunchedEffect(gridState, session, count, loading, more?.rawJson) {
        if (more == null || session.isBlank() || count == 0 || loading || lastRequested == count) return@LaunchedEffect
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }.collect { last ->
            if (last >= (count - 24).coerceAtLeast(0) && lastRequested != count) {
                lastRequested = count
                onClick(more)
            }
        }
    }
}

@Composable
private fun AdaptivePosterGridCard(
    item: ContentItem,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column {
            Box {
                AppImage(
                    model = item.posterUrl.ifBlank { item.backdropUrl },
                    fallbackModel = item.backdropUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)),
                )
                PosterQualityBadge(item, Modifier.align(Alignment.BottomEnd))
                if (item.progressFraction > 0f) {
                    LinearProgressIndicator(
                        progress = { item.progressFraction },
                        modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter),
                    )
                }
            }
            Text(
                item.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 9.dp)
                    .height(44.dp),
            )
            Text(
                posterMetadata(item),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
            )
        }
    }
}

private fun posterMetadata(item: ContentItem): String {
    val type = when {
        item.isEpisode -> "Episodio"
        item.isSeries -> "Serie"
        else -> "Film"
    }
    return listOfNotNull(
        type,
        item.year.takeIf { it > 0 }?.toString(),
        item.runtimeMinutes.takeIf { it > 0 }?.let(::formatRuntimeMinutes),
        item.rating.takeIf { it > 0 }
            ?.let { "★ ${String.format(Locale.US, "%.1f", it)}" },
    ).joinToString(" · ")
}

private fun formatRuntimeMinutes(minutes: Int): String {
    if (minutes <= 0) return ""
    val hours = minutes / 60
    val remaining = minutes % 60
    return when {
        hours <= 0 -> "$minutes min"
        remaining == 0 -> "${hours}h"
        else -> "${hours}h ${remaining}min"
    }
}

private fun ContentItem.hasEditorialCredits(): Boolean =
    director.isNotBlank() ||
        cast.isNotBlank() ||
        studio.isNotBlank() ||
        country.isNotBlank() ||
        premiered.isNotBlank()

@Composable
private fun EditorialCreditsPanel(
    item: ContentItem,
    modifier: Modifier,
    television: Boolean,
) {
    val rows = listOfNotNull(
        item.director.takeIf(String::isNotBlank)?.let { "Regia" to it },
        item.cast.takeIf(String::isNotBlank)?.let { "Cast" to it },
        item.studio.takeIf(String::isNotBlank)?.let { "Studio" to it },
        item.country.takeIf(String::isNotBlank)?.let { "Paese" to it },
        item.premiered.takeIf(String::isNotBlank)?.let { "Uscita" to it },
    )
    if (rows.isEmpty()) return
    Card(modifier = modifier, shape = RoundedCornerShape(14.dp)) {
        Column(
            Modifier.padding(if (television) 20.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (television) 10.dp else 7.dp),
        ) {
            Text(
                "Informazioni",
                style = if (television) {
                    MaterialTheme.typography.titleLarge
                } else {
                    MaterialTheme.typography.titleMedium
                },
                fontWeight = FontWeight.Bold,
            )
            rows.forEach { (label, value) ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        label,
                        modifier = Modifier.width(if (television) 96.dp else 64.dp),
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        value,
                        modifier = Modifier.weight(1f),
                        maxLines = if (label == "Cast") 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun ContentListItem(item: ContentItem, onClick: (ContentItem) -> Unit) {
    if (item.channel == "_app_macro" && item.action == "_app_macro_titles") {
        ListItem(
            headlineContent = { Text(item.title, style = MaterialTheme.typography.titleMedium) },
            trailingContent = { Text("Apri") },
            modifier = Modifier.clickable { onClick(item) },
        )
        return
    }
    if (item.action in setOf("_app_macro_more", "_app_macro_sort")) {
        ListItem(
            headlineContent = { Text(item.title, fontWeight = FontWeight.SemiBold) },
            leadingContent = {
                Icon(
                    if (item.action == "_app_macro_more") Icons.Default.Add else Icons.Default.Sort,
                    contentDescription = null,
                )
            },
            modifier = Modifier.clickable { onClick(item) },
        )
        return
    }
    ListItem(
        headlineContent = { Text(item.title) },
        supportingContent = {
            val metadata = listOfNotNull(
                when {
                    item.isEpisode -> "Episodio"
                    item.isSeries -> "Serie"
                    else -> "Film"
                },
                item.year.takeIf { it > 0 }?.toString(),
                item.rating.takeIf { it > 0 }?.let { "★ ${String.format(Locale.US, "%.1f", it)}" },
                item.genres.takeIf { it.isNotBlank() },
                if (item.isEpisode) "S${item.season} E${item.episode}" else null,
            ).joinToString(" · ")
            Text(metadata.ifBlank { "Apri dettaglio" }, maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
        leadingContent = {
            Box {
                AppImage(
                    model = item.posterUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(width = 52.dp, height = 76.dp).clip(RoundedCornerShape(6.dp)),
                )
                PosterQualityBadge(item, Modifier.align(Alignment.BottomEnd))
            }
        },
        trailingContent = { Icon(Icons.Default.Info, contentDescription = "Dettagli") },
        modifier = Modifier.clickable { onClick(item) },
    )
}

private fun continueWatchingActionLabel(
    item: ContentItem,
    progressItem: ContentItem?,
): String {
    if (progressItem == null) return "Riproduci"
    if (item.isSeries && !item.isEpisode &&
        progressItem.season > 0 && progressItem.episode > 0
    ) {
        return String.format(
            Locale.ROOT,
            "Continua S%02dE%02d",
            progressItem.season,
            progressItem.episode,
        )
    }
    return if (progressItem.progressMs > 0L) "Riprendi" else "Continua"
}

@Composable
private fun DetailPage(
    item: ContentItem,
    downloads: List<DownloadEntry>,
    progressItem: ContentItem?,
    overview: String,
    episodes: List<ContentItem>,
    selectedSeason: Int,
    loading: Boolean,
    onSeason: (Int) -> Unit,
    onPlay: (ContentItem, Boolean) -> Unit,
    onDownload: (ContentItem) -> Unit,
    onTrailer: (ContentItem) -> Unit,
    onRemoveProgress: (ContentItem) -> Unit,
    isTelevision: Boolean,
) {
    val seasons = remember(episodes) {
        episodes.map { it.season.takeIf { season -> season > 0 } ?: 1 }.distinct().sorted()
    }
    val visibleEpisodes = remember(episodes, selectedSeason) {
        episodes.filter { (it.season.takeIf { season -> season > 0 } ?: 1) == selectedSeason }
    }
    val offlineEpisodes = rememberOfflineEpisodes(visibleEpisodes, downloads)
    val offlineMovie = rememberOfflineMovie(item, downloads)
    val detailScroll = rememberPageScrollState("detail:" + item.continueWatchingKey)
    val hasEpisodePicker = item.isSeries || episodes.isNotEmpty()
    var plotExpanded by rememberSaveable(item.stableKey) { mutableStateOf(false) }
    val displayPlot = overview.ifBlank { item.plot }
    var plotOverflows by remember(item.stableKey, displayPlot) { mutableStateOf(false) }
    val importedYoutube = item.channel == "youtube_download"
    val primaryActionFocus = remember { FocusRequester() }
    LaunchedEffect(isTelevision, item.stableKey, hasEpisodePicker) {
        if (isTelevision) {
            delay(120)
            runCatching { primaryActionFocus.requestFocus() }
        }
    }
    LazyColumn(
        Modifier.fillMaxSize().focusGroup(),
        state = detailScroll,
        contentPadding = PaddingValues(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            BoxWithConstraints(Modifier.fillMaxWidth().background(Color(0xFF060A0F))) {
                val bannerHeight = minOf(maxWidth * (9f / 16f), 360.dp)
                AppImage(
                    model = item.backdropUrl.ifBlank { item.posterUrl },
                    fallbackModel = item.posterUrl.takeIf { it.isNotBlank() },
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().height(bannerHeight),
                )
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Box {
                    AppImage(
                        model = item.posterUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.width(108.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)),
                    )
                    PosterQualityBadge(item, Modifier.align(Alignment.BottomEnd))
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        item.episodeHeading,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    val facts = listOfNotNull(
                        item.episodeSeriesLabel.takeIf { it.isNotBlank() },
                        item.year.takeIf { it > 0 }?.toString(),
                        item.certification.takeIf { it.isNotBlank() },
                        item.runtimeMinutes.takeIf { it > 0 }?.let(::formatRuntimeMinutes),
                        item.country.takeIf { it.isNotBlank() },
                        item.genres.takeIf { it.isNotBlank() },
                        item.rating.takeIf { it > 0 }?.let { "★ ${String.format(Locale.US, "%.1f", it)}" },
                    ).joinToString(" · ")
                    if (facts.isNotBlank()) Text(facts, style = MaterialTheme.typography.bodyMedium)
                    if (!item.isLive) {
                        Button(
                            onClick = { onPlay(item, progressItem != null) },
                            modifier = if (isTelevision) {
                                Modifier.focusRequester(primaryActionFocus)
                            } else {
                                Modifier
                            },
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text(continueWatchingActionLabel(item, progressItem))
                        }
                        if (!importedYoutube && (!hasEpisodePicker || item.isEpisode)) {
                            TextButton(onClick = { if (offlineMovie) onPlay(item, true) else onDownload(item) }) {
                                val tint = if (offlineMovie) Color(0xFF81E3A0) else LocalContentColor.current
                                Icon(if (offlineMovie) Icons.Default.CheckCircle else Icons.Default.Download,
                                    contentDescription = null, tint = tint)
                                Text(if (offlineMovie) " Disponibile offline" else " Scarica", color = tint)
                            }
                        }
                    }
                    if (!importedYoutube) TextButton(
                        onClick = { onTrailer(item) },
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Text(" Trailer")
                    }
                    if (progressItem != null) {
                        TextButton(onClick = { onRemoveProgress(item) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null)
                            Text(" Rimuovi da Continua a guardare")
                        }
                    }
                }
            }
        }
        if (item.hasEditorialCredits()) {
            item {
                EditorialCreditsPanel(
                    item = item,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    television = false,
                )
            }
        }
        if (displayPlot.isNotBlank()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Column(
                        Modifier.padding(16.dp).animateContentSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                    Text("Trama", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            displayPlot,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = if (plotExpanded) Int.MAX_VALUE else 5,
                            overflow = TextOverflow.Ellipsis,
                            onTextLayout = { if (!plotExpanded) plotOverflows = it.hasVisualOverflow },
                        )
                        if (plotExpanded || plotOverflows) {
                            TextButton(onClick = { plotExpanded = !plotExpanded }) {
                                Text(if (plotExpanded) "Mostra meno" else "Leggi tutta la trama")
                            }
                        }
                    }
                }
            }
        }
        if (hasEpisodePicker) {
            item {
                Text(
                    "Episodi",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            if (seasons.size > 1) {
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(seasons) { season ->
                            FilterChip(
                                selected = season == selectedSeason,
                                onClick = { onSeason(season) },
                                label = { Text("Stagione $season") },
                            )
                        }
                    }
                }
            }
            if (visibleEpisodes.isEmpty() && loading) {
                item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            } else {
                itemsIndexed(
                    visibleEpisodes,
                    key = { index, episode -> "${episode.stableKey}:$index" },
                ) { index, episode ->
                    EpisodeRow(
                        item = episode,
                        downloaded = index in offlineEpisodes,
                        onPlay = { onPlay(episode, true) },
                        onDownload = { onDownload(episode) },
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                }
            }
        }
    }
}

@Composable
private fun EpisodeRow(item: ContentItem, downloaded: Boolean, onPlay: () -> Unit, onDownload: () -> Unit) {
    var expanded by rememberSaveable(item.stableKey) { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                if (downloaded) Text("✓ Disponibile offline", color = Color(0xFF62DFA2))
                if (item.progressFraction > 0f) {
                    LinearProgressIndicator(progress = { item.progressFraction }, modifier = Modifier.fillMaxWidth())
                    Text("Riprendi da ${formatDuration(item.progressMs)}")
                }
                if (item.plot.isNotBlank()) {
                    Text(
                        item.plot,
                        maxLines = if (expanded) Int.MAX_VALUE else 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.animateContentSize().clickable { expanded = !expanded },
                    )
                    if (item.plot.length > 150) {
                        TextButton(onClick = { expanded = !expanded }) {
                            Text(if (expanded) "Chiudi trama" else "Leggi trama")
                        }
                    }
                }
            }
        },
        leadingContent = {
            Box {
                AppImage(
                    model = item.backdropUrl.ifBlank { item.posterUrl },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(width = 112.dp, height = 64.dp).clip(RoundedCornerShape(6.dp)),
                )
                PosterQualityBadge(item, Modifier.align(Alignment.BottomEnd))
            }
        },
        trailingContent = {
            Row {
                IconButton(onClick = if (downloaded) onPlay else onDownload) {
                    Icon(
                        if (downloaded) Icons.Default.CheckCircle else Icons.Default.Download,
                        contentDescription = if (downloaded) "Disponibile offline: riproduci" else "Scarica",
                        tint = if (downloaded) Color(0xFF62DFA2) else LocalContentColor.current,
                    )
                }
                IconButton(onClick = onPlay) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Riproduci")
                }
            }
        },
        modifier = Modifier.clickable(onClick = onPlay),
    )
}

@Composable
private fun ErrorState(message: String, retry: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
        IconButton(onClick = retry) { Icon(Icons.Default.Refresh, contentDescription = "Riprova") }
    }
}

private fun formatDuration(milliseconds: Long): String {
    val totalSeconds = milliseconds.coerceAtLeast(0) / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds)
    else "%d:%02d".format(minutes, seconds)
}
