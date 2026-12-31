package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import android.annotation.SuppressLint
import com.google.firebase.Timestamp
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.GeoPoint
import com.google.firebase.firestore.model.Document
import com.google.firebase.firestore.model.DocumentKey
import com.google.firebase.firestore.model.MutableDocument
import com.google.firebase.firestore.model.ObjectValue
import com.google.firebase.firestore.model.SnapshotVersion
import com.google.firestore.v1.ArrayValue
import com.google.firestore.v1.MapValue
import com.google.firestore.v1.Value
import com.google.protobuf.ByteString
import com.google.protobuf.NullValue
import com.google.type.LatLng
import java.util.Date

/**
 * Builds a real [DocumentSnapshot] from an in-memory map (ENC-1387).
 *
 * Sync-apply hydrates v2 docs to plaintext locally and must decode the hydrated
 * map through the existing `DocumentSnapshot` mappers without writing the
 * hydrated values back to Firestore. The SDK exposes no public factory, so this
 * uses the public model builders plus the package-private
 * `DocumentSnapshot.fromDocument` via reflection. A factory test pins this
 * against the SDK version in `gradle/libs.versions.toml`; an SDK bump that
 * breaks it fails that test instead of silently mis-decoding. The
 * `RestrictedApi` suppression is deliberate; the library-group restricted
 * builders have no public factory alternative and `MapDocumentSnapshotFactoryTest`
 * pins this path against the resolved SDK (ENC-1387).
 */
internal object MapDocumentSnapshotFactory {
    private val fromDocumentMethod by lazy {
        DocumentSnapshot::class.java.getDeclaredMethod(
            "fromDocument",
            FirebaseFirestore::class.java,
            Document::class.java,
            Boolean::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType,
        ).apply { isAccessible = true }
    }

    @SuppressLint("RestrictedApi")
    fun create(
        firestore: FirebaseFirestore,
        path: String,
        data: Map<String, Any?>,
    ): DocumentSnapshot {
        val fields = data.mapValues { (_, value) -> value.toFirestoreValue(path) }
        val document =
            MutableDocument.newFoundDocument(
                DocumentKey.fromPathString(path),
                SnapshotVersion.NONE,
                ObjectValue.fromMap(fields),
            )
        return fromDocumentMethod.invoke(null, firestore, document, false, false) as DocumentSnapshot
    }

    private fun Any?.toFirestoreValue(path: String): Value =
        when (this) {
            null -> Value.newBuilder().setNullValue(NullValue.NULL_VALUE).build()
            is String -> Value.newBuilder().setStringValue(this).build()
            is Boolean -> Value.newBuilder().setBooleanValue(this).build()
            is Number -> numberValue(this, path)
            is Timestamp -> timestampValue(this)
            is Date -> Timestamp(this).toFirestoreValue(path)
            is Blob -> bytesValue(toBytes())
            is ByteArray -> bytesValue(this)
            is GeoPoint -> geoPointValue(this)
            is Map<*, *> -> mapValue(this, path)
            is List<*> -> listValue(this, path)
            else -> throw IllegalArgumentException("Unsupported snapshot value type ${this::class.qualifiedName} at $path")
        }

    private fun numberValue(
        number: Number,
        path: String,
    ): Value =
        when (number) {
            is Int -> Value.newBuilder().setIntegerValue(number.toLong()).build()
            is Long -> Value.newBuilder().setIntegerValue(number).build()
            is Double -> Value.newBuilder().setDoubleValue(number).build()
            is Float -> Value.newBuilder().setDoubleValue(number.toDouble()).build()
            else -> throw IllegalArgumentException("Unsupported snapshot number type ${number::class.qualifiedName} at $path")
        }

    private fun bytesValue(bytes: ByteArray): Value =
        Value.newBuilder().setBytesValue(ByteString.copyFrom(bytes)).build()

    private fun timestampValue(timestamp: Timestamp): Value =
        Value
            .newBuilder()
            .setTimestampValue(
                com.google.protobuf.Timestamp
                    .newBuilder()
                    .setSeconds(timestamp.seconds)
                    .setNanos(timestamp.nanoseconds)
                    .build(),
            ).build()

    private fun geoPointValue(point: GeoPoint): Value {
        val latLng =
            LatLng
                .newBuilder()
                .setLatitude(point.latitude)
                .setLongitude(point.longitude)
                .build()
        return Value.newBuilder().setGeoPointValue(latLng).build()
    }

    private fun mapValue(
        map: Map<*, *>,
        path: String,
    ): Value {
        val builder = MapValue.newBuilder()
        map.forEach { (key, nested) -> builder.putFields(key.toString(), nested.toFirestoreValue(path)) }
        return Value.newBuilder().setMapValue(builder.build()).build()
    }

    private fun listValue(
        list: List<*>,
        path: String,
    ): Value {
        val builder = ArrayValue.newBuilder()
        list.forEach { builder.addValues(it.toFirestoreValue(path)) }
        return Value.newBuilder().setArrayValue(builder.build()).build()
    }
}
