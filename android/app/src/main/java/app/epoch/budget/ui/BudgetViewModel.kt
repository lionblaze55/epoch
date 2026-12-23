package app.epoch.budget.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.epoch.budget.core.Category
import app.epoch.budget.core.Ledger
import app.epoch.budget.core.YearView
import app.epoch.budget.core.DeviceSummary
import app.epoch.budget.core.RestorePlan
import app.epoch.budget.core.UndoAction
import app.epoch.budget.data.Backup
import app.epoch.budget.widget.EpochWidgets
import app.epoch.budget.core.MonthView
import app.epoch.budget.core.Plan
import app.epoch.budget.core.TxView
import app.epoch.budget.data.AppSettings
import app.epoch.budget.data.BudgetRepository
import app.epoch.budget.data.UpdateResult
import app.epoch.budget.data.UpdateChecker
import app.epoch.budget.data.ReleaseSource
import app.epoch.budget.data.SettingsStore
import app.epoch.budget.data.SyncFolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate

enum class Tab { JOT, INSIGHTS, PLAN, ACTIVITY, SETTINGS }
enum class SaveState { SAVED, DIRTY, SAVING, ERROR }
enum class PlanCreateMode { STARTER, BLANK }

data class PendingFolder(val uri: String, val label: String, val planFiles: Int, val txFiles: Int)

/** Ways to order the category cards on Insights. Sorting is stable, so ties keep plan order. */
enum class CatSort(val label: String) {
    PLAN("Plan order"),
    ATTENTION("Needs attention first"),
    SPENT("Most spent"),
    USED("Most of budget used"),
    LEFT("Least left"),
    CHANGE("Biggest change from last month"),
    NAME("Name"),
}

/** Ways to order the categories on Insights' Year view. */
enum class YearSort(val label: String) {
    TOTAL("Most spent"),
    RISE("Biggest rise"),
    DROP("Biggest drop"),
    OVER("Most over budget"),
    NAME("Name"),
}

/** A CSV file waiting for the user to pick where to save it. */
class PendingExport(val fileName: String, val bytes: ByteArray, val rows: Int, val kind: String, val mime: String = "text/csv")

/** "3 missing entries and 1 missing plan", or without "missing" once restored. */
fun restoreSummary(plan: RestorePlan, missing: Boolean = true): String {
    val m = if (missing) "missing " else ""
    return listOfNotNull(
        plan.entries.takeIf { it > 0 }?.let { if (it == 1) "1 ${m}entry" else "$it ${m}entries" },
        plan.plans.size.takeIf { it > 0 }?.let { if (it == 1) "1 ${m}plan" else "$it ${m}plans" },
    ).joinToString(" and ")
}

/** A backup the user picked, and what restoring it would add. */
class RestorePreview(val fileName: String, val plan: RestorePlan)

data class UiState(
    val loading: Boolean = true,
    val needsSetup: Boolean = false,
    val setupError: String? = null,
    val pendingFolder: PendingFolder? = null,
    val folderLabel: String = "",
    val author: String = "",
    val deviceId: String = "",
    val month: String = Ledger.localMonth(),
    val view: MonthView? = null,
    val loadError: String? = null,
    val privacy: Boolean = false,
    val tab: Tab = Tab.JOT,
    val lastSyncMillis: Long = 0,
    val draft: Plan? = null,
    val planSave: SaveState = SaveState.SAVED,
    val busy: Boolean = false,
    /** People added on this device before they have any spending in the logs. */
    val extraPeople: List<String> = emptyList(),
    /** How the category cards on Insights are ordered. */
    val catSort: CatSort = CatSort.PLAN,
    /** The installed version, e.g. "1.1.1". */
    val appVersion: String = "",
    val updateCheckOn: Boolean = true,
    val updatePopupOn: Boolean = true,
    /** The last successful update check, or null before the first one. */
    val update: UpdateResult? = null,
    val updateChecking: Boolean = false,
    /** Why the last manual check failed, shown in Settings. */
    val updateError: String? = null,
    /** "Later" on the popup hides it until the app is next started. */
    val updatePopupDismissed: Boolean = false,
    /** Who new spending is logged for, picked from the avatar in the top bar ("" = you). */
    val actingAs: String = "",
    /** Insights: "" shows the whole household, a name shows that person. */
    val insightPerson: String = "",
    /** Activity's person filter ("" = everyone); set from Insights' "See all". */
    val activityPerson: String = "",
    /** Insights shows the Year view instead of the month. */
    val insightYear: Boolean = false,
    /** The year on the Year view; null follows the month you're looking at. */
    val year: Int? = null,
    val yearView: YearView? = null,
    val yearLoading: Boolean = false,
    val yearSort: YearSort = YearSort.TOTAL,
    /** A CSV export built and waiting for a save location. */
    val pendingExport: PendingExport? = null,
    /** Every device with logs in the folder (Settings → Devices); null until Settings is opened. */
    val devices: List<DeviceSummary>? = null,
    val devicesBusy: Boolean = false,
    /** A backup waiting for the user to confirm the restore. */
    val pendingRestore: RestorePreview? = null,
) {
    val shownYear: Int get() = year ?: month.substring(0, 4).toInt()

    /** Everyone you can log for: you first, then people seen in the logs, then names added on this device. */
    val people: List<String>
        get() = (listOf(author) + view?.people.orEmpty() + extraPeople).filter { it.isNotEmpty() }.distinct()
}

/** undo: when set, the message offers Undo for the thing it reports. */
data class UiMessage(val text: String, val isError: Boolean = false, val undo: UndoAction? = null)

class BudgetViewModel @JvmOverloads constructor(
    app: Application,
    autoBoot: Boolean = true,
) : AndroidViewModel(app) {
    private val settingsStore = SettingsStore(app)
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()
    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8)
    val messages: SharedFlow<UiMessage> = _messages

    private var settings: AppSettings? = null
    private var repo: BudgetRepository? = null
    private val ioMutex = Mutex()
    private val saveMutex = Mutex()
    private var pollJob: Job? = null
    private var saveJob: Job? = null
    private var lastSignature = ""
    private var lastDay = LocalDate.now()
    private var draftVersion = 0
    private var savedVersion = 0
    private var foreground = false

    /** Where update checks ask; tests replace it with a fake. */
    internal var releaseSource: ReleaseSource = UpdateChecker.github("Epoch-Android")
    private var updateLoop: Job? = null

    init {
        val v = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull().orEmpty()
        _state.update { it.copy(appVersion = v) }
        releaseSource = UpdateChecker.github("Epoch-Android/$v")
        if (autoBoot) viewModelScope.launch { boot() }
    }

    // ───────────────────────── updates ─────────────────────────
    // The app's only network request: on launch (and every 12 hours while it stays open) it asks
    // GitHub's public releases list whether there's a newer version. Nothing about the budget is sent.

    private fun startUpdateLoop() {
        updateLoop?.cancel()
        if (!_state.value.updateCheckOn) return
        updateLoop = viewModelScope.launch {
            while (true) {
                checkForUpdates(manual = false)
                delay(12 * 60 * 60 * 1000L)
            }
        }
    }

    /** Checks now. A failed automatic check stays quiet; a failed manual one says why. */
    fun checkForUpdates(manual: Boolean = true) {
        if (_state.value.updateChecking) return
        val current = _state.value.appVersion.ifEmpty { "0" }
        _state.update { it.copy(updateChecking = true, updateError = if (manual) null else it.updateError) }
        viewModelScope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { UpdateChecker.check(current, releaseSource) } }
            _state.update { st ->
                result.fold(
                    { r -> st.copy(updateChecking = false, update = r, updateError = null) },
                    { e -> st.copy(updateChecking = false, updateError = if (manual) "Couldn't reach GitHub. Check your connection and try again." else st.updateError) },
                )
            }
            if (manual) result.onSuccess { r ->
                if (!r.available) msg("You're on the latest version (${r.current})")
            }
        }
    }

    /** Test seam: as if the app had just been started again. */
    @androidx.annotation.VisibleForTesting
    internal fun restoreUpdatePopupForTest() = _state.update { it.copy(updatePopupDismissed = false) }

    /** "Later": hide the popup until the next launch. */
    fun dismissUpdatePopup() = _state.update { it.copy(updatePopupDismissed = true) }

    /** "Don't show again" on the popup, or the switch in Settings. */
    fun setUpdatePopup(on: Boolean) {
        _state.update { it.copy(updatePopupOn = on, updatePopupDismissed = !on || it.updatePopupDismissed) }
        viewModelScope.launch { settingsStore.setUpdatePopup(on) }
        if (!on) msg("Update popups are off. You can turn them back on in Settings.")
    }

    fun setUpdateCheck(on: Boolean) {
        _state.update { it.copy(updateCheckOn = on) }
        viewModelScope.launch { settingsStore.setUpdateCheck(on) }
        if (on) startUpdateLoop() else { updateLoop?.cancel(); updateLoop = null }
    }

    /** Test seam: run the real ViewModel against an injected repository (e.g. a test SAF provider). */
    @androidx.annotation.VisibleForTesting
    internal fun attachForTest(repository: BudgetRepository, s: AppSettings, folderLabel: String, month: String) {
        settings = s
        repo = repository
        _state.update {
            it.copy(loading = false, needsSetup = false, author = s.author, deviceId = s.deviceId,
                privacy = s.privacy, folderLabel = folderLabel, month = month)
        }
        viewModelScope.launch { reloadNow() }
    }

    private fun msg(text: String, isError: Boolean = false, undo: UndoAction? = null) { _messages.tryEmit(UiMessage(text, isError, undo)) }

    // ───────────────────────── boot & setup ─────────────────────────
    private suspend fun boot(setupError: String? = null) {
        val s = settingsStore.load()
        settings = s
        _state.update { it.copy(author = s.author, deviceId = s.deviceId, privacy = s.privacy, extraPeople = s.extraPeople, catSort = CatSort.entries.firstOrNull { c -> c.name == s.catSort } ?: CatSort.PLAN,
            updateCheckOn = s.updateCheck, updatePopupOn = s.updatePopup, insightYear = s.insightYear) }
        startUpdateLoop()
        val uriStr = s.treeUri
        if (uriStr.isNullOrEmpty() || s.author.isBlank()) {
            _state.update { it.copy(loading = false, needsSetup = true, setupError = setupError) }
            return
        }
        val folder = SyncFolder(getApplication(), Uri.parse(uriStr))
        val ok = withContext(Dispatchers.IO) { folder.hasPersistedPermission() && folder.isAccessible() }
        if (!ok) {
            repo = null
            _state.update {
                it.copy(loading = false, needsSetup = true,
                    setupError = "Lost access to ${folder.displayPath}. Pick the folder again.")
            }
            return
        }
        repo = BudgetRepository(folder, s.deviceId)
        _state.update { it.copy(needsSetup = false, setupError = null, folderLabel = folder.displayPath, pendingFolder = null) }
        reloadNow()
        if (foreground) startPolling()
    }

    /** Called with the tree URI returned by ACTION_OPEN_DOCUMENT_TREE. */
    fun onFolderPicked(uri: Uri) {
        viewModelScope.launch {
            try {
                SyncFolder.takePermission(getApplication(), uri)
                val folder = SyncFolder(getApplication(), uri)
                val pending = withContext(Dispatchers.IO) {
                    if (!folder.isAccessible()) null
                    else {
                        val names = folder.list().map { it.name }
                        PendingFolder(uri.toString(), folder.displayPath,
                            names.count { Ledger.parsePlanFileName(it) != null },
                            names.count { Ledger.parseTxFileName(it) != null })
                    }
                }
                if (pending == null) {
                    _state.update { it.copy(setupError = "That folder isn't writable. Choose another.") }
                } else {
                    _state.update { it.copy(pendingFolder = pending, setupError = null) }
                }
            } catch (e: Exception) {
                _state.update { it.copy(setupError = "Couldn't keep access to that folder: ${e.message}") }
            }
        }
    }

    fun completeSetup(author: String) {
        val name = author.trim().take(24)
        val pending = _state.value.pendingFolder
        viewModelScope.launch {
            if (name.isEmpty()) { _state.update { it.copy(setupError = "Please enter a name") }; return@launch }
            val uri = pending?.uri ?: settings?.treeUri
            if (uri == null) { _state.update { it.copy(setupError = "Pick your Syncthing folder first") }; return@launch }
            flushSave()
            settingsStore.setFolder(uri)
            settingsStore.setAuthor(name)
            SyncFolder.releaseOtherPermissions(getApplication(), Uri.parse(uri))
            resetDraft()
            _state.update { it.copy(loading = true, view = null) }
            boot()
        }
    }

    /** Change folder from Settings: picked folder becomes active immediately. */
    fun switchFolder(uri: Uri) {
        viewModelScope.launch {
            try {
                SyncFolder.takePermission(getApplication(), uri)
                val folder = SyncFolder(getApplication(), uri)
                val ok = withContext(Dispatchers.IO) { folder.isAccessible() }
                if (!ok) { msg("That folder isn't writable", true); return@launch }
                flushSave()
                settingsStore.setFolder(uri.toString())
                SyncFolder.releaseOtherPermissions(getApplication(), uri)
                resetDraft()
                _state.update { it.copy(view = null) }
                boot()
                msg("Sync folder changed")
            } catch (e: Exception) {
                msg("Couldn't use that folder: ${e.message}", true)
            }
        }
    }

    fun setAuthor(name: String) {
        val n = name.trim().take(24)
        if (n.isEmpty()) { msg("Please enter a name", true); return }
        viewModelScope.launch {
            settingsStore.setAuthor(n)
            settings = settings?.copy(author = n)
            _state.update { it.copy(author = n) }
            msg("Name updated")
        }
    }

    fun togglePrivacy() {
        val on = !_state.value.privacy
        _state.update { it.copy(privacy = on) }
        viewModelScope.launch { settingsStore.setPrivacy(on) }
        _state.value.view?.takeIf { it.isCurrentMonth }?.let { EpochWidgets.push(getApplication(), it, on) }
        msg(if (on) "Privacy on: amounts hidden. Tap the eye to show them." else "Amounts visible")
    }

    fun selectTab(tab: Tab) {
        if (_state.value.tab == Tab.PLAN && tab != Tab.PLAN) viewModelScope.launch { flushSave() }
        _state.update { it.copy(tab = tab) }
        if (tab == Tab.SETTINGS) loadDevices()
    }

    // ───────────────────────── devices ─────────────────────────
    fun loadDevices() {
        val r = repo ?: return
        viewModelScope.launch {
            try {
                val d = withContext(Dispatchers.IO) { ioMutex.withLock { r.devices() } }
                _state.update { it.copy(devices = d) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                msg("Couldn't list devices: ${e.message}", true)
            }
        }
    }

    /** Moves the given devices' entries into this device's logs and removes their files (see BudgetRepository.absorbDevice). */
    fun absorbDevices(ids: List<String>) {
        val r = repo ?: return
        if (ids.isEmpty()) return
        _state.update { it.copy(devicesBusy = true) }
        viewModelScope.launch {
            var moved = 0
            var files = 0
            try {
                withContext(NonCancellable + Dispatchers.IO) {
                    ioMutex.withLock { ids.forEach { val (m, f) = r.absorbDevice(it); moved += m; files += f } }
                }
                msg("Moved ${plural(moved, "entry")} into this device and removed ${plural(files, "old file")}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                msg("Stopped: ${e.message}", true)
            }
            _state.update { it.copy(devicesBusy = false) }
            reloadNow()
            loadDevices()
        }
    }

    fun setMonth(month: String) {
        viewModelScope.launch {
            flushSave()
            resetDraft()
            _state.update { it.copy(month = month, view = null, draft = null) }
            reloadNow()
        }
    }

    private fun resetDraft() {
        saveJob?.cancel()
        draftVersion = 0
        savedVersion = 0
        _state.update { it.copy(draft = null, planSave = SaveState.SAVED) }
    }

    // ───────────────────────── loading & polling ─────────────────────────
    fun reload() { viewModelScope.launch { reloadNow() } }

    private suspend fun reloadNow() {
        val r = repo ?: return
        val month = _state.value.month
        try {
            val (view, sig) = withContext(Dispatchers.IO) {
                ioMutex.withLock { r.reload(month) }
            }
            lastSignature = sig
            if (_state.value.month != month) return
            _state.update { st ->
                val dirty = draftVersion != savedVersion
                st.copy(
                    view = view,
                    draft = if (dirty) st.draft else view.plan,
                    loadError = null,
                    loading = false,
                    lastSyncMillis = System.currentTimeMillis(),
                )
            }
            if (view.isCurrentMonth) EpochWidgets.push(getApplication(), view, _state.value.privacy)
            if (_state.value.insightYear) refreshYear()
            if (_state.value.tab == Tab.SETTINGS && _state.value.devices != null) loadDevices()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val lost = withContext(Dispatchers.IO) { !r.folder.isAccessible() }
            if (lost) {
                repo = null
                _state.update {
                    it.copy(loading = false, needsSetup = true,
                        setupError = "Lost access to ${r.folder.displayPath}. Pick the folder again.")
                }
            } else {
                _state.update { it.copy(loading = false, loadError = e.message ?: "Couldn't read the sync folder") }
            }
        }
    }

    fun onForeground() {
        foreground = true
        reload()
        startPolling()
    }

    fun onBackground() {
        foreground = false
        pollJob?.cancel()
        pollJob = null
        viewModelScope.launch { flushSave() }
    }

    /** SAF has no reliable change callbacks for other apps' writes, so poll a cheap signature. */
    private fun startPolling() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            while (isActive) {
                delay(POLL_MS)
                val r = repo ?: continue
                val today = LocalDate.now()
                if (today != lastDay) {
                    lastDay = today
                    reloadNow()
                    continue
                }
                val sig = try {
                    withContext(Dispatchers.IO) { ioMutex.withLock { r.folder.signature() } }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                if (sig == null || sig != lastSignature) reloadNow()
            }
        }
    }

    // ───────────────────────── transactions ─────────────────────────
    private suspend fun <T> write(block: (BudgetRepository) -> T): T {
        val r = repo ?: throw IllegalStateException("Sync folder not available")
        return withContext(NonCancellable + Dispatchers.IO) { ioMutex.withLock { block(r) } }
    }

    /** Switches who new spending is logged for; your own name (or "") switches back to you. */
    fun setActingAs(name: String) {
        _state.update { it.copy(actingAs = if (name == it.author) "" else name) }
        msg(if (name.isEmpty() || name == _state.value.author) "Logging as yourself" else "Logging for $name until you switch back")
    }

    fun setCatSort(sort: CatSort) {
        _state.update { it.copy(catSort = sort) }
        viewModelScope.launch { settingsStore.setCatSort(sort.name) }
    }

    fun setInsightPerson(name: String) = _state.update { it.copy(insightPerson = name) }

    // ───────────────────────── year view ─────────────────────────
    private var yearJob: Job? = null
    private var yearKey = ""

    fun setInsightYear(on: Boolean) {
        _state.update { it.copy(insightYear = on) }
        viewModelScope.launch { settingsStore.setInsightYear(on) }
        if (on) refreshYear()
    }

    fun setYear(year: Int) {
        _state.update { it.copy(year = year) }
        refreshYear()
    }

    fun setYearSort(sort: YearSort) = _state.update { it.copy(yearSort = sort) }

    /** Tapping a month on the Year view opens it. */
    fun openMonthFromYear(month: String) {
        setInsightYear(false)
        if (month != _state.value.month) setMonth(month)
    }

    /** Works the year out in the background. Only redone when the year, the files or the day change. */
    fun refreshYear() {
        val r = repo ?: return
        val year = _state.value.shownYear
        val key = "$year|$lastSignature|${LocalDate.now()}"
        if (key == yearKey && _state.value.yearView?.year == year) return
        yearJob?.cancel()
        _state.update { it.copy(yearLoading = true) }
        yearJob = viewModelScope.launch {
            try {
                val v = withContext(Dispatchers.IO) { ioMutex.withLock { r.loadYearView(year) } }
                if (_state.value.shownYear == year) {
                    yearKey = key
                    _state.update { it.copy(yearView = v, yearLoading = false) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(yearLoading = false) }
                msg("Couldn't add up $year: ${e.message}", true)
            }
        }
    }

    // ───────────────────────── backup & restore ─────────────────────────
    /** Zips the whole folder; the screen then asks where to save it and calls [finishExport]. */
    fun prepareBackup() {
        val r = repo ?: return
        viewModelScope.launch {
            try {
                flushSave()
                val files = withContext(Dispatchers.IO) { ioMutex.withLock { r.backupFiles() } }
                if (files.isEmpty()) { msg("There's nothing in the folder to back up yet"); return@launch }
                _state.update { it.copy(pendingExport = PendingExport(Backup.fileName(), Backup.zip(files), files.size, "backup", "application/zip")) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                msg("Couldn't make the backup: ${e.message}", true)
            }
        }
    }

    /** Reads a backup the user picked and works out what restoring it would add; the screen then confirms. */
    fun previewRestore(uri: android.net.Uri?, displayName: String? = null) {
        val r = repo ?: return
        if (uri == null) return
        val resolver = getApplication<Application>().contentResolver
        viewModelScope.launch {
            try {
                val plan = withContext(Dispatchers.IO) {
                    val bytes = (resolver.openInputStream(uri) ?: throw IllegalStateException("can't open the file")).use { it.readBytes() }
                    val files = Backup.unzip(bytes)
                    if (files.isEmpty()) throw IllegalArgumentException("That zip has no Epoch budget files in it")
                    ioMutex.withLock { r.previewRestore(files) }
                }
                if (plan.entries == 0 && plan.plans.isEmpty()) msg("Nothing to restore: everything in that backup is already in the folder")
                else _state.update { it.copy(pendingRestore = RestorePreview(displayName ?: "This backup", plan)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                msg("Couldn't restore: ${e.message}", true)
            }
        }
    }

    fun cancelRestore() = _state.update { it.copy(pendingRestore = null) }

    fun applyRestore() {
        val r = repo ?: return
        val p = _state.value.pendingRestore ?: return
        _state.update { it.copy(pendingRestore = null) }
        viewModelScope.launch {
            try {
                write { it.applyRestore(p.plan) }
                msg("Restored " + restoreSummary(p.plan, missing = false))
            } catch (e: Exception) {
                msg("Couldn't restore: ${e.message}", true)
            }
            reloadNow()
            if (_state.value.devices != null) loadDevices()
        }
    }

    // ───────────────────────── CSV export ─────────────────────────
    /**
     * Builds a CSV ("month", "year", "summary" or "all"; see BudgetRepository.exportCsv). The screen then
     * asks where to save it and calls [finishExport].
     */
    fun prepareExport(kind: String, month: String = _state.value.month) {
        val r = repo ?: return
        viewModelScope.launch {
            try {
                val e = withContext(Dispatchers.IO) { ioMutex.withLock { r.exportCsv(kind, month) } }
                if (e.rows == 0) {
                    msg(if (kind == "summary") "Nothing in ${month.substring(0, 4)} to export yet" else "No transactions to export there yet")
                    return@launch
                }
                _state.update { it.copy(pendingExport = PendingExport(e.fileName, e.text.toByteArray(Charsets.UTF_8), e.rows, kind)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                msg("Couldn't build the export: ${e.message}", true)
            }
        }
    }

    /** Writes the pending export to where the user chose; null means they cancelled. */
    fun finishExport(uri: android.net.Uri?) {
        val p = _state.value.pendingExport ?: return
        _state.update { it.copy(pendingExport = null) }
        if (uri == null) return
        val resolver = getApplication<Application>().contentResolver
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    (resolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("can't open the file")).use { it.write(p.bytes) }
                }
                msg("Saved ${p.fileName}" + when (p.kind) { "summary" -> ""; "backup" -> " (${plural(p.rows, "file")})"; else -> " (${plural(p.rows, "transaction")})" })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                msg("Couldn't save ${p.fileName}: ${e.message}", true)
            }
        }
    }
    fun setActivityPerson(name: String) = _state.update { it.copy(activityPerson = name) }

    /** Adds a name you can log spending for. Returns the cleaned name, or null if it was empty. */
    fun addPerson(name: String): String? {
        val n = name.trim().take(24)
        if (n.isEmpty()) return null
        val known = _state.value.people.firstOrNull { it.equals(n, ignoreCase = true) }
        if (known != null) return known
        val list = _state.value.extraPeople + n
        _state.update { it.copy(extraPeople = list) }
        viewModelScope.launch { settingsStore.setExtraPeople(list) }
        return n
    }

    fun removePerson(name: String) {
        val list = _state.value.extraPeople - name
        _state.update { it.copy(extraPeople = list) }
        viewModelScope.launch { settingsStore.setExtraPeople(list) }
    }

    /**
     * Returns null on success, or an error message. [person] is whose spending it is; it defaults to
     * this device's user, who is recorded as logged_by when logging for someone else.
     */
    suspend fun addTransaction(date: String, catId: String, amountCents: Long, note: String, person: String? = null): String? {
        val s = settings ?: return "Not set up"
        if (!Ledger.isValidDate(date)) return "Pick a valid date"
        if (amountCents == 0L) return "Enter an amount"
        return try {
            val ev = Ledger.makeAddEvent(
                date, s.deviceId, person?.takeIf { it.isNotBlank() } ?: _state.value.author, catId, amountCents, note.trim().take(200),
                loggedBy = _state.value.author,
            )
            write { r -> r.append(Ledger.monthOfDate(date), ev) }
            lastAdded = UndoAction.Added(listOf(ev.id to Ledger.monthOfDate(date)))
            // Confirm as soon as the line is on disk; refresh totals in the background.
            viewModelScope.launch { reloadNow() }
            null
        } catch (e: Exception) {
            e.message ?: "Couldn't save"
        }
    }

    fun editTransaction(tx: TxView, date: String, catId: String, amountCents: Long, note: String, person: String = tx.author) {
        val s = settings ?: return
        viewModelScope.launch {
            try {
                val oldMonth = Ledger.monthOfDate(tx.date)
                val newMonth = Ledger.monthOfDate(date)
                val cleanNote = note.take(200)
                val who = person.ifBlank { tx.author }.ifEmpty { _state.value.author }
                val moved = Ledger.makeAddEvent(date, s.deviceId, who, catId, amountCents, cleanNote)
                write { r ->
                    if (oldMonth == newMonth) {
                        r.append(oldMonth, Ledger.makeEditEvent(
                            tx.id, s.deviceId, date = date, catId = catId, amountCents = amountCents, note = cleanNote,
                            author = who.takeIf { it != tx.author },
                        ))
                    } else {
                        // Cross-month move = tombstone + re-add (each month's logs stay self-contained).
                        r.append(oldMonth, Ledger.makeDeleteEvent(tx.id, s.deviceId))
                        r.append(newMonth, moved)
                    }
                }
                if (oldMonth == newMonth) msg("Edit saved", undo = UndoAction.Edited(tx))
                else msg("Moved to ${Ledger.monthLabel(newMonth)}", undo = UndoAction.Moved(moved.id, newMonth, tx))
                reloadNow()
            } catch (e: Exception) {
                msg(e.message ?: "Couldn't save edit", true)
            }
        }
    }

    // ───────────────────────── undo ─────────────────────────
    /** The entry the Add screen saved last, so its confirmation can offer Undo. */
    private var lastAdded: UndoAction.Added? = null

    fun undoLastAdd() { lastAdded?.let { lastAdded = null; undo(it) } }

    /** Takes back an add, edit, move or delete by writing the events that reverse it (see Ledger.undoEvents). */
    fun undo(action: UndoAction) {
        val s = settings ?: return
        viewModelScope.launch {
            try {
                write { r ->
                    val before = when (action) { is UndoAction.Deleted -> action.before; is UndoAction.Moved -> action.before; else -> null }
                    val ids = if (before != null && before.id.startsWith("fixed-")) r.loadMonthView(Ledger.monthOfDate(before.date)).allIds else emptySet()
                    Ledger.undoEvents(action, s.deviceId, ids).forEach { (month, ev) -> r.append(month, ev) }
                }
                msg("Undone")
                reloadNow()
            } catch (e: Exception) {
                msg(e.message ?: "Couldn't undo", true)
            }
        }
    }

    fun deleteTransaction(tx: TxView) {
        val s = settings ?: return
        viewModelScope.launch {
            try {
                write { r -> r.append(Ledger.monthOfDate(tx.date), Ledger.makeDeleteEvent(tx.id, s.deviceId)) }
                msg("Deleted", undo = UndoAction.Deleted(tx))
                reloadNow()
            } catch (e: Exception) {
                msg(e.message ?: "Couldn't delete", true)
            }
        }
    }

    fun stampFixed(catIds: List<String>) {
        val s = settings ?: return
        viewModelScope.launch {
            flushSave()
            val month = _state.value.month
            try {
                val stamped = ArrayList<Pair<String, String>>()
                val count = write { r ->
                    val v = r.loadMonthView(month)
                    val ids = v.allIds.toMutableSet()
                    var n = 0
                    for (catId in catIds) {
                        val c = v.categories.firstOrNull { it.id == catId } ?: continue
                        if (c.fixedStamped || c.allocated <= 0) continue
                        val id = Ledger.nextFixedStampId(catId, month, ids)
                        ids += id
                        stamped += id to month
                        val date = if (v.isCurrentMonth) v.today else "$month-01"
                        r.append(month, Ledger.makeAddEvent(date, s.deviceId, _state.value.author, catId, c.allocated, "Fixed: ${c.name}", id = id))
                        n++
                    }
                    n
                }
                msg(if (count == 0) "Nothing to stamp" else "Stamped $count fixed bill${if (count == 1) "" else "s"}", undo = UndoAction.Added(stamped).takeIf { count > 0 })
                reloadNow()
            } catch (e: Exception) {
                msg(e.message ?: "Couldn't stamp", true)
            }
        }
    }

    // ───────────────────────── plan editing ─────────────────────────
    fun createPlan(mode: PlanCreateMode) {
        viewModelScope.launch {
            val month = _state.value.month
            try {
                write { r ->
                    if (r.planFileExists(month)) {
                        throw IllegalStateException("plan-$month.json already exists (it may still be syncing), so it won't be overwritten")
                    }
                    val plan = when (mode) {
                        PlanCreateMode.STARTER -> Ledger.newPlan(month, Ledger.starterCategories())
                        PlanCreateMode.BLANK -> Ledger.newPlan(month)
                    }
                    r.writePlan(plan)
                }
                resetDraft()
                reloadNow()
                msg("Plan created")
            } catch (e: Exception) {
                msg(e.message ?: "Couldn't create plan", true)
            }
        }
    }

    fun updateDraft(transform: (Plan) -> Plan) {
        val d = _state.value.draft ?: return
        draftVersion++
        _state.update { it.copy(draft = transform(d), planSave = SaveState.DIRTY) }
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(SAVE_DEBOUNCE_MS)
            flushSave()
        }
    }

    fun updateCategory(id: String, transform: (Category) -> Category) =
        updateDraft { p -> p.copy(categories = p.categories.map { if (it.id == id) transform(it) else it }) }

    fun addCategory() {
        updateDraft { p ->
            val used = p.categories.map { it.color }
            val color = Ledger.PALETTE.firstOrNull { it !in used } ?: Ledger.PALETTE[p.categories.size % Ledger.PALETTE.size]
            p.copy(categories = p.categories + Category(
                Ledger.newCategoryId("New category", p.categories.map { it.id }), "New category", color, 0, false, false))
        }
    }

    fun moveCategory(index: Int, delta: Int) {
        updateDraft { p ->
            val j = index + delta
            if (j < 0 || j >= p.categories.size) p
            else p.copy(categories = p.categories.toMutableList().also { val t = it[index]; it[index] = it[j]; it[j] = t })
        }
    }

    fun removeCategory(id: String) = updateDraft { p -> p.copy(categories = p.categories.filterNot { it.id == id }) }

    suspend fun flushSave() {
        saveMutex.withLock {
            val d = _state.value.draft
            if (d == null || draftVersion == savedVersion) return
            val r = repo ?: return
            val version = draftVersion
            // The first change to a month that runs on an earlier plan gives that month its own plan file.
            val wasInherited = _state.value.view?.let { it.month == d.month && it.planInherited } == true
            _state.update { it.copy(planSave = SaveState.SAVING) }
            try {
                withContext(NonCancellable + Dispatchers.IO) { ioMutex.withLock { r.writePlan(d) } }
                savedVersion = version
                _state.update { it.copy(planSave = if (draftVersion == savedVersion) SaveState.SAVED else SaveState.DIRTY) }
                if (wasInherited) msg("${Ledger.monthLabel(d.month).substringBefore(' ')} now has its own plan")
            } catch (e: Exception) {
                _state.update { it.copy(planSave = SaveState.ERROR) }
                msg("Couldn't save plan: ${e.message}", true)
                return
            }
        }
        reloadNow()
    }

    companion object {
        const val POLL_MS = 4000L
        const val SAVE_DEBOUNCE_MS = 800L
    }
}
