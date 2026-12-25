package dev.hyprconnect.app.domain.model

/** A file on its way to the desktop. */
data class FileTransfer(
    val id: String,
    val name: String,
    val size: Long,
    val progress: Float = 0f,
    val speed: Long = 0L,
    /** Shown to the user; [state] is what counts. */
    val status: String,
    val state: State = State.ACTIVE,
    val batchId: String? = null,
    val batchRoot: String? = null,
    val startMs: Long? = null,
    val endMs: Long? = null
) {
    enum class State { ACTIVE, DONE, FAILED, CANCELED }

    val isActive: Boolean get() = state == State.ACTIVE
}

/** The files of one folder that is being sent. */
data class FolderBatch(
    val id: String,
    val rootName: String,
    val totalFiles: Int,
    val completedFiles: Int,
    val totalSize: Long,
    val transferredBytes: Long,
    val activeSpeed: Long,
    val active: Boolean,
    val startMs: Long? = null,
    val endMs: Long? = null
)
