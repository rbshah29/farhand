package dev.mediaremote.data

const val LOW_BATTERY_PERCENT = 15
private const val LOW_OVER_PERCENT = 20
private const val FULL_PERCENT = 100
private const val FULL_OVER_PERCENT = 95

enum class BatteryEvent { LOW, FULL, FINE }

class BatteryWatch {
    private var state: BatteryEvent? = null

    fun update(battery: Battery): BatteryEvent? {
        val before = state
        val low = if (before == BatteryEvent.LOW) LOW_OVER_PERCENT else LOW_BATTERY_PERCENT
        val full = if (before == BatteryEvent.FULL) FULL_OVER_PERCENT else FULL_PERCENT
        val now = when {
            !battery.charging && battery.percent <= low -> BatteryEvent.LOW
            battery.charging && battery.percent >= full -> BatteryEvent.FULL
            else -> BatteryEvent.FINE
        }
        state = now
        return now.takeIf { before != null && before != now }
    }
}
