package com.prippi.stream

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class AppPage { HOME, SEARCH, CHANNELS, LIVE, DOWNLOADS, BROWSE, SETTINGS, DETAIL }

data class AppUiState(
    val page: AppPage = AppPage.HOME,
    val returnPage: AppPage = AppPage.HOME,
    val resultsQuery: String = "",
    val searchOrigin: AppPage = AppPage.HOME,
    val homeRows: List<HomeRow> = emptyList(),
    val homeCanLoadMore: Boolean = false,
    val homeUpdating: Boolean = false,
    val liveRows: List<HomeRow> = emptyList(),
    val results: List<ContentItem> = emptyList(),
    val channels: List<ChannelInfo> = emptyList(),
    val browseMacros: List<ContentItem> = emptyList(),
    val browseItems: List<ContentItem> = emptyList(),
    val browseSelectedFilterKey: String = "",
    val browseStack: List<BrowseLevel> = emptyList(),
    val browseRootPage: AppPage = AppPage.CHANNELS,
    val settings: List<SettingCategory> = emptyList(),
    val settingsChannel: String = "",
    val downloads: List<DownloadEntry> = emptyList(),
    val downloadsLoading: Boolean = false,
    val liveReloading: Boolean = false,
    val profileName: String = "",
    val profileStatus: String = "Solo questo dispositivo",
    val profileBusy: Boolean = false,
    val profileOnboarding: Boolean = false,
    val profileError: String? = null,
    val selectedItem: ContentItem? = null,
    val selectedProgressItem: ContentItem? = null,
    val detailOverview: String = "",
    val episodes: List<ContentItem> = emptyList(),
    val selectedSeason: Int = 0,
    val pageTitle: String = "PrippiStream",
    val returnTitle: String = "PrippiStream",
    val query: String = "",
    val searchChannel: String = "__global__",
    val searchFilter: String = "all",
    val searchHistory: List<String> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

class MainViewModel(
    private val repository: ContentRepository,
    private val progressStore: WatchProgressStore,
    private val homeSnapshotStore: HomeSnapshotStore,
    initialHomeRows: List<HomeRow> = emptyList(),
    private val lowPowerDevice: Boolean = false,
) : ViewModel() {
    private val trailerPreviewMutex = Mutex()
    var state by mutableStateOf(
        AppUiState(
            homeRows = withContinueWatching(initialHomeRows),
            profileName = progressStore.profileName,
            profileOnboarding = !progressStore.profileOnboardingDone,
            loading = initialHomeRows.isEmpty(),
        ),
    )
        private set
    private var homeRefreshJob: Job? = null
    private var liveRefreshJob: Job? = null
    private val liveWake = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private var liveFocusUnlockJob: Job? = null
    private var foregroundTaskJob: Job? = null
    private var foregroundTaskGeneration = 0L
    private var uiPaused = false
    private var liveFocusLocked = false
    private var pendingLiveRows: List<HomeRow>? = null
    private var engineReady = false
    private val engineReadySignal = CompletableDeferred<Unit>()
    private var profileLoop: Job? = null
    private var downloadRefreshJob: Job? = null
    private var activeDetailKey = ""
    private data class DetailSnapshot(val item: ContentItem, val episodes: List<ContentItem>,
        val overview: String, var season: Int, val loadedAt: Long)
    private val detailSnapshots = object : LinkedHashMap<String, DetailSnapshot>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, DetailSnapshot>?) =
            size > (if (lowPowerDevice) 6 else 12)
    }
    private fun detailKey(item: ContentItem) = listOf(
        item.stableKey, item.toJson().optString("url"), item.title,
        item.posterUrl, item.backdropUrl, item.plot,
    ).joinToString("|")

    private fun startProfileLoop() {
        if (profileLoop?.isActive == true) return
        profileLoop = viewModelScope.launch {
            while (true) {
                if (progressStore.profileName.isNotBlank() && !state.profileBusy) syncProfile()
                delay(20_000)
            }
        }
    }

    private suspend fun syncProfile() {
        val profile = progressStore.profileName
        if (profile.isBlank() || state.profileBusy) return
        state = state.copy(profileBusy = true)
        try {
            val before = progressStore.profileSnapshot()
            val response = withContext(Dispatchers.IO) { PythonBridge.profileExchange(profile, before) }
            if (progressStore.profileName == profile) {
                val applied = progressStore.applyProfileResponse(response, before)
                if (applied) refreshContinueWatching()
                state = state.copy(profileStatus = if (applied) response.optString("status", "Sincronizzato")
                    else "Progressi cambiati durante il controllo · nuovo tentativo automatico")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            state = state.copy(profileStatus = "Offline o servizio non disponibile · modifiche conservate sul dispositivo")
        } finally { state = state.copy(profileBusy = false) }
    }

    fun syncProfileOnResume() {
        if (engineReady) viewModelScope.launch { syncProfile() }
    }

    fun changeProfile(name: String, mode: String = "auto") {
        if (state.profileBusy) return
        if (ProfilePlaybackGuard.players.get() > 0) {
            state = state.copy(profileError = "Interrompi la riproduzione o chiudi il PiP prima di cambiare profilo")
            return
        }
        viewModelScope.launch {
            state = state.copy(profileBusy = true, profileError = null)
            try {
                if (name.isBlank()) {
                    progressStore.activateProfile("")
                    state = state.copy(profileName = "", profileStatus = "Solo questo dispositivo")
                } else {
                    engineReadySignal.await()
                    val target = progressStore.forProfile(name)
                    val expected = target.profileSnapshot()
                    val seed = if (mode == "join" && progressStore.profileName.isNotBlank() &&
                        progressStore.profileName != target.profileName) expected else progressStore.profileSnapshot()
                    val response = withContext(Dispatchers.IO) { PythonBridge.profileExchange(name, expected, true, seed, mode) }
                    check(response.optBoolean("complete")) { "Sincronizzazione già in corso: riprova tra qualche secondo" }
                    check(ProfilePlaybackGuard.players.get() == 0) { "Interrompi la riproduzione prima di cambiare profilo" }
                    check(target.applyProfileResponse(response, expected)) { "I progressi sono cambiati: riprova" }
                    progressStore.activateProfile(response.getString("profile"))
                    state = state.copy(profileName = progressStore.profileName, profileStatus = "Sincronizzato")
                }
                progressStore.finishProfileOnboarding()
                state = state.copy(profileOnboarding = false, profileError = null)
                refreshContinueWatching()
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (error: Exception) {
                state = state.copy(profileError = "Profilo non collegato: ${error.message}")
            } finally { state = state.copy(profileBusy = false) }
        }
    }

    private fun sameStructure(a: List<HomeRow>, b: List<HomeRow>): Boolean =
        a.size == b.size && a.indices.all { i ->
            val row = a[i]
            val old = b[i]
            row === old || (row.id == old.id && row.items.size == old.items.size &&
                row.items.indices.all { row.items[it].stableKey == old.items[it].stableKey })
        }

    fun onEngineReady() {
        if (engineReady) return
        val pendingUserAction = foregroundTaskJob?.isActive == true
        engineReady = true
        engineReadySignal.complete(Unit)
        startProfileLoop()
        preloadLiveAtStartup()
        viewModelScope.launch {
            // Il registry/redirect SC va validato prima del primo caricamento
            // remoto della Home: cosi' anche i CW ricostruiti dal motore usano
            // subito il dominio corrente. Il timeout breve conserva lo
            // snapshot gia' visibile se la rete e' lenta o irraggiungibile.
            val refresh = withTimeoutOrNull(if (lowPowerDevice) 10_000 else 7_000) {
                runCatching {
                    withContext(Dispatchers.IO) { repository.refreshScDomain() }
                }
            }
            refresh?.onFailure {
                android.util.Log.e("Prippi", "Aggiornamento dominio SC", it)
            }?.getOrNull()?.optString("host")?.takeIf { it.isNotBlank() }?.let { host ->
                // I CW Android sono locali e contengono ancora l'URL completo
                // salvato durante la visione: riallineali prima di renderizzare
                // la riga, mantenendo invariati chiave, posizione e durata.
                runCatching { progressStore.rewriteDomain("streamingcommunity", host) }
                    .onFailure { android.util.Log.e("Prippi", "Aggiornamento URL CW", it) }
            } ?: AppDiagnostics.event("sc_domain_refresh_timeout")
            if (!pendingUserAction && foregroundTaskJob?.isActive != true && state.page == AppPage.HOME) loadHome()
        }
    }

    private fun preloadLiveAtStartup() {
        if (liveRefreshJob?.isActive == true) return
        liveRefreshJob = viewModelScope.launch {
            engineReadySignal.await()
            val fastUntil = android.os.SystemClock.elapsedRealtime() + 18_000L
            // Il catalogo e la guida si aggiornano anche a Home aperta.
            while (true) {
                while (uiPaused || state.page !in setOf(AppPage.HOME, AppPage.LIVE)) {
                    // Metadata, ricerca, browse e player sono azioni esplicite:
                    // sui dispositivi lenti hanno sempre precedenza sui probe Live.
                    withTimeoutOrNull(1_000) { liveWake.receive() }
                }
                val previous = state.liveRows
                val (rows, structureChanged) = runCatching {
                    withContext(Dispatchers.IO) {
                        val next = reuseRows(previous, repository.liveRows())
                        next to !sameStructure(next, previous)
                    }
                }.getOrDefault(emptyList<HomeRow>() to false)
                if (previous !== state.liveRows || state.liveReloading) {
                    delay(300)
                    continue
                }
                if (rows.isNotEmpty()) {
                    val focusedLiveVisible = state.page == AppPage.LIVE && liveFocusLocked
                    val contentChanged = rows !== previous
                    // Mentre il D-pad si muove non sostituiamo la struttura della
                    // lista (è ciò che può staccare il nodo focalizzato). Un update
                    // solo EPG/logo, con le stesse chiavi, è invece sicuro e deve
                    // arrivare subito: altrimenti la guida scaricata resta invisibile.
                    if (contentChanged && (uiPaused ||
                            (structureChanged && (focusedLiveVisible || state.liveReloading)))) {
                        pendingLiveRows = rows
                    } else if (contentChanged) {
                        state = state.copy(liveRows = rows)
                        pendingLiveRows = null
                        AppDiagnostics.event(
                            "live_rows rows=${rows.size} items=${rows.sumOf { it.items.size }}",
                        )
                    } else pendingLiveRows = null
                }
                val complete = rows.map { it.id }.containsAll(
                        listOf("live_sky", "live_sport", "live_tv"),
                    )
                val refreshDelay = when {
                    rows.isEmpty() && android.os.SystemClock.elapsedRealtime() < fastUntil -> 850L
                    !complete && android.os.SystemClock.elapsedRealtime() < fastUntil -> 1_800L
                    android.os.SystemClock.elapsedRealtime() < fastUntil -> 3_000L
                    state.page == AppPage.HOME && complete -> 45_000L
                    complete -> 15_000L
                    else -> 5_000L
                }
                withTimeoutOrNull(refreshDelay) { liveWake.receive() }
            }
        }
    }

    fun setQuery(value: String) { state = state.copy(query = value) }

    fun reloadLive() {
        if (state.liveReloading) return
        state = state.copy(liveReloading = true, error = null)
        liveFocusLocked = false
        pendingLiveRows = null
        viewModelScope.launch {
            try {
                engineReadySignal.await()
                withContext(Dispatchers.IO) { PythonBridge.reloadLive() }
                // Non teniamo il pannello bloccato in attesa dei probe nativi.
                // Il ciclo in background pubblicherà le righe arrivate dopo.
                delay(850)
                val rows = withContext(Dispatchers.IO) { repository.liveRows() }
                if (rows.isNotEmpty()) {
                    state = state.copy(liveRows = rows)
                    pendingLiveRows = null
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                state = state.copy(error = error.message ?: "Aggiornamento Live non riuscito")
            } finally {
                state = state.copy(liveReloading = false)
            }
        }
    }

    /**
     * Explicit user navigation to the root Home page.
     *
     * [loadHome] intentionally preserves the current page: it is also used by
     * background refreshes, which must never throw the user out of Browse,
     * Live, or a detail page. Using it directly from a Home button therefore
     * refreshed the data but left a TV user stuck on the current screen.
     */
    fun showHome() {
        homeRefreshJob?.cancel()
        state = state.copy(
            page = AppPage.HOME,
            returnPage = AppPage.HOME,
            browseItems = emptyList(),
            browseStack = emptyList(),
            results = emptyList(),
            selectedItem = null,
            detailOverview = "",
            episodes = emptyList(),
            searchChannel = "__global__",
            searchFilter = "all",
            pageTitle = "PrippiStream",
            returnTitle = "PrippiStream",
            error = null,
        )
        loadHome()
    }

    fun loadHome() = loadHome("open")
    fun refreshHome() = loadHome("force")

    private fun loadHome(action: String) = runTask {
        state = state.copy(homeCanLoadMore = false, homeUpdating = true)
        val (rows, history) = withContext(Dispatchers.IO) {
            val freshRows = repository.loadHome(action)
            freshRows to repository.searchHistory()
        }
        val updated = mergedHomeRows(state.homeRows, rows)
        // Il caricamento iniziale può terminare dopo che l'utente ha già
        // aperto Live (o un'altra schermata). In quel caso aggiorniamo solo
        // i dati Home: non dobbiamo riportare la pagina a HOME né cancellare
        // il contesto della schermata attualmente visibile.
        val keepCurrentPage = state.page != AppPage.HOME
        state = if (keepCurrentPage) {
            state.copy(
                homeRows = updated,
                searchHistory = history,
            )
        } else {
            state.copy(
                page = AppPage.HOME,
                returnPage = AppPage.HOME,
                homeRows = updated,
                results = emptyList(),
                selectedItem = null,
                detailOverview = "",
                episodes = emptyList(),
                searchChannel = "__global__",
                searchFilter = "all",
                searchHistory = history,
                pageTitle = "PrippiStream",
                returnTitle = "PrippiStream",
            )
        }
        AppDiagnostics.event(
            "home_loaded rows=${rows.size} items=${rows.sumOf { it.items.size }} preserved_page=$keepCurrentPage current_page=${state.page}",
        )
        if (!keepCurrentPage) scheduleProgressiveHomeRefresh()
    }

    private suspend fun mergedHomeRows(previous: List<HomeRow>, fresh: List<HomeRow>): List<HomeRow> = withContext(Dispatchers.IO) {
        val key: (HomeRow) -> String = { it.title.trim().lowercase(java.util.Locale.ROOT) }
        val byTitle = fresh.associateBy(key).toMutableMap()
        val merged = previous.filterNot { it.id == CONTINUE_ROW_ID }.map { old ->
            byTitle.remove(key(old)) ?: old
        } + byTitle.values
        reuseRows(previous, withContinueWatching(merged))
    }

    fun loadMoreHome() {
        if (!state.homeCanLoadMore || state.page != AppPage.HOME || uiPaused) return
        state = state.copy(homeCanLoadMore = false)
        scheduleProgressiveHomeRefresh(requestMore = true)
    }

    private fun scheduleProgressiveHomeRefresh(requestMore: Boolean = false) {
        homeRefreshJob?.cancel()
        homeRefreshJob = viewModelScope.launch {
            var revision = -1
            if (requestMore) {
                try {
                    withContext(Dispatchers.IO) { repository.requestMoreHome() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (exc: Exception) {
                    AppDiagnostics.event("home_page_error=${exc.javaClass.simpleName}")
                    return@launch
                }
            }
            repeat(72) {
                if (uiPaused || state.page != AppPage.HOME) return@launch
                try {
                    val (fresh, status) = withContext(Dispatchers.IO) {
                        val status = repository.homeProgressState()
                        val changed = status.optInt("revision") != revision
                        (if (changed) repository.loadHome() else emptyList()) to status
                    }
                    revision = status.optInt("revision")
                    if (fresh.isNotEmpty()) {
                        val previous = state.homeRows
                        val rows = mergedHomeRows(previous, fresh)
                        state = state.copy(homeRows = if (state.homeRows === previous) rows else
                            withContinueWatching(rows.filterNot { it.id == CONTINUE_ROW_ID }))
                        if (status.optBoolean("complete")) {
                            withContext(Dispatchers.IO) { homeSnapshotStore.save(rows) }
                        }
                    }
                    if (status.optBoolean("complete")) {
                        state = state.copy(homeCanLoadMore = status.optBoolean("more"), homeUpdating = false)
                        if (!status.optBoolean("anime_loading")) return@launch
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (exc: Exception) {
                    AppDiagnostics.event("home_progressive_error=${exc.javaClass.simpleName}")
                }
                delay(if (lowPowerDevice) 2_500 else 1_250)
            }
            state = state.copy(homeUpdating = false)
        }
    }

    fun refreshContinueWatching() {
        val baseRows = state.homeRows.filterNot { it.id == CONTINUE_ROW_ID }
        state = state.copy(homeRows = withContinueWatching(baseRows))
        state.selectedItem?.let { selected ->
            val saved = progressStore.find(selected.continueWatchingKey)
            val current = saved?.contentItem()
            val played = PlaybackDetailSession.item?.takeIf {
                it.continueWatchingKey == selected.continueWatchingKey
            }
            state = state.copy(
                selectedItem = played ?: (if (selected.isEpisode) current ?: selected else selected).withProgress(
                    saved?.positionMs ?: 0, saved?.durationMs ?: 0),
                selectedProgressItem = saved?.contentItem(),
                selectedSeason = (played ?: current)?.season?.takeIf { it > 0 } ?: state.selectedSeason,
                episodes = applyStoredProgress(state.episodes),
            )
        }
    }

    fun search() {
        val query = state.query.trim()
        if (query.isEmpty()) return
        runTask {
            val channel = state.searchChannel
            val (items, history) = withContext(Dispatchers.IO) {
                repository.search(query, channel) to repository.saveSearch(query)
            }
            val sourcePage = if (state.page == AppPage.SEARCH) state.searchOrigin else AppPage.HOME
            state = state.copy(
                page = AppPage.SEARCH,
                returnPage = sourcePage,
                results = applyStoredProgress(items),
                resultsQuery = query,
                searchOrigin = sourcePage,
                searchFilter = "all",
                searchHistory = history,
                selectedItem = null,
                pageTitle = "Risultati per “$query”",
                returnTitle = if (sourcePage == AppPage.HOME) "PrippiStream" else state.returnTitle,
            )
        }
    }

    fun selectSearchFilter(value: String) {
        state = state.copy(searchFilter = value)
    }

    fun searchFromHistory(query: String) {
        state = state.copy(query = query)
        search()
    }

    fun clearSearchHistory() = runTask {
        withContext(Dispatchers.IO) { repository.clearSearchHistory() }
        state = state.copy(searchHistory = emptyList())
    }

    fun showChannels() = runTask {
        val macros = withContext(Dispatchers.IO) { repository.browseMacros() }
        state = state.copy(
            page = AppPage.CHANNELS,
            channels = emptyList(),
            browseMacros = macros,
            browseItems = emptyList(),
            browseSelectedFilterKey = "",
            browseStack = emptyList(),
            selectedItem = null,
            pageTitle = "Canali",
        )
    }

    /** Superficie Sfoglia TV: apre subito Film/Tutti con poster e conserva i
     * macro e i generi come filtri, senza mostrare livelli intermedi vuoti. */
    fun showBrowseCatalog() {
        state = state.copy(
            page = AppPage.BROWSE,
            browseRootPage = AppPage.CHANNELS,
            browseItems = emptyList(),
            browseSelectedFilterKey = "",
            browseStack = emptyList(),
            selectedItem = null,
            pageTitle = "Sfoglia",
            error = null,
        )
        runTask {
            val macros = withContext(Dispatchers.IO) { repository.browseMacros() }
            val initialMacro = macros.firstOrNull()
            val genres = if (initialMacro == null) emptyList() else {
                withContext(Dispatchers.IO) { repository.browse(initialMacro) }
            }
            val initialGenre = genres.firstOrNull()
            val catalog = if (initialGenre == null) emptyList() else {
                withContext(Dispatchers.IO) { repository.browse(initialGenre) }
            }
            state = state.copy(
                page = AppPage.BROWSE,
                browseMacros = macros,
                browseItems = genres + catalog,
                browseSelectedFilterKey = initialGenre?.stableKey.orEmpty(),
                browseStack = emptyList(),
                browseRootPage = AppPage.CHANNELS,
                pageTitle = initialMacro?.title ?: "Sfoglia",
            )
        }
    }

    fun showLive() {
        // Cambio pagina immediato: qui non si caricano ne' si sondano i canali.
        liveFocusLocked = false
        state = state.copy(
            page = AppPage.LIVE,
            browseItems = emptyList(),
            browseSelectedFilterKey = "",
            browseStack = emptyList(),
            selectedItem = null,
            pageTitle = "Live TV",
            error = null,
        )
        preloadLiveAtStartup()
        liveWake.trySend(Unit)
    }

    fun setUiPaused(paused: Boolean) {
        uiPaused = paused
        AppDiagnostics.event("ui_paused=$paused page=${state.page}")
        if (paused) {
            homeRefreshJob?.cancel()
        } else {
            if (state.page == AppPage.HOME) scheduleProgressiveHomeRefresh()
            if (!liveFocusLocked) applyPendingLiveRows()
            if (state.page == AppPage.LIVE) liveWake.trySend(Unit)
        }
    }

    fun lockLiveFocus() {
        liveFocusLocked = true
        liveFocusUnlockJob?.cancel()
        liveFocusUnlockJob = viewModelScope.launch {
            // Applica le righe arrivate in background solo quando il telecomando
            // è fermo: il nodo focalizzato non viene sostituito durante il traversal.
            delay(800)
            liveFocusLocked = false
            applyPendingLiveRows()
        }
    }

    private fun applyPendingLiveRows() {
        val rows = pendingLiveRows ?: return
        if (uiPaused || liveFocusLocked) return
        pendingLiveRows = null
        state = state.copy(liveRows = rows)
        AppDiagnostics.event(
            "live_rows_deferred rows=${rows.size} items=${rows.sumOf { it.items.size }}",
        )
    }

    fun showDownloads() {
        // Questa pagina è una vista: il ripristino appartiene esclusivamente al
        // lifecycle del servizio e non deve mai mutare o riaccodare la coda.
        foregroundTaskJob?.cancel()
        foregroundTaskGeneration++
        val snapshot = DownloadLibrary.peek()
        state = state.copy(
            page = AppPage.DOWNLOADS,
            downloads = snapshot ?: state.downloads,
            downloadsLoading = snapshot == null && state.downloads.isEmpty(),
            selectedItem = null,
            pageTitle = "I miei download",
            loading = false,
            error = null,
        )
        refreshDownloads()
    }

    fun refreshDownloads() {
        if (state.page !in setOf(AppPage.DOWNLOADS, AppPage.DETAIL)) return
        if (downloadRefreshJob?.isActive == true) return
        downloadRefreshJob = viewModelScope.launch {
            try {
                if (state.page == AppPage.DOWNLOADS && state.downloads.isEmpty() && DownloadLibrary.peek() == null) {
                    val local = withContext(Dispatchers.IO) { DownloadLibrary.startupEntries() }
                    if (!local.isNullOrEmpty() && state.page == AppPage.DOWNLOADS) {
                        state = state.copy(downloads = local, downloadsLoading = false)
                        AppDiagnostics.event("downloads_local_first_paint items=${local.size}")
                    }
                }
                engineReadySignal.await()
                val downloads = withContext(Dispatchers.IO) { repository.downloads() }
                if (state.page in setOf(AppPage.DOWNLOADS, AppPage.DETAIL)) state = state.copy(downloads = downloads)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.e("Prippi", "aggiornamento download", error)
            } finally {
                state = state.copy(downloadsLoading = false)
            }
        }
    }

    fun prepareDownload(
        item: ContentItem,
        onReady: (ContentItem, PlaybackRequest) -> Unit,
    ) = runTask {
        if (item.isLive) error("Le dirette non possono essere scaricate")
        val playback = withContext(Dispatchers.IO) {
            ExperimentalTorrentAccess.prefetch(listOf(item))
            val standard = runCatching { repository.playback(item) }.getOrNull()
            awaitScAlternatives(item)
            standard
        }
            ?: OfflineVodPolicy.alternatives(item).firstOrNull()?.sources?.firstOrNull()
            ?: error("Nessuna sorgente disponibile per il download")
        if (playback.drmType.isNotBlank()) error("Questo contenuto protetto non è disponibile per il download offline")
        val queue = EpisodeFlowPolicy.ordered(state.episodes.filter{it.continueWatchingKey==item.continueWatchingKey})
        val payload = item.toJson()
        if (item.isEpisode && EpisodeFlowPolicy.indexOf(queue, item) >= 0 &&
            queue.all { it.toJson().optBoolean("_app_episode_queue_complete", true) }) {
            payload.put("_app_episode_queue", org.json.JSONArray().apply {
                queue.forEach { put(it.toJson().apply { remove("_app_episode_queue") }) }
            })
        }
        onReady(item.copy(rawJson = payload.toString()), playback)
    }

    fun enqueueOfflineVod(item:ContentItem,request:PlaybackRequest,onQueued:()->Unit) = runTask {
        withContext(Dispatchers.IO){repository.enqueueOfflineVod(item,request)}
        onQueued()
        refreshDownloads()
    }

    fun openTrailer(item: ContentItem, onReady: (List<String>) -> Unit) = runTask {
        val urls = withContext(Dispatchers.IO) { repository.trailerUrls(item) }
        if (urls.isEmpty()) error("Trailer non disponibile per questo contenuto")
        onReady(urls)
    }

    /**
     * Best-effort TV preview: unlike the explicit Trailer action it must not
     * toggle global loading/error state or disturb focus when no trailer exists.
     */
    suspend fun prefetchTrailer(item: ContentItem): List<String> =
        trailerPreviewMutex.withLock {
            try {
                withContext(Dispatchers.IO) { repository.trailerUrls(item) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.d(
                    "PrippiTrailer",
                    "Preview non disponibile: ${error.message}",
                )
                emptyList()
            }
        }

    fun pauseDownload(entry: DownloadEntry) = runTask {
        withContext(Dispatchers.IO) { repository.pauseDownload(entry.key) }
        state = state.copy(downloads = withContext(Dispatchers.IO) { repository.downloads() })
    }

    fun resumeDownload(entry: DownloadEntry) = runTask {
        withContext(Dispatchers.IO) { repository.resumeDownload(entry.key) }
        state = state.copy(downloads = withContext(Dispatchers.IO) { repository.downloads() })
    }

    fun removeDownload(entry: DownloadEntry) = runTask {
        val youtube = withContext(Dispatchers.IO) {
            val content = if (entry.key.startsWith("dlyt_")) repository.downloadContent(entry) else null
            repository.removeDownload(entry.key)
            content
        }
        if (entry.key.startsWith("dlyt_")) {
            progressStore.offlineStore.remove(entry.key)
            youtube?.let(::removeProgress)
        }
        state = state.copy(downloads = withContext(Dispatchers.IO) { repository.downloads() })
    }

    suspend fun inspectYoutube(link: String): YoutubeDownloadOptions {
        engineReadySignal.await()
        return withContext(Dispatchers.IO) { PythonBridge.inspectYoutube(link) }
    }

    fun enqueueYoutube(options: YoutubeDownloadOptions, height: Int, onQueued: () -> Unit) = runTask {
        withContext(Dispatchers.IO) {
            PythonBridge.enqueueYoutube(options, height)
            DownloadLibrary.invalidate()
        }
        onQueued()
        refreshDownloads()
    }

    fun playDownload(entry: DownloadEntry, onPlayback: (ContentItem, List<PlaybackRequest>, Long) -> Unit) = runTask {
        val library = withContext(Dispatchers.IO) { repository.downloads() }
        launchOffline(entry, library, onPlayback)
    }

    private suspend fun launchOffline(
        entry: DownloadEntry,
        library: List<DownloadEntry>,
        onPlayback: (ContentItem, List<PlaybackRequest>, Long) -> Unit,
        resume: Boolean = true,
    ) {
        val original = withContext(Dispatchers.IO) { repository.downloadContent(entry) }
            ?: error("Metadati download non disponibili")
        val request = withContext(Dispatchers.IO) { repository.downloadPlayback(entry.key) }
        val payload = original.toJson()
        val persistedQueue = payload.optJSONArray("_app_episode_queue")
        val knownEpisodes = if (persistedQueue != null) {
            (0 until persistedQueue.length()).mapNotNull { index ->
                persistedQueue.optJSONObject(index)?.let { runCatching { ContentItem.fromJson(it) }.getOrNull() }
            }
        } else {
            state.episodes.filter { it.continueWatchingKey == original.continueWatchingKey } +
                library.mapNotNull(OfflinePlaybackPolicy::content)
                    .filter { it.isEpisode && it.continueWatchingKey == original.continueWatchingKey } + original
        }
        if (original.isEpisode) {
            val queue = EpisodeFlowPolicy.ordered(knownEpisodes)
            payload.put("_app_episode_queue", org.json.JSONArray().apply {
                queue.forEach { episode -> put(episode.toJson().apply {
                    remove("_app_episode_queue")
                    put("_app_episode_queue_complete", persistedQueue != null)
                    OfflinePlaybackPolicy.find(episode, library)?.let { put("_app_offline_download_key", it.key) }
                }) }
            })
            payload.put("_app_episode_index", EpisodeFlowPolicy.indexOf(queue, original))
        }
        payload.put("_app_offline_download_key", entry.key)
        payload.put("_app_episode_queue_complete", persistedQueue != null)
        val bookmark = progressStore.offlineStore.find(entry.key)
        val shared = progressStore.find(original)
        val position = OfflinePlaybackPolicy.resumePosition(bookmark, shared, resume)
        onPlayback(original.copy(rawJson = payload.toString()), listOf(request), position)
    }

    fun openChannel(channel: ChannelInfo) = runTask {
        val rootPage = if (state.page == AppPage.LIVE) AppPage.LIVE else AppPage.CHANNELS
        val items = withContext(Dispatchers.IO) { repository.channelMenu(channel) }
        state = state.copy(
            page = AppPage.BROWSE,
            browseItems = items,
            browseSelectedFilterKey = "",
            browseStack = emptyList(),
            browseRootPage = rootPage,
            selectedItem = null,
            pageTitle = channel.title,
        )
    }

    fun openBrowseItem(item: ContentItem) {
        if (item.action == "search") {
            state = state.copy(
                page = AppPage.SEARCH,
                returnPage = AppPage.BROWSE,
                searchOrigin = AppPage.BROWSE,
                resultsQuery = "",
                returnTitle = state.pageTitle,
                searchChannel = item.channel,
                query = "",
                results = emptyList(),
                pageTitle = "Cerca in ${state.pageTitle}",
                error = null,
            )
            return
        }
        if (item.channel == "_app_macro" && item.action == "_app_macro_genres") {
            runTask {
                val genres = withContext(Dispatchers.IO) { repository.browse(item) }
                val initialGenre = genres.firstOrNull()
                val catalog = if (initialGenre == null) emptyList() else {
                    withContext(Dispatchers.IO) { repository.browse(initialGenre) }
                }
                state = state.copy(
                    page = AppPage.BROWSE,
                    browseItems = genres + catalog,
                    browseSelectedFilterKey = initialGenre?.stableKey.orEmpty(),
                    browseStack = emptyList(),
                    browseRootPage = AppPage.CHANNELS,
                    pageTitle = item.title,
                )
            }
            return
        }
        if (item.channel == "_app_macro" && item.action == "_app_macro_titles") {
            runTask {
                val filters = state.browseItems.filter {
                    it.channel == "_app_macro" && it.action == "_app_macro_titles"
                }
                val catalog = withContext(Dispatchers.IO) { repository.browse(item) }
                state = state.copy(
                    page = AppPage.BROWSE,
                    browseItems = filters + catalog,
                    browseSelectedFilterKey = item.stableKey,
                    browseRootPage = AppPage.CHANNELS,
                    pageTitle = item.title,
                )
            }
            return
        }
        val playable = item.action in setOf(
            "findvideos", "play", "episodios", "epmenu", "epMenu",
            "seasons", "get_seasons",
        )
        if (playable) {
            showDetail(item)
            return
        }
        if (item.action.isBlank()) return
        runTask {
            val next = withContext(Dispatchers.IO) { repository.browse(item) }
            val isMacroControl = item.channel == "_app_macro" &&
                item.action in setOf("_app_macro_more", "_app_macro_sort")
            if (isMacroControl) {
                val filters = state.browseItems.filter {
                    it.channel == "_app_macro" && it.action == "_app_macro_titles"
                }
                state = state.copy(browseItems = filters + next)
                return@runTask
            }
            val enteringMacro = state.page == AppPage.CHANNELS && item.channel == "_app_macro"
            val level = BrowseLevel(state.pageTitle, item.channel, state.browseItems)
            state = state.copy(
                page = AppPage.BROWSE,
                browseItems = next,
                browseStack = if (enteringMacro) emptyList() else state.browseStack + level,
                browseRootPage = if (enteringMacro) AppPage.CHANNELS else state.browseRootPage,
                pageTitle = item.title,
            )
        }
    }

    fun showSettings() = runTask {
        val settings = withContext(Dispatchers.IO) { repository.settings() }
        state = state.copy(
            page = AppPage.SETTINGS,
            returnPage = AppPage.HOME,
            settings = settings,
            settingsChannel = "",
            selectedItem = null,
            pageTitle = "Impostazioni",
        )
    }

    fun updateSetting(setting: AppSetting, value: Any) = runTask {
        withContext(Dispatchers.IO) { repository.setSetting(setting.id, value, setting.channel) }
        val all = withContext(Dispatchers.IO) { repository.settings() }
        val settings = if (state.settingsChannel.isBlank()) all else all.mapNotNull { category ->
            category.copy(settings = category.settings.filter { it.channel == state.settingsChannel })
                .takeIf { it.settings.isNotEmpty() }
        }
        state = state.copy(settings = settings, page = AppPage.SETTINGS)
    }

    fun openHomeItem(item: ContentItem) = showDetail(item)

    fun showDetail(item: ContentItem) {
        if (item.channel != "youtube_download") ExperimentalTorrentAccess.prefetch(listOf(item))
        foregroundTaskJob?.cancel()
        foregroundTaskGeneration++
        val cacheKey = detailKey(item)
        activeDetailKey = cacheKey
        val cached = detailSnapshots[cacheKey]
        val cacheAge = cached?.let { android.os.SystemClock.elapsedRealtime() - it.loadedAt } ?: Long.MAX_VALUE
        val usable = cached?.takeIf { cacheAge < 30 * 60_000 }
        val sourcePage = if (state.page == AppPage.DETAIL) state.returnPage else state.page
        val saved = progressStore.find(item)
        val savedItem = saved?.contentItem()
        val enriched = item.withProgress(saved?.positionMs ?: item.progressMs, saved?.durationMs ?: item.durationMs)
        state = state.copy(
            page = AppPage.DETAIL,
            returnPage = sourcePage,
            selectedItem = usable?.item?.withProgress(enriched.progressMs, enriched.durationMs) ?: enriched,
            selectedProgressItem = savedItem,
            detailOverview = usable?.overview ?: enriched.plot,
            episodes = usable?.episodes?.let(::applyStoredProgress).orEmpty(),
            selectedSeason = usable?.season ?: 0,
            loading = false,
            pageTitle = enriched.title,
            returnTitle = if (state.page == AppPage.DETAIL) state.returnTitle else state.pageTitle,
            error = null,
        )
        if (item.channel == "youtube_download") return
        if (item.toJson().optString("_app_offline_download_key").isNotBlank()) {
            val queue = item.toJson().optJSONArray("_app_episode_queue")
            val episodes = if (queue == null) emptyList() else (0 until queue.length()).mapNotNull { index ->
                queue.optJSONObject(index)?.let { runCatching { ContentItem.fromJson(it) }.getOrNull() }
            }
            state = state.copy(episodes = applyStoredProgress(episodes), loading = false,
                selectedSeason = item.season.takeIf { it > 0 } ?: 1)
            return
        }
        if (usable != null && cacheAge < 5 * 60_000) return
        runTask {
            val detailed = withContext(Dispatchers.IO) {
                runCatching { repository.detailMetadata(enriched) }
                    .onFailure {
                        android.util.Log.e("PrippiDetail", "Arricchimento metadata fallito", it)
                    }
                    .getOrDefault(enriched)
            }.withProgress(enriched.progressMs, enriched.durationMs)
            android.util.Log.i(
                "PrippiDetail",
                "metadata tmdb=${detailed.tmdbId} runtime=${detailed.runtimeMinutes} " +
                    "plot=${detailed.plot.length} cast=${detailed.cast.isNotBlank()}",
            )
            val needsEpisodes =
                detailed.isSeries || detailed.isEpisode || detailed.toJson().has("_app_series_parent")
            val (parent, episodes) = if (needsEpisodes) {
                withContext(Dispatchers.IO) {
                    val parent = repository.seriesParent(detailed)
                    parent to parent?.let(repository::episodes).orEmpty()
                }
            } else {
                null to emptyList()
            }
            // A transient refresh failure must not erase an already loaded list.
            val retainedEpisodes = episodes.ifEmpty { usable?.episodes.orEmpty() }
            val withProgress = applyStoredProgress(retainedEpisodes)
            ExperimentalTorrentAccess.prefetch(listOf(detailed)+withProgress)
            val season = state.selectedSeason.takeIf { it > 0 } ?: usable?.season ?: detailed.season.takeIf { it > 0 }
                ?: saved?.contentItem()?.season?.takeIf { it > 0 }
                ?: withProgress.firstOrNull()?.season?.takeIf { it > 0 } ?: 1
            val overview = detailed.plot.takeIf { it.isNotBlank() }
                ?: parent?.plot?.takeIf { it.isNotBlank() } ?: state.detailOverview
            state = state.copy(
                selectedItem = detailed,
                episodes = withProgress,
                detailOverview = overview,
                selectedSeason = season,
            )
            if (!needsEpisodes || episodes.isNotEmpty()) detailSnapshots[cacheKey] = DetailSnapshot(
                detailed, episodes, overview, season, android.os.SystemClock.elapsedRealtime())
        }
    }

    fun selectSeason(season: Int) {
        ExperimentalTorrentAccess.prefetch(state.episodes.filter{it.season==season})
        detailSnapshots[activeDetailKey]?.season = season
        state = state.copy(selectedSeason = season)
    }

    fun play(
        item: ContentItem,
        resume: Boolean,
        onPlayback: (ContentItem, List<PlaybackRequest>, Long) -> Unit,
    ) = runTask {
        val saved = progressStore.find(item)
        val savedItem = saved?.contentItem()
        val offlineTarget = if (resume && item.isSeries && !item.isEpisode) savedItem else item.takeUnless{it.isSeries && !it.isEpisode}
        val pendingCompleted = resume && savedItem?.toJson()?.optBoolean("_app_offline_completed") == true
        val library = withContext(Dispatchers.IO) { runCatching { repository.downloads() }.getOrDefault(emptyList()) }
        offlineTarget?.takeUnless{pendingCompleted}?.let{ OfflinePlaybackPolicy.find(it, library) }?.let { offline ->
            launchOffline(offline, library, onPlayback, resume)
            return@runTask
        }
        if (item.channel == "youtube_download") error("Il video non è più disponibile nei download di questo dispositivo.")
        val needsEpisodeFlow = item.isSeries || item.isEpisode ||
            item.toJson().has("_app_series_parent")
        val currentEpisodes = EpisodeFlowPolicy.ordered(state.episodes.filter{it.continueWatchingKey==item.continueWatchingKey})
        val currentQueueUsable = currentEpisodes.size > 1 &&
            (item.isSeries || EpisodeFlowPolicy.indexOf(currentEpisodes, item) >= 0 ||
                savedItem?.let { EpisodeFlowPolicy.indexOf(currentEpisodes, it) >= 0 } == true)
        val episodeQueue = if (needsEpisodeFlow && !currentQueueUsable) {
            withContext(Dispatchers.IO) {
                val parent = repository.seriesParent(savedItem ?: item)
                    ?: repository.seriesParent(item)
                EpisodeFlowPolicy.ordered(parent?.let(repository::episodes).orEmpty())
            }.ifEmpty { currentEpisodes }
        } else {
            currentEpisodes
        }
        val initialPlaybackItem = EpisodeFlowPolicy.playbackItem(
            requested = item,
            resume = resume,
            saved = savedItem,
            orderedEpisodes = episodeQueue,
        )
        val playbackItem = if (pendingCompleted) {
            val index = EpisodeFlowPolicy.indexOf(episodeQueue, initialPlaybackItem)
            episodeQueue.getOrNull(index + 1).takeIf { index >= 0 }
                ?: error("Impossibile individuare la puntata successiva: riapri la serie quando sei online")
        } else initialPlaybackItem
        OfflinePlaybackPolicy.find(playbackItem,library)?.let { offline ->
            launchOffline(offline,library,onPlayback,resume)
            return@runTask
        }
        val playbacks = withContext(Dispatchers.IO) {
            ExperimentalTorrentAccess.prefetch(listOf(playbackItem))
            val standard = repository.playbackCandidates(playbackItem)
            awaitScAlternatives(playbackItem)
            standard.ifEmpty { ExperimentalTorrentAccess.manualCandidates(playbackItem) }
        }
        if (playbacks.isEmpty()) error("Nessuna sorgente disponibile")
        val startMs = if (resume) progressStore.find(playbackItem)?.let{
            OfflinePlaybackPolicy.resumePosition(null,it,true)
        } ?: if(pendingCompleted)0L else playbackItem.progressMs else 0L
        val episodeIndex = EpisodeFlowPolicy.indexOf(episodeQueue, playbackItem)
        val payload = playbackItem.toJson().apply {
            if (episodeIndex >= 0 && episodeQueue.size > 1) {
                put("_app_episode_queue", org.json.JSONArray().apply {
                    episodeQueue.forEach { put(it.toJson()) }
                })
                put("_app_episode_index", episodeIndex)
            }
        }
        onPlayback(playbackItem.copy(rawJson = payload.toString()), playbacks, startMs)
    }

    private suspend fun awaitScAlternatives(item: ContentItem) {
        if (item.channel != "streamingcommunity" || item.isLive) return
        withTimeoutOrNull(1_600) {
            while (ExperimentalTorrentAccess.lookupPending(item) &&
                ExperimentalTorrentAccess.manualCandidates(item).isEmpty()) delay(200)
        }
    }

    fun playLive(
        item: ContentItem,
        onPlayback: (ContentItem, List<PlaybackRequest>, Long) -> Unit,
    ) = runTask {
        val playbacks = withContext(Dispatchers.IO) { repository.livePlaybackCandidates(item) }
        if (playbacks.isEmpty()) error("Diretta non disponibile")
        val row = state.liveRows.firstOrNull { liveRow ->
            liveRow.items.any { it.stableKey == item.stableKey }
        }
        val index = row?.items?.indexOfFirst { it.stableKey == item.stableKey } ?: -1
        val payload = item.toJson().apply {
            if (row != null && index >= 0) {
                put("_app_live_row_items", org.json.JSONArray().apply {
                    row.items.forEach { put(it.toJson()) }
                })
                put("_app_live_row_index", index)
            }
        }
        onPlayback(item.copy(rawJson = payload.toString()), playbacks, 0L)
    }

    fun removeProgress(item: ContentItem) {
        progressStore.remove(item)
        refreshContinueWatching()
        if (state.selectedItem?.continueWatchingKey == item.continueWatchingKey) {
            state = state.copy(selectedProgressItem = null)
        }
    }

    fun back(): Boolean {
        when (state.page) {
            AppPage.HOME -> return false
            AppPage.DETAIL -> {
                val target = state.returnPage
                state = state.copy(
                    page = target,
                    selectedItem = null,
                    episodes = emptyList(),
                    pageTitle = if (target == AppPage.SEARCH || target == AppPage.BROWSE) state.returnTitle else "PrippiStream",
                    returnPage = if (target == AppPage.SEARCH) state.searchOrigin else state.returnPage,
                    error = null,
                )
            }
            AppPage.SEARCH -> {
                val target = state.searchOrigin
                state = state.copy(
                    page = target,
                    results = emptyList(),
                    pageTitle = if (target == AppPage.HOME) "PrippiStream" else state.returnTitle,
                    searchChannel = "__global__",
                    searchFilter = "all",
                    error = null,
                )
            }
            AppPage.CHANNELS, AppPage.LIVE, AppPage.DOWNLOADS -> state = state.copy(
                page = AppPage.HOME,
                pageTitle = "PrippiStream",
                error = null,
            )
            AppPage.SETTINGS -> state = state.copy(
                page = state.returnPage,
                pageTitle = if (state.returnPage == AppPage.BROWSE) state.returnTitle else "PrippiStream",
                settingsChannel = "",
                error = null,
            )
            AppPage.BROWSE -> {
                val previous = state.browseStack.lastOrNull()
                if (previous == null) {
                    val rootPage = state.browseRootPage
                    state = state.copy(
                        page = rootPage,
                        browseItems = emptyList(),
                        pageTitle = if (rootPage == AppPage.LIVE) "Live TV" else "Canali",
                        error = null,
                    )
                } else {
                    state = state.copy(
                        browseItems = previous.items,
                        browseStack = state.browseStack.dropLast(1),
                        pageTitle = previous.title,
                        error = null,
                    )
                }
            }
        }
        return true
    }

    private fun applyStoredProgress(items: List<ContentItem>): List<ContentItem> = items.map { item ->
        val saved = progressStore.find(item)
        if (saved == null) item else item.withProgress(saved.positionMs, saved.durationMs)
    }

    private fun withContinueWatching(rows: List<HomeRow>): List<HomeRow> {
        val stored = progressStore.list()
        val items = stored.mapNotNull { it.contentItem() }
        AppDiagnostics.event("cw_home stored=${stored.size} rendered=${items.size}")
        return if (items.isEmpty()) rows else listOf(
            HomeRow(CONTINUE_ROW_ID, "Continua a guardare", items)
        ) + rows
    }

    private fun runTask(block: suspend () -> Unit) {
        foregroundTaskJob?.cancel()
        val generation = ++foregroundTaskGeneration
        foregroundTaskJob = viewModelScope.launch {
            state = state.copy(loading = true, error = null)
            try {
                engineReadySignal.await()
                block()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (generation != foregroundTaskGeneration) return@launch
                android.util.Log.e("Prippi", "errore chiamata motore", error)
                state = state.copy(error = error.message ?: "Errore imprevisto")
            } finally {
                if (generation == foregroundTaskGeneration) {
                    state = state.copy(loading = false)
                }
            }
        }
    }

    companion object {
        private const val CONTINUE_ROW_ID = "continue_watching"

        fun factory(
            repository: ContentRepository,
            progressStore: WatchProgressStore,
            homeSnapshotStore: HomeSnapshotStore,
            initialHomeRows: List<HomeRow> = emptyList(),
            lowPowerDevice: Boolean = false,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                MainViewModel(
                    repository,
                    progressStore,
                    homeSnapshotStore,
                    initialHomeRows,
                    lowPowerDevice,
                ) as T
        }
    }
}
