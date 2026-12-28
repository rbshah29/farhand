package dev.mediaremote.camera

import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import dev.mediaremote.data.db
import dev.mediaremote.data.devicesCol
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.tasks.await

data class Call(val id: String, val offer: String, val answered: Boolean, val createdAtMs: Long?)

enum class CameraSwitch(val field: String) {
    POWER("wantPower"),
    RECORD("wantRecord"),
    FRONT("wantFront"),
    SOUND("wantSound"),
    BLACK_SCREEN("wantBlackScreen"),
}

data class CameraRequest(val on: Boolean, val atMs: Long)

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
            )
        }

    fun publishOn(uid: String, deviceId: String, front: Boolean, sound: Boolean, canHear: Boolean, problem: String?) = write(
        uid, deviceId,
        "on" to true, "front" to front, "sound" to sound, "canHear" to canHear, "problem" to problem,
    )

    fun publishBlackScreen(uid: String, deviceId: String, on: Boolean, problem: String?) =
        write(uid, deviceId, "blackScreen" to on, "blackProblem" to problem)

    fun publishRecording(uid: String, deviceId: String, on: Boolean, problem: String?) =
        write(uid, deviceId, "recording" to on, "recordingProblem" to problem)

    fun publishOff(uid: String, deviceId: String, byRemote: Boolean) =
        write(uid, deviceId, "on" to false, "offByRemote" to byRemote, "problem" to null, "recording" to false)

    fun publishReady(uid: String, deviceId: String, ready: Boolean) = write(uid, deviceId, "ready" to ready)

    fun request(uid: String, deviceId: String, what: CameraSwitch, on: Boolean) {
        val request = mapOf(what.field to mapOf("on" to on, "at" to FieldValue.serverTimestamp()))
        cameraDoc(uid, deviceId).set(request, SetOptions.merge())
    }

    fun requests(uid: String, deviceId: String, what: CameraSwitch): Flow<CameraRequest?> = cameraDoc(uid, deviceId)
        .snapshots()
        .map { doc ->
            val at = doc.getTimestamp("${what.field}.at")?.toDate()?.time ?: return@map null
            CameraRequest(on = doc.getBoolean("${what.field}.on") ?: false, atMs = at)
        }
        .distinctUntilChanged()

    fun beat(uid: String, deviceId: String) = write(uid, deviceId)

    fun motion(uid: String, deviceId: String) = write(uid, deviceId, "motionAt" to FieldValue.serverTimestamp())

    fun calls(uid: String, deviceId: String): Flow<List<Call>> = callsCol(uid, deviceId).snapshots().map { snapshot ->
        snapshot.documents.mapNotNull { doc ->
            Call(
                id = doc.id,
                offer = doc.getString("offer") ?: return@mapNotNull null,
                answered = doc.getString("answer") != null,
                createdAtMs = doc.getTimestamp("createdAt", ESTIMATE)?.toDate()?.time,
            )
        }
    }

    suspend fun call(uid: String, deviceId: String, offer: String): String {
        val ref = callsCol(uid, deviceId).document()
        val data = mapOf("offer" to offer, "createdAt" to FieldValue.serverTimestamp())
        db.runTransaction { it.set(ref, data); null }.await()
        return ref.id
    }

    suspend fun awaitAnswer(uid: String, deviceId: String, callId: String): String =
        callsCol(uid, deviceId).document(callId).snapshots().mapNotNull { it.getString("answer") }.first()

    fun answer(uid: String, deviceId: String, callId: String, answer: String) {
        callsCol(uid, deviceId).document(callId).update("answer", answer)
    }

    fun hangUp(uid: String, deviceId: String, callId: String) {
        callsCol(uid, deviceId).document(callId).delete()
    }

    suspend fun remove(uid: String, deviceId: String) {
        val calls = callsCol(uid, deviceId).get(Source.SERVER).await()
        db.runBatch { batch ->
            calls.documents.forEach { batch.delete(it.reference) }
            batch.delete(cameraDoc(uid, deviceId))
        }.await()
    }

    private fun write(uid: String, deviceId: String, vararg values: Pair<String, Any?>) {
        cameraDoc(uid, deviceId).set(mapOf(*values, "seenAt" to FieldValue.serverTimestamp()), SetOptions.merge())
    }

    private fun cameraDoc(uid: String, deviceId: String): DocumentReference =
        devicesCol(uid).document(deviceId).collection("state").document("camera")

    private fun callsCol(uid: String, deviceId: String): CollectionReference =
        devicesCol(uid).document(deviceId).collection("calls")

    private companion object {
        val ESTIMATE = DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
    }
}
