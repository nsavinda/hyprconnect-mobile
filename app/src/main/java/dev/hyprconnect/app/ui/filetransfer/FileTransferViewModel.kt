package dev.hyprconnect.app.ui.filetransfer

import android.net.Uri
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.hyprconnect.app.service.FileSender
import javax.inject.Inject

/** Transfers belong to [FileSender], so they outlive this screen. */
@HiltViewModel
class FileTransferViewModel @Inject constructor(
    private val sender: FileSender
) : ViewModel() {
    val transfers = sender.transfers
    val batches = sender.batches
    val activeCount = sender.activeCount
    val overallElapsedMs = sender.overallElapsedMs

    fun sendFile(uri: Uri) = sender.sendFile(uri)
    fun sendFolder(treeUri: Uri) = sender.sendFolder(treeUri)
    fun sendShared(uris: List<Uri>) = sender.sendShared(uris)
    fun cancel(id: String) = sender.cancel(id)
    fun cancelBatch(batchId: String) = sender.cancelBatch(batchId)
    fun clearFinished() = sender.clearFinished()
}
