package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import androidx.datastore.preferences.core.longPreferencesKey

internal const val LAST_APPLIED_PREFIX = "cloud_sync_last_applied_sequence_"
internal const val FEED_SCHEMA_PREFIX = "cloud_sync_feed_schema_version_"

internal fun lastAppliedSequenceKey(userId: String) = longPreferencesKey("$LAST_APPLIED_PREFIX$userId")

internal fun feedSchemaVersionKey(userId: String) = longPreferencesKey("$FEED_SCHEMA_PREFIX$userId")
