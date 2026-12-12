package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.checker.CheckProbeResult
import com.example.checker.XAccountHttpChecker
import com.example.checker.XAccountWebViewEngine
import com.example.model.AccountStatus
import com.example.model.CheckFilter
import com.example.model.CheckSpeed
import com.example.model.ConcurrencyMode
import com.example.model.ParsedTarget
import com.example.model.SocialPlatform
import com.example.model.UsernameCheckItem
import com.example.model.UsernameParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

data class CheckerUiState(
    val rawInput: String = "",
    val selectedPlatform: SocialPlatform = SocialPlatform.X,
    val items: List<UsernameCheckItem> = emptyList(),
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val checkingUsernames: List<String> = emptyList(),
    val selectedFilter: CheckFilter = CheckFilter.ALL,
    val selectedSpeed: CheckSpeed = CheckSpeed.FAST,
    val concurrencyMode: ConcurrencyMode = ConcurrencyMode.PARALLEL_4X,
    val showLiveMonitor: Boolean = false,
    val previewItem: UsernameCheckItem? = null,
    val statusBannerMessage: String? = null,
) {
    val totalCount: Int get() = items.size
    val existsCount: Int get() = items.count { it.status == AccountStatus.EXISTS }
    val notFoundCount: Int get() = items.count { it.status == AccountStatus.NOT_FOUND }
    val suspendedCount: Int get() = items.count { it.status == AccountStatus.SUSPENDED }
    val pendingOrErrorCount: Int
        get() = items.count {
            it.status == AccountStatus.QUEUED ||
                it.status == AccountStatus.CHECKING ||
                it.status == AccountStatus.ERROR
        }
    val completedCount: Int
        get() = items.count {
            it.status == AccountStatus.EXISTS ||
                it.status == AccountStatus.NOT_FOUND ||
                it.status == AccountStatus.SUSPENDED ||
                it.status == AccountStatus.ERROR
        }
    val hasQueuedItems: Boolean get() = items.any { it.status == AccountStatus.QUEUED }
    val hasErrorItems: Boolean get() = items.any { it.status == AccountStatus.ERROR }

    val filteredItems: List<UsernameCheckItem>
        get() = when (selectedFilter) {
            CheckFilter.ALL -> items
            CheckFilter.EXISTS -> items.filter { it.status == AccountStatus.EXISTS }
            CheckFilter.NOT_FOUND -> items.filter { it.status == AccountStatus.NOT_FOUND }
            CheckFilter.OTHER -> items.filter {
                it.status == AccountStatus.QUEUED ||
                    it.status == AccountStatus.CHECKING ||
                    it.status == AccountStatus.SUSPENDED ||
                    it.status == AccountStatus.ERROR
            }
        }
}

class CheckerViewModel(application: Application) : AndroidViewModel(application) {

    private val httpChecker = XAccountHttpChecker()
    private val queueClaimMutex = Mutex()
    private var _webEngine: XAccountWebViewEngine? = null
    private val _webEngineState = MutableStateFlow<XAccountWebViewEngine?>(null)
    val webEngineState: StateFlow<XAccountWebViewEngine?> = _webEngineState.asStateFlow()

    suspend fun getOrCreateWebEngine(): XAccountWebViewEngine = withContext(Dispatchers.Main) {
        _webEngine ?: XAccountWebViewEngine(getApplication()).also {
            _webEngine = it
            _webEngineState.value = it
        }
    }

    fun getOrCreateWebEngineSync(): XAccountWebViewEngine {
        return _webEngine ?: XAccountWebViewEngine(getApplication()).also {
            _webEngine = it
            _webEngineState.value = it
        }
    }

    private val _uiState = MutableStateFlow(CheckerUiState())
    val uiState: StateFlow<CheckerUiState> = _uiState.asStateFlow()

    private var batchJob: Job? = null

    fun onRawInputChanged(value: String) {
        _uiState.update { it.copy(rawInput = value) }
    }

    fun selectPlatform(platform: SocialPlatform) {
        _uiState.update { it.copy(selectedPlatform = platform) }
    }

    fun enqueueFromInputAndStart(startImmediately: Boolean = true) {
        val state = _uiState.value
        val existingKeys = state.items.map { "${it.platform.name}:${it.username.lowercase()}" }.toSet()
        val parsed = UsernameParser.parseBatchTargets(
            rawInput = state.rawInput,
            defaultPlatform = state.selectedPlatform,
            existingKeys = existingKeys,
        )

        if (parsed.isEmpty()) {
            if (state.hasQueuedItems && startImmediately && !state.isRunning) {
                startSerialQueue()
            } else {
                _uiState.update {
                    it.copy(
                        statusBannerMessage = if (state.rawInput.isBlank()) {
                            "Enter at least one username or profile link."
                        } else {
                            "All entered usernames are already in your queue."
                        }
                    )
                }
            }
            return
        }

        appendTargets(parsed, clearInput = true, startImmediately = startImmediately)
    }

    fun appendImportedText(text: String, startImmediately: Boolean = false) {
        val state = _uiState.value
        val existingKeys = state.items.map { "${it.platform.name}:${it.username.lowercase()}" }.toSet()
        val parsed = UsernameParser.parseBatchTargets(
            rawInput = text,
            defaultPlatform = state.selectedPlatform,
            existingKeys = existingKeys,
        )
        if (parsed.isEmpty()) {
            _uiState.update {
                it.copy(statusBannerMessage = "No new valid usernames found in file.")
            }
            return
        }
        appendTargets(
            targets = parsed,
            clearInput = false,
            startImmediately = startImmediately,
            message = "Added ${parsed.size} username(s) to queue."
        )
    }

    private fun appendTargets(
        targets: List<ParsedTarget>,
        clearInput: Boolean,
        startImmediately: Boolean,
        message: String? = null,
    ) {
        _uiState.update { current ->
            val startIdx = current.items.size + 1
            val newItems = targets.mapIndexed { offset, target ->
                val url = when (target.platform) {
                    SocialPlatform.X -> "https://x.com/${target.username}"
                    SocialPlatform.INSTAGRAM -> "https://www.instagram.com/${target.username}/"
                }
                UsernameCheckItem(
                    id = UUID.randomUUID().toString(),
                    index = startIdx + offset,
                    username = target.username,
                    platform = target.platform,
                    url = url,
                    status = AccountStatus.QUEUED,
                    detail = "Waiting in queue",
                )
            }
            current.copy(
                rawInput = if (clearInput) "" else current.rawInput,
                items = current.items + newItems,
                statusBannerMessage = message,
            )
        }

        if (startImmediately && !_uiState.value.isRunning) {
            startSerialQueue()
        }
    }

    fun startSerialQueue() {
        if (_uiState.value.isRunning) return
        if (!_uiState.value.hasQueuedItems) return

        _uiState.update { it.copy(isRunning = true, isPaused = false) }
        val workerCount = _uiState.value.concurrencyMode.workers.coerceIn(1, 4)

        batchJob = viewModelScope.launch {
            try {
                coroutineScope {
                    val workers = (1..workerCount).map {
                        async(Dispatchers.IO) {
                            runWorkerLoop()
                        }
                    }
                    workers.awaitAll()
                }
            } catch (_: CancellationException) {
                _uiState.update { state ->
                    state.copy(
                        checkingUsernames = emptyList(),
                        items = state.items.map { item ->
                            if (item.status == AccountStatus.CHECKING) {
                                item.copy(status = AccountStatus.QUEUED, detail = "Paused in queue")
                            } else {
                                item
                            }
                        }
                    )
                }
            } finally {
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        checkingUsernames = emptyList(),
                    )
                }
            }
        }
    }

    private suspend fun runWorkerLoop() {
        while (true) {
            val nextItem = claimNextQueuedItem() ?: break

            val probe = checkSingleAccount(nextItem.username, nextItem.platform)

            updateItem(nextItem.id) {
                it.copy(
                    status = probe.status,
                    detail = probe.detail,
                    checkedAtMillis = System.currentTimeMillis(),
                )
            }
            _uiState.update { state ->
                state.copy(checkingUsernames = state.checkingUsernames - nextItem.username)
            }

            val delayMs = _uiState.value.selectedSpeed.delayMs
            if (delayMs > 0L && _uiState.value.hasQueuedItems) {
                delay(delayMs)
            }
        }
    }

    private suspend fun claimNextQueuedItem(): UsernameCheckItem? = queueClaimMutex.withLock {
        val next = _uiState.value.items.firstOrNull { it.status == AccountStatus.QUEUED }
            ?: return@withLock null

        _uiState.update { state ->
            state.copy(
                checkingUsernames = (state.checkingUsernames + next.username).distinct(),
                items = state.items.map { item ->
                    if (item.id == next.id) {
                        item.copy(
                            status = AccountStatus.CHECKING,
                            detail = "Checking ${item.displayUrl}..."
                        )
                    } else {
                        item
                    }
                }
            )
        }
        next
    }

    private suspend fun checkSingleAccount(
        username: String,
        platform: SocialPlatform,
    ): CheckProbeResult {
        return when (val httpOutcome = httpChecker.checkAccount(username, platform)) {
            is XAccountHttpChecker.HttpCheckOutcome.Definitive -> httpOutcome.result
            is XAccountHttpChecker.HttpCheckOutcome.NeedsWebViewFallback -> {
                getOrCreateWebEngine().checkAccount(
                    username = username,
                    platform = platform,
                    takenHint = httpOutcome.takenConfirmed,
                )
            }
        }
    }

    fun pauseQueue() {
        batchJob?.cancel()
        batchJob = null
        viewModelScope.launch {
            _webEngine?.stopCurrentLoad()
        }
        _uiState.update { state ->
            state.copy(
                isRunning = false,
                isPaused = true,
                checkingUsernames = emptyList(),
                items = state.items.map { item ->
                    if (item.status == AccountStatus.CHECKING) {
                        item.copy(status = AccountStatus.QUEUED, detail = "Paused in queue")
                    } else {
                        item
                    }
                }
            )
        }
    }

    fun retryItem(id: String) {
        updateItem(id) {
            it.copy(status = AccountStatus.QUEUED, detail = "Queued for re-check")
        }
        if (!_uiState.value.isRunning) {
            startSerialQueue()
        }
    }

    fun retryAllFailed() {
        _uiState.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.status == AccountStatus.ERROR) {
                        item.copy(status = AccountStatus.QUEUED, detail = "Queued for retry")
                    } else {
                        item
                    }
                }
            )
        }
        if (!_uiState.value.isRunning) {
            startSerialQueue()
        }
    }

    fun removeItem(id: String) {
        _uiState.update { state ->
            val remaining = state.items.filterNot { it.id == id }
                .mapIndexed { idx, item -> item.copy(index = idx + 1) }
            state.copy(items = remaining)
        }
    }

    fun clearAll() {
        batchJob?.cancel()
        batchJob = null
        viewModelScope.launch { _webEngine?.stopCurrentLoad() }
        _uiState.update {
            it.copy(
                items = emptyList(),
                isRunning = false,
                isPaused = false,
                checkingUsernames = emptyList(),
                selectedFilter = CheckFilter.ALL,
            )
        }
    }

    fun selectFilter(filter: CheckFilter) {
        _uiState.update { it.copy(selectedFilter = filter) }
    }

    fun selectSpeed(speed: CheckSpeed) {
        _uiState.update { it.copy(selectedSpeed = speed) }
    }

    fun selectConcurrency(mode: ConcurrencyMode) {
        _uiState.update { it.copy(concurrencyMode = mode) }
    }

    fun toggleLiveMonitor() {
        _uiState.update { it.copy(showLiveMonitor = !it.showLiveMonitor) }
    }

    fun openPreview(item: UsernameCheckItem) {
        _uiState.update { it.copy(previewItem = item) }
    }

    fun closePreview() {
        _uiState.update { it.copy(previewItem = null) }
    }

    fun clearStatusBanner() {
        _uiState.update { it.copy(statusBannerMessage = null) }
    }

    fun buildUsernamesListForCopy(filter: CheckFilter): String {
        val targetItems = when (filter) {
            CheckFilter.ALL -> _uiState.value.items
            CheckFilter.EXISTS -> _uiState.value.items.filter { it.status == AccountStatus.EXISTS }
            CheckFilter.NOT_FOUND -> _uiState.value.items.filter { it.status == AccountStatus.NOT_FOUND }
            CheckFilter.OTHER -> _uiState.value.items.filter {
                it.status == AccountStatus.SUSPENDED || it.status == AccountStatus.ERROR
            }
        }
        return targetItems.joinToString("\n") { it.username }
    }

    fun buildFullReportCsv(): String {
        val header = "Serial,Platform,Username,URL,Status,Detail"
        val rows = _uiState.value.items.map { item ->
            val safeDetail = item.detail.replace("\"", "\"\"")
            "${item.index},${item.platform.name},\"${item.username}\",\"${item.url}\",${item.status.name},\"$safeDetail\""
        }
        return (listOf(header) + rows).joinToString("\n")
    }

    private fun updateItem(id: String, transform: (UsernameCheckItem) -> UsernameCheckItem) {
        _uiState.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.id == id) transform(item) else item
                }
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        batchJob?.cancel()
        _webEngine?.destroy()
        _webEngine = null
    }
}
