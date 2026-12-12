package com.propromote.app

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

internal enum class Screen { INPUT, EDIT, RESULT, SETTINGS, CONNECTION, BACKUP, HISTORY, FAVORITES, HISTORY_DETAIL }
internal enum class Task { IDLE, LOAD, GENERATE, CONNECT, SAVE }

internal data class Ui(
    val tabEpoch: Int = 0, val adding: Boolean = false, val page: Screen = Screen.INPUT, val task: Task = Task.LOAD,
    val error: String? = null, val raw: String = "", val note: String = "",
    val settings: Settings = Settings(), val profile: Profile = Profile(), val models: List<String> = emptyList(),
    val detail: Detail? = null, val before: List<String> = emptyList(),
    val locked: Boolean = false, val ready: Boolean = false
) {
    val busy get() = task != Task.IDLE
    val cancellable get() = task == Task.GENERATE || task == Task.CONNECT
}

internal class WorkshopViewModel(app: Application) : AndroidViewModel(app) {
    private val history = HistoryRepository(app)
    private val settings = SettingsRepository(app)
    private val api = ApiClient()
    private val service = PromptService(api)
    private val _ui = MutableStateFlow(Ui())
    val ui = _ui.asStateFlow()
    private val _draft = MutableStateFlow(Draft())
    val draft = _draft.asStateFlow()
    private val dbLock = Mutex()
    private var pending: Job? = null
    private var job: Job? = null

    init { load() }

    private fun load() {
        viewModelScope.launch {
            try {
                val d = io {
                    history.migrate()
                    history.dao.draft()?.let { Draft.read(it) } ?: Draft()
                }
                _draft.value = d
                val prefs = runCatching { io { settings.load() } }.getOrNull()
                val saved = prefs ?: Settings()
                val before = io { previous(d) }
                _ui.value = Ui(page = if (prefs == null) Screen.SETTINGS else screen(d), task = Task.IDLE,
                    settings = saved, profile = saved.current, ready = true, before = before, locked = prefs == null)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                _ui.value = Ui(task = Task.IDLE, error = "读取草稿或迁移历史失败。原始记录已保留，请检查可用空间后重试。")
            }
        }
    }

    fun reload() { _ui.update { it.copy(task = Task.LOAD) }; load() }
    private fun screen(d: Draft) = when {
        d.parts.isEmpty() -> Screen.INPUT
        d.result -> Screen.RESULT
        else -> Screen.EDIT
    }

    private suspend fun <T> io(action: () -> T): T =
        withContext(Dispatchers.IO) { dbLock.withLock { action() } }

    fun navigate(page: Screen) {
        if (ui.value.busy) return
        _ui.update { it.copy(page = page, error = null, raw = "", note = "", detail = null) }
    }
    private var historyPage = Screen.HISTORY
    private var retainedDetail: Detail? = null

    fun tab(page: Screen) {
        if (ui.value.busy) return
        val current = ui.value
        if (current.page in listOf(Screen.HISTORY,Screen.FAVORITES,Screen.HISTORY_DETAIL)) {
            historyPage = current.page
            retainedDetail = current.detail
        }
        val target = when (page) {
            Screen.INPUT -> screen(draft.value)
            Screen.HISTORY -> historyPage
            else -> page
        }
        if (target == ui.value.page) return
        _ui.update { it.copy(page = target, tabEpoch = it.tabEpoch + 1, error = null, raw = "", note = "", detail = if (target == Screen.HISTORY_DETAIL) retainedDetail else null) }
    }
    fun work() = navigate(screen(draft.value))
    private var detailParent = Screen.HISTORY
    fun closeDetail() = navigate(detailParent)
    fun historyRows(stars: Boolean) = history.dao.summaries(stars)

    private fun action(task: Task, block: suspend () -> Unit) {
        if (ui.value.busy) return
        _ui.update { it.copy(task = task,error = null,raw = "",note = "") }
        job = viewModelScope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val error = if (ui.value.task == Task.SAVE) "未能保存或读取数据，请检查文件格式、权限和可用空间"
                    else networkMessage(e)
                _ui.update { it.copy(error = error,raw = (e as? BadReply)?.raw.orEmpty()) }
            } finally {
                _ui.update { it.copy(task = Task.IDLE) }
            }
        }
    }

    fun cancel() {
        if (ui.value.cancellable) {
            job?.cancel()
            _ui.update { it.copy(note = "已中止，原文已保留") }
        }
    }

    fun change(d: Draft) {
        if (ui.value.busy) return
        _draft.value = d
        if (ui.value.error != null || ui.value.note.isNotBlank()) _ui.update { it.copy(error = null, note = "",raw = "") }
        persist(true)
    }

    fun persist(debounce: Boolean = false) {
        if (!ui.value.ready || ui.value.task == Task.SAVE) return
        val snapshot = draft.value
        pending?.cancel()
        pending = viewModelScope.launch {
            if (debounce) delay(350)
            try {
                io { if (snapshot === draft.value) history.dao.save(SavedDraft(data = snapshot.json())) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { _ui.update { it.copy(error = "草稿保存失败，请检查可用空间") } }
        }
    }

    fun reset() {
        if (ui.value.busy || ui.value.page !in listOf(Screen.EDIT, Screen.RESULT)) return
        pending?.cancel()
        _ui.update { it.copy(page = Screen.INPUT, before = emptyList(), error = null, raw = "", note = "") }
        _draft.value = Draft()
        persist()
    }
    fun edit() {
        change(draft.value.copy(result = false, selected = emptySet(), instruction = ""))
        work()
    }

    fun generate() {
        val d = draft.value
        val profile = ui.value.settings.current
        action(Task.GENERATE) {
            if (profile.key.isBlank() || profile.model.isBlank()) {
                _ui.update { it.copy(error = "请先在设置中保存 API 配置") }
                return@action
            }
            val response = withContext(Dispatchers.Default) {
                service.generate(profile,d.input,d.parts,d.selected,d.instruction)
            }
            _ui.update { it.copy(task = Task.SAVE) }
            pending?.cancel()
            val next = io { history.saveGeneration(d,response.parts,response.tokens) }
            if (retainedDetail?.entry?.id == next.id) {
                retainedDetail = io { history.detail(requireNotNull(next.id)) }
            }
            _draft.value = next
            _ui.update { it.copy(page = screen(next), before = d.parts,
                note = "") }
        }
    }

    private fun parts(id: String, n: Int): List<String> =
        decode(if (n == 0) requireNotNull(history.dao.entry(id)).expanded else history.dao.version(id,n).parts)

    private fun previous(d: Draft): List<String> {
        val id = d.id ?: return emptyList()
        if (d.version == 0) return emptyList()
        return parts(id,history.dao.version(id,d.version).parent)
    }

    fun openDetail(id: String) = action(Task.SAVE) {
        detailParent = ui.value.page
        val detail = io { history.detail(id) }
        _ui.update { it.copy(page = Screen.HISTORY_DETAIL,detail = detail) }
    }
    fun continueLatest(detail: Detail) = action(Task.SAVE) {
        pending?.cancel()
        val next = io {
            val entry = detail.entry
            Draft(entry.original, detail.parts(entry.latest), id = entry.id, version = entry.latest)
                .also { history.dao.save(SavedDraft(data = it.json())) }
        }
        historyPage = Screen.HISTORY_DETAIL
        retainedDetail = detail
        _draft.value = next
        _ui.update { it.copy(page = Screen.EDIT, before = emptyList(), detail = null) }
    }
    fun toggleFavorite() = action(Task.SAVE) {
        val detail = ui.value.detail ?: return@action
        val entry = detail.entry
        io { history.dao.star(entry.id) }
        _ui.update { it.copy(detail = detail.copy(entry = entry.copy(favorite = !entry.favorite))) }
    }
    fun delete(id: String) = action(Task.SAVE) {
        val active = draft.value.id == id
        pending?.cancel()
        val d = if (active) Draft() else draft.value
        io { history.delete(id,d) }
        _draft.value = d
        _ui.update { it.copy(page = detailParent,detail = null,before = if (active) emptyList() else it.before) }
    }
    fun backup(uri: Uri, importing: Boolean) = action(Task.SAVE) {
        val n = io { if (importing) history.importFile(uri) else history.export(uri) }
        _ui.update { it.copy(note = (if (importing) "已导入" else "已导出") + " $n 条记录") }
    }

    fun profile(p: Profile) {
        if (ui.value.busy) return
        _ui.update { it.copy(profile = p,error = null,note = "",
            models = if (it.profile.base != p.base || it.profile.key != p.key) emptyList() else it.models) }
    }

    private fun saveProfiles(s: Settings) = action(Task.SAVE) {
        io { settings.save(s) }
        _ui.update { it.copy(adding = false,settings = s,profile = s.current,models = emptyList(),note = "已保存 · ${s.current.name}") }
    }

    fun switch(index: Int) = saveProfiles(ui.value.settings.copy(active = index))
    fun addProfile() {
        val list = ui.value.settings.profiles
        _ui.update { it.copy(adding = true, profile = Profile(name = "连接 ${list.size+1}"),
            models = emptyList(), note = "", error = null) }
    }

    fun removeProfile() {
        val s = ui.value.settings
        saveProfiles(Settings(s.profiles.filterIndexed { i,_ -> i != s.active }.ifEmpty { listOf(Profile()) }))
    }
    fun clearKey() {
        val s = ui.value.settings
        val list = s.profiles.toMutableList()
        list[s.active] = s.current.copy(key = "")
        saveProfiles(Settings(list,s.active))
    }

    fun resetProfiles() = action(Task.SAVE) {
        io { settings.reset() }
        _ui.update { it.copy(settings = Settings(),profile = Profile(),locked = false) }
    }

    fun saveProfile() {
        val s = ui.value.settings
        val p = ui.value.profile
        try {
            p.validate()
            require(p.name.isNotBlank()) { "请填写配置名称" }
        } catch (e: Exception) {
            _ui.update { it.copy(error = networkMessage(e)) }
            return
        }
        val list = s.profiles.toMutableList()
        val index = if (ui.value.adding) { list.add(p); list.lastIndex } else s.active
        list[index] = p.copy(name = p.name.trim(),base = p.base.trim(),model = p.model.trim(),
            key = p.key.trim(),extra = p.extra.trim().ifEmpty { "{}" })
        saveProfiles(Settings(list,index))
    }

    fun connect(models: Boolean) = action(Task.CONNECT) {
        val p = ui.value.profile
        if (models) {
            val names = withContext(Dispatchers.IO) { api.models(p) }
            _ui.update { it.copy(models = names,note = if (names.isEmpty()) "未找到可选模型，请手动输入模型名称" else "") }
        } else {
            p.validate()
            val start = SystemClock.elapsedRealtime()
            val body = p.extraFields().put("model",p.model).put("stream",false)
                .put("messages",org.json.JSONArray().put(JSONObject().put("role","user").put("content","Reply OK.")))
            body.remove("stream_options")
            val response = withContext(Dispatchers.IO) { api.send(p,body) }
            require(response.text.isNotBlank()) { "模型未返回内容" }
            _ui.update { it.copy(note = "连接成功 · ${SystemClock.elapsedRealtime()-start} ms" +
                (response.tokens?.let { n -> " · $n Tokens" } ?: "")) }
        }
    }

    override fun onCleared() {
        pending?.cancel()
        val ready = ui.value.ready
        val finalDraft = draft.value
        val save = ready && ui.value.task != Task.SAVE
        CoroutineScope(Dispatchers.IO).launch {
            dbLock.withLock {
                try { if (save) history.dao.save(SavedDraft(data = finalDraft.json())) }
                finally { history.close() }
            }
        }
        super.onCleared()
    }
}
