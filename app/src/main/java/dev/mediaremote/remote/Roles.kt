package dev.mediaremote.remote

import android.content.ComponentName
import android.content.pm.PackageManager
import dev.mediaremote.App
import dev.mediaremote.ShareActivity
import dev.mediaremote.data.DeviceRole
import dev.mediaremote.service.CameraService
import dev.mediaremote.service.CommandService
import dev.mediaremote.service.RemoteService
import dev.mediaremote.service.RemoteTile
import dev.mediaremote.service.RemoteWidget
import dev.mediaremote.service.SaveService
import dev.mediaremote.service.WatchService

private val CONTROL_ENTRANCES = listOf(ShareActivity::class.java, RemoteTile::class.java, RemoteWidget::class.java)

suspend fun App.takeRole(uid: String, role: DeviceRole) {
    settings.setRole(role)
    if (role.controlled) {
        CommandService.startIfEnabled(this)
        CameraService.standByIfAllowed(this)
    } else {
        CommandService.stop(this, uid)
        CameraService.stop(this)
    }
    if (!role.controls) stopControlling()
    showControlEntrances(role.controls)
    devices.register(uid)
}

suspend fun App.stopControlling() {
    RemoteService.stop(this)
    settings.setRemoteDevice(null)
    settings.setCallDevice(null)
    settings.setHeldDevice(null)
    RemoteWidget.show(this, null)
    WatchService.stop(this)
    SaveService.stop(this)
    settings.clearAlerts()
}

fun App.showControlEntrances(show: Boolean) = CONTROL_ENTRANCES.forEach {
    packageManager.setComponentEnabledSetting(
        ComponentName(this, it),
        if (show) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        PackageManager.DONT_KILL_APP,
    )
}
