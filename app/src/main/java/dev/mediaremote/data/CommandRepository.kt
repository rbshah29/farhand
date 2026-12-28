package dev.mediaremote.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Date

class CommandRepository {

    suspend fun send(
        uid: String,
        targetId: String,
        fromDeviceId: String,
        type: CommandType,
        payload: Map<String, Any> = emptyMap(),
    ): String {
        val ref = commandsCol(uid, targetId).document()
        val data = mapOf(
            "type" to type.wire,
            "payload" to payload,
            "fromDeviceId" to fromDeviceId,
            "status" to CommandStatus.PENDING.wire,
            "createdAt" to FieldValue.serverTimestamp(),
        )
        db.runTransaction { it.set(ref, data); null }.await()
        return ref.id
    }

    suspend fun awaitOutcome(uid: String, targetId: String, commandId: String, timeoutMs: Long): CommandOutcome? =
        withTimeoutOrNull(timeoutMs) {
            commandsCol(uid, targetId).document(commandId).snapshots()
                .map { CommandOutcome(CommandStatus.fromWire(it.getString("status")), it.getString("error")) }
                .first { it.status != CommandStatus.PENDING }
        }

    fun incoming(uid: String, deviceId: String): Flow<List<Command>> =
        commandsCol(uid, deviceId)
            .whereEqualTo("status", CommandStatus.PENDING.wire)
            .snapshots()
            .map { snapshot ->
                snapshot.documentChanges
                    .filter { it.type == DocumentChange.Type.ADDED }
                    .map { change ->
                        val doc = change.document
                        @Suppress("UNCHECKED_CAST")
                        Command(
                            id = doc.id,
                            type = CommandType.fromWire(doc.getString("type")),
                            payload = doc.get("payload") as? Map<String, Any?> ?: emptyMap(),
                            createdAtMs = doc.getTimestamp("createdAt")?.toDate()?.time,
                        )
                    }
                    .sortedBy { it.createdAtMs ?: Long.MAX_VALUE }
            }

    fun finish(uid: String, deviceId: String, commandId: String, error: String?) {
        commandsCol(uid, deviceId).document(commandId).update(
            mapOf(
                "status" to (if (error == null) CommandStatus.DONE else CommandStatus.FAILED).wire,
                "error" to error,
                "payload" to emptyMap<String, Any>(),
                "executedAt" to FieldValue.serverTimestamp(),
            ),
        )
    }

    suspend fun deleteOld(uid: String, deviceId: String) {
        val cutoff = Timestamp(Date(System.currentTimeMillis() - 24 * 60 * 60 * 1000L))
        val old = commandsCol(uid, deviceId).whereLessThan("createdAt", cutoff).limit(400).get().await()
        if (old.isEmpty) return
        db.runBatch { batch -> old.documents.forEach { batch.delete(it.reference) } }.await()
    }
}
