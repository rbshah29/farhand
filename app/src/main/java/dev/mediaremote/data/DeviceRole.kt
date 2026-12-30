package dev.mediaremote.data

enum class DeviceRole(val controls: Boolean, val controlled: Boolean) {
    CONTROLS(controls = true, controlled = false),
    CONTROLLED(controls = false, controlled = true),
    BOTH(controls = true, controlled = true);

    companion object {
        fun from(name: String?): DeviceRole? = entries.firstOrNull { it.name == name }
    }
}
