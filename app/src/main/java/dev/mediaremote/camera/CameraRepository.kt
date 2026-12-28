package dev.mediaremote.camera

import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import dev.mediaremote.data.Battery
import dev.mediaremote.data.db
import dev.mediaremote.data.devicesCol
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.tasks.await

data class Call(val id: String, val offer: String, val answered: Boolean, val createdAtMs: Long?)

enum class Line(val collection: String) { LIVE("calls"), RECORDINGS("recordingCalls") }

enum class CameraSwitch(val field: String) {
    POWER("wantPower"),
    RECORD("wantRecord"),
    FRONT("wantFront"),
    SOUND("wantSound"),
    BLACK_SCREEN("wantBlackScreen"),
    LIGHT("wantLight"),
    ZOOM("wantZoom"),
}

data class CameraRequest(val on: Boolean, val atMs: Long, val level: Int = 0)

class CameraRepository {
    fun observe(uid: String, deviceId: String): Flow<CameraStatus> =
        cameraDoc(uid, deviceId).snapshots().map { doc ->
            CameraStatus(
                on = doc.getBoolean("on") ?: false,
                ready = doc.getBoolean("ready") ?: false,
                offByRemote = doc.getBoolean("offByRemote") ?: false,
                front = doc.getBoolean("front") ?: false,
                sound = doc.getBoolean("sound") ?: false,
                canHear = doc.getBoolean("canHear") ?: false,
                blackScreen = doc.getBoolean("blackScreen") ?: false,
                blackProblem = doc.getString("blackProblem"),
                problem = doc.getString("problem"),
                recording = doc.getBoolean("recording") ?: false,
                recordingProblem = doc.getString("recordingProblem"),
                seenAtMs = doc.getTimestamp("seenAt", ESTIMATE)?.toDate()?.time,
                motionAtMs = doc.getTimestamp("motionAt", ESTIMATE)?.toDate()?.time,
                light = doc.getBoolean("light") ?: false,
                zoom = doc.getLong("zoom")?.toInt() ?: 1,
                mostZoom = doc.getLong("mostZoom")?.toInt() ?: 0,
                recordingLink = doc.getLong("recordingLink")?.toInt() ?: 0,
                savedAtMs = doc.getTimestamp("savedAt", ESTIMATE)?.toDate()?.time,
            )
        }

    fun observeBattery(uid: String, deviceId: String): Flow<Battery?> = cameraDoc(uid, deviceId).snapshots()
        .map { doc ->
            val percent = doc.getLong("battery.level") ?: return@map null
            Battery(percent.toInt(), doc.getBoolean("battery.charging") ?: false)
        }
        .distinctUntilChanged()

    fun publishBattery(uid: String, deviceId: String, battery: Battery) = write(
        uid, deviceId, "battery" to mapOf("level" to battery.percent, "charging" to battery.charging),
    )

    fun publishLens(uid: String, deviceId: String, light: Boolean, zoom: Int, mostZoom: Int) =
        write(uid, deviceId, "light" to light, "zoom" to zoom, "mostZoom" to mostZoom)

    fun publishOn(uid: String, deviceId: String, front: Boolean, sound: Boolean, canHear: Boolean, problem: String?) = write(
        uid, deviceId,
        "on" to true, "front" to front, "sound" to sound, "canHear" to canHear, "problem" to problem,
    )

    fun publishBlackScreen(uid: String, deviceId: String, on: Boolean, problem: String?) =
        write(uid, deviceId, "blackScreen" to on, "blackProblem" to problem)

    fun publishRecording(uid: String, deviceId: String, on: Boolean, problem: String?) =
        write(uid, deviceId, "recording" to on, "recordingProblem" to problem)

    fun publishSaved(uid: String, deviceId: String) = write(uid, deviceId, "savedAt" to FieldValue.serverTimestamp())

    fun publishOff(uid: String, deviceId: String, byRemote: Boolean) =
        write(uid, deviceId, "on" to false, "offByRemote" to byRemote, "problem" to null, "recording" to false, "light" to false)

    fun publishReady(uid: String, deviceId: String, ready: Boolean) =
        write(uid, deviceId, "ready" to ready, "recordingLink" to RECORDING_LINK_VERSION)

    fun request(uid: String, deviceId: String, what: CameraSwitch, on: Boolean, level: Int = 0) {
        val request = mapOf(what.field to mapOf("on" to on, "level" to level, "at" to FieldValue.serverTimestamp()))
        cameraDoc(uid, deviceId).set(request, SetOptions.merge())
    }

    fun requests(uid: String, deviceId: String, what: CameraSwitch): Flow<CameraRequest?> = cameraDoc(uid, deviceId)
        .snapshots()
        .map { doc ->
            val at = doc.getTimestamp("${what.field}.at")?.toDate()?.time ?: return@map null
            CameraRequest(
                on = doc.getBoolean("${what.field}.on") ?: false,
                atMs = at,
                level = doc.getLong("${what.field}.level")?.toInt() ?: 0,
            )
        }
        .distinctUntilChanged()

    fun beat(uid: String, deviceId: String) = write(uid, deviceId)

    fun motion(uid: String, deviceId: String) = write(uid, deviceId, "motionAt" to FieldValue.serverTimestamp())

    fun calls(uid: String, deviceId: String, line: Line): Flow<List<Call>> = callsCol(uid, deviceId, line).snapshots().map { snapshot ->
        snapshot.documents.mapNotNull { doc ->
            Call(
                id = doc.id,
                offer = doc.getString("offer") ?: return@mapNotNull null,
                answered = doc.getString("answer") != null,
                createdAtMs = doc.getTimestamp("createdAt", ESTIMATE)?.toDate()?.time,
            )
        }
    }

    suspend fun call(uid: String, deviceId: String, line: Line, offer: String): String {
        val ref = callsCol(uid, deviceId, line).document()
        val data = mapOf("offer" to offer, "createdAt" to FieldValue.serverTimestamp())
        db.runTransaction { it.set(ref, data); null }.await()
        return ref.id
    }

    suspend fun awaitAnswer(uid: String, deviceId: String, line: Line, callId: String): String =
        callsCol(uid, deviceId, line).document(callId).snapshots().mapNotNull { it.getString("answer") }.first()

    fun answer(uid: String, deviceId: String, line: Line, callId: String, answer: String) {
        callsCol(uid, deviceId, line).document(callId).update("answer", answer)
    }

    fun hangUp(uid: String, deviceId: String, line: Line, callId: String) {
        callsCol(uid, deviceId, line).document(callId).delete()
    }

    suspend fun remove(uid: String, deviceId: String) {
        val calls = Line.entries.flatMap { callsCol(uid, deviceId, it).get(Source.SERVER).await().documents }
        db.runBatch { batch ->
            calls.forEach { batch.delete(it.reference) }
            batch.delete(cameraDoc(uid, deviceId))
        }.await()
    }

    private fun write(uid: String, deviceId: String, vararg values: Pair<String, Any?>) {
        cameraDoc(uid, deviceId).set(mapOf(*values, "seenAt" to FieldValue.serverTimestamp()), SetOptions.merge())
    }

    private fun cameraDoc(uid: String, deviceId: String): DocumentReference =
        devicesCol(uid).document(deviceId).collection("state").document("camera")

    private fun callsCol(uid: String, deviceId: String, line: Line): CollectionReference =
        devicesCol(uid).document(deviceId).collection(line.collection)

    private companion object {
        val ESTIMATE = DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
    }
}
