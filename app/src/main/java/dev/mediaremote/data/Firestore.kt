package dev.mediaremote.data

import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore

internal val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()

internal fun userDoc(uid: String): DocumentReference = db.collection("users").document(uid)

internal fun devicesCol(uid: String): CollectionReference = userDoc(uid).collection("devices")

internal fun commandsCol(uid: String, deviceId: String): CollectionReference =
    devicesCol(uid).document(deviceId).collection("commands")

internal fun stateDoc(uid: String, deviceId: String): DocumentReference =
    devicesCol(uid).document(deviceId).collection("state").document("current")

internal fun iconsDoc(uid: String, deviceId: String): DocumentReference =
    devicesCol(uid).document(deviceId).collection("state").document("icons")

internal fun artworkDoc(uid: String, deviceId: String): DocumentReference =
    devicesCol(uid).document(deviceId).collection("state").document("artwork")
