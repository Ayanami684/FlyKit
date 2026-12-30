package io.github.aiexile.flykit.ui

import android.content.ContentResolver
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.aiexile.flykit.ScopeDiagnostics
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal enum class ModuleScope(val target: String, val label: String, val restart: String) {
    Gesture(ScopeDiagnostics.HOST, "系统界面", "首次授权后需重启系统界面"),
    Resize("system", "系统框架", "首次授权后需软重启 Android"),
}

// The service keeps one process-wide listener. Never retain a screen in a Binder callback.
internal object Framework : XposedServiceHelper.OnServiceListener {
    private val main = MainScope()
    private var query: Job? = null
    private var request: Job? = null
    private var probe: Job? = null
    var checking by mutableStateOf(false)
        private set
    var hooks by mutableStateOf(ScopeDiagnostics.Results())
        private set

    fun check(resolver: ContentResolver) {
        refresh()
        probe?.cancel()
        checking = true
        hooks = ScopeDiagnostics.Results()
        probe = main.launch {
            try {
                hooks = ScopeDiagnostics.check(resolver)
            } catch (e: RuntimeException) {
                ensureActive()
                Log.w("FlyKit", "Cannot query hooks", e)
            } finally {
                ensureActive()
                checking = false
            }
        }
    }
    var service by mutableStateOf<XposedService?>(null)
        private set
    var description by mutableStateOf<String?>(null)
        private set
    var granted by mutableStateOf<Set<String>?>(null)
        private set
    var readFailed by mutableStateOf(false)
        private set
    var pending by mutableStateOf<ModuleScope?>(null)
        private set
    var failed by mutableStateOf<ModuleScope?>(null)
        private set

    init { XposedServiceHelper.registerListener(this) }

    override fun onServiceBind(service: XposedService) {
        main.launch { connect(service) }
    }

    override fun onServiceDied(service: XposedService) {
        main.launch { if (Framework.service === service) connect(null) }
    }

    private fun connect(client: XposedService?) {
        query?.cancel()
        request?.cancel()
        service = client
        description = null
        granted = null
        readFailed = false
        pending = null
        failed = null
        refresh()
    }

    fun refresh() {
        val client = service ?: return
        query?.cancel()
        query = main.launch {
            readFailed = false
            try {
                val (name, scopes) = withContext(Dispatchers.IO) {
                    "${client.frameworkName} ${client.frameworkVersion} · API ${client.apiVersion}" to client.scope.toSet()
                }
                description = name
                granted = scopes
                if (pending?.target in scopes) {
                    request?.cancel()
                    pending = null
                }
                if (failed?.target in scopes) failed = null
            } catch (error: RuntimeException) {
                ensureActive()
                Log.w("FlyKit", "Cannot read LSPosed scopes", error)
                granted = null
                readFailed = true
            }
        }
    }

    fun requestScope(scope: ModuleScope) {
        val client = service ?: return
        if (pending != null || granted?.contains(scope.target) != false) return
        pending = scope
        failed = null
        request = main.launch {
            val result = CompletableDeferred<Boolean>()
            val listener = object : XposedService.OnScopeEventListener {
                override fun onScopeRequestApproved(approved: List<String>) {
                    result.complete(scope.target in approved)
                }

                override fun onScopeRequestFailed(message: String) {
                    Log.w("FlyKit", "Scope request failed: $message")
                    result.complete(false)
                }
            }
            val approved = try {
                withContext(Dispatchers.IO) { client.requestScope(listOf(scope.target), listener) }
                withTimeoutOrNull(60_000) { result.await() }
            } catch (error: RuntimeException) {
                ensureActive()
                Log.w("FlyKit", "Cannot request scope", error)
                false
            }
            pending = null
            if (approved != true) failed = scope
            refresh()
        }
    }
}
