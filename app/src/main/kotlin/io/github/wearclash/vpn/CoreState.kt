package io.github.wearclash.vpn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class Phase { Stopped, Starting, Running, Stopping }

/** 进程内共享的内核状态，界面和磁贴都读它。 */
object CoreState {
    private val _phase = MutableStateFlow(Phase.Stopped)
    val phase: StateFlow<Phase> = _phase

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    internal fun set(p: Phase, err: String? = null) {
        _phase.value = p
        if (p == Phase.Starting) _error.value = null
        if (err != null) _error.value = err
    }

    /** 界面或磁贴在启动服务之前就失败时，用它把原因显示到首页。 */
    fun reportError(msg: String) {
        _error.value = msg
    }

    val isOn: Boolean get() = _phase.value == Phase.Running || _phase.value == Phase.Starting
}
