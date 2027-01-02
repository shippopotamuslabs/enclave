package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room row for one chat's bound CAC session (ENC-388). [daemonUrl] is the
 * normalized MCP URL captured at creation time; [pendingStop] is the
 * tombstone flag set when a stop could not be delivered (chat deleted
 * while the daemon was unreachable) and a worker retry is outstanding.
 * Timestamps are epoch milliseconds.
 */
@Entity(
    tableName = "cac_chat_bindings",
    indices = [
        Index(value = ["pending_stop"]),
    ],
)
data class CacChatBindingEntity(
    @PrimaryKey
    @ColumnInfo(name = "chat_id")
    val chatId: String,
    @ColumnInfo(name = "session_id")
    val sessionId: String,
    @ColumnInfo(name = "daemon_url")
    val daemonUrl: String,
    @ColumnInfo(name = "environment")
    val environment: String,
    @ColumnInfo(name = "project")
    val project: String,
    @ColumnInfo(name = "status")
    val status: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "pending_stop")
    val pendingStop: Boolean = false,
    @ColumnInfo(name = "stop_requested_at")
    val stopRequestedAt: Long? = null,
    /**
     * Workspace path from session.create (ENC-394): folded daemon state
     * carries no workdir, so the binding persists it. Existing rows
     * migrate with an empty default.
     */
    @ColumnInfo(name = "workdir", defaultValue = "''")
    val workdir: String = "",
    /**
     * Outbox placement from session.create (ENC-1466, schema v19): folded
     * daemon state carries neither field, so the binding persists them like
     * [workdir]. Existing rows migrate with empty defaults.
     */
    @ColumnInfo(name = "outbox_dir", defaultValue = "''")
    val outboxDir: String = "",
    @ColumnInfo(name = "outbox_guidance", defaultValue = "''")
    val outboxGuidance: String = "",
    /**
     * Living-document edit context captured at bind time (ENC-1480, schema
     * v21): one stored home per binding that every contract write reads.
     * Nullable; nulls mean a non-edit chat. Existing rows migrate null.
     */
    @ColumnInfo(name = "replaces_item_id")
    val replacesItemId: String? = null,
    @ColumnInfo(name = "current_state_json")
    val currentStateJson: String? = null,
    @ColumnInfo(name = "schema_json")
    val schemaJson: String? = null,
    @ColumnInfo(name = "living_document_title")
    val livingDocumentTitle: String? = null,
)
