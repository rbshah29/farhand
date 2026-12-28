package dev.mediaremote.data

import androidx.annotation.DrawableRes
import dev.mediaremote.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

private const val MAX_TOASTS = 5

enum class ToastKind { INFO, DONE, PROBLEM, RECORDING }

class ToastAction(val label: String, val run: () -> Unit)

data class Toast(
    val id: Long,
    val key: String,
    val text: String,
    val kind: ToastKind,
    @param:DrawableRes val icon: Int,
    val action: ToastAction? = null,
    val leaving: Boolean = false,
) {
    val stays: Boolean get() = action != null
}

class Toasts {
    private val list = MutableStateFlow(emptyList<Toast>())
    val all: StateFlow<List<Toast>> = list

    val onScreen: Boolean get() = list.subscriptionCount.value > 0

    private var lastId = 0L

    @Synchronized
    fun show(
        text: String,
        kind: ToastKind = ToastKind.INFO,
        key: String = text,
        @DrawableRes icon: Int = R.drawable.ic_check,
        action: ToastAction? = null,
    ) {
        val toast = Toast(++lastId, key, text, kind, icon, action)
        list.update { current ->
            val others = (current.filterNot { it.key == key } + toast).sortedBy { it.stays }
            val extra = (others.size - MAX_TOASTS).coerceAtLeast(0)
            val dropped = others.filterNot { it.stays || it == toast }.take(extra).map { it.id }
            others.filterNot { it.id in dropped }
        }
    }

    fun done(text: String, key: String = text, @DrawableRes icon: Int = R.drawable.ic_check) =
        show(text, ToastKind.DONE, key, icon)

    fun problem(text: String, key: String = text) = show(text, ToastKind.PROBLEM, key, R.drawable.ic_problem)

    fun dismiss(key: String) = list.update { current -> current.map { if (it.key == key) it.copy(leaving = true) else it } }

    fun remove(id: Long) = list.update { current -> current.filterNot { it.id == id } }
}
