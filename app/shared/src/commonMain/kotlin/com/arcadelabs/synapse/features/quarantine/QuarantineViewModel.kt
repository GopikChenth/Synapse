package com.arcadelabs.synapse.features.quarantine

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arcadelabs.synapse.core.domain.models.CoreDeletionRecovery
import com.arcadelabs.synapse.core.domain.models.CoreDiffResponse
import com.arcadelabs.synapse.core.domain.models.CoreQuarantineConflict
import com.arcadelabs.synapse.core.domain.models.CoreResolveAction
import com.arcadelabs.synapse.core.domain.models.CoreResolveRequest
import com.arcadelabs.synapse.core.network.SynapseApiClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.*

class ConflictIndex(entries: List<CoreQuarantineConflict>) {
    val groups = entries.asSequence().filter { !it.isTerminal && it.status == "PENDING" }
        .groupBy { it.folderId to it.relativePath }.values.toList()
    val folders = groups.groupBy { it.first().folderId }.mapValues { FolderReview(it.value) }
}

class FolderReview(val files: List<List<CoreQuarantineConflict>>) {
    val deletions = files.filter { it.size == 1 && it.first().localDeleted != it.first().remoteDeleted }
    val writes = files.filter { it.size == 1 && !it.first().localDeleted && !it.first().remoteDeleted }
    val manual = files.filter { it.size > 1 || (it.first().localDeleted && it.first().remoteDeleted) }

    fun deletionActions(accept: Boolean) = deletions.map { it.single() }.groupBy(
        { if (it.localDeleted == accept) CoreResolveAction.ACCEPT_LOCAL else CoreResolveAction.ACCEPT_REMOTE },
        { it.conflictId }
    )
}

data class QuarantineUiState(
    val policies: Map<String, String> = emptyMap(),
    val index: ConflictIndex = ConflictIndex(emptyList()),
    val recoveries: List<CoreDeletionRecovery> = emptyList(),
    val selectedConflictId: String? = null,
    val selectedDiff: CoreDiffResponse? = null,
    val isLoading: Boolean = false,
    val isDiffLoading: Boolean = false,
    val error: String? = null,
    val successMessage: String? = null
)

class QuarantineViewModel(
    private val apiClient: SynapseApiClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(QuarantineUiState())
    val uiState: StateFlow<QuarantineUiState> = _uiState.asStateFlow()

    fun loadConflicts() {
        if (!_uiState.value.isLoading) refresh()
    }

    private fun refresh(message: String? = null, failure: String? = null) {
        _uiState.value = QuarantineUiState(isLoading = true, successMessage = message, error = failure)
        viewModelScope.launch {
            try {
                val (index, policies, recoveries) = withContext(Dispatchers.Default) {
                    val conflicts = async { ConflictIndex(apiClient.getConflicts()) }
                    val deleted = async { apiClient.getDeletionRecoveries() }
                    val choices = try { apiClient.conflictPolicies() }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { emptyMap() }
                    Triple(conflicts.await(), choices, deleted.await())
                }
                _uiState.value = _uiState.value.copy(
                    policies = policies,
                    index = index,
                    recoveries = recoveries,
                    isLoading = false
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = listOfNotNull(failure, e.message ?: "Failed to load conflicts").joinToString(" ")
                )
            }
        }
    }

    fun applyReview(folder: String, review: FolderReview, acceptDeletes: Boolean?, write: CoreResolveAction?, save: Boolean) {
        val state = _uiState.value
        if (state.isLoading || state.index.folders[folder] !== review) return
        val total = (if (acceptDeletes != null) review.deletions.size else 0) +
            (if (write != null) review.writes.size else 0)
        if (total == 0) return
        _uiState.value = state.copy(isLoading = true, error = null, successMessage = null)
        viewModelScope.launch {
            var resolved = 0
            try {
                if (acceptDeletes != null) {
                    for ((action, ids) in review.deletionActions(acceptDeletes)) {
                        for (batch in ids.chunked(50)) {
                            resolved += apiClient.resolveFolderConflicts(folder, batch, action, deletionGroup = true)
                        }
                    }
                }
                if (write != null) {
                    for (batch in review.writes.map { it.single().conflictId }.chunked(50)) {
                        resolved += apiClient.resolveFolderConflicts(folder, batch, write)
                    }
                    if (save) apiClient.setConflictPolicy(folder, write.name)
                }
                refresh("Resolved $resolved of $total." +
                    (if (resolved < total) " Skipped files need review. Check that Core is updated." else "") +
                    (if (save && write != null) " Write default saved." else ""))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                refresh(failure = "Confirmed $resolved resolutions. ${e.message.orEmpty()}")
            }
        }
    }

    fun setDefault(folder: String, policy: String) {
        if (_uiState.value.isLoading) return
        _uiState.value = _uiState.value.copy(isLoading = true)
        viewModelScope.launch {
            try {
                apiClient.setConflictPolicy(folder, policy)
                refresh("Folder default saved")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { refresh(failure = e.message ?: "Could not save default") }
        }
    }

    fun undoDeletion(id: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, successMessage = null)
            try {
                apiClient.undoDeletion(id)
                _uiState.value = _uiState.value.copy(successMessage = "File restored")
                refresh(_uiState.value.successMessage)
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = e.message ?: "Failed to restore file"
                )
            }
        }
    }

    fun inspectDiff(conflictId: String) {
        if (_uiState.value.selectedConflictId == conflictId && _uiState.value.selectedDiff != null) {
            // Toggle off if already opened
            _uiState.value = _uiState.value.copy(
                selectedConflictId = null,
                selectedDiff = null
            )
            return
        }

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                selectedConflictId = conflictId,
                selectedDiff = null,
                isDiffLoading = true,
                error = null
            )
            try {
                val diff = apiClient.getConflictDiff(conflictId)
                if (_uiState.value.selectedConflictId != conflictId) return@launch
                _uiState.value = _uiState.value.copy(
                    selectedDiff = diff,
                    isDiffLoading = false
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isDiffLoading = false,
                    error = e.message ?: "Failed to inspect diff for conflict $conflictId"
                )
            }
        }
    }

    fun resolve(conflictId: String, action: CoreResolveAction, customContent: String? = null) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                val req = CoreResolveRequest(action = action, mergedContent = customContent)
                val success = apiClient.resolveConflict(conflictId, req)
                if (success) {
                    _uiState.value = _uiState.value.copy(
                        successMessage = if (action == CoreResolveAction.KEEP_BOTH) {
                            "Kept the other version in Quarantine"
                        } else {
                            "Conflict resolved"
                        },
                        selectedConflictId = null,
                        selectedDiff = null
                    )
                    refresh(_uiState.value.successMessage)
                } else {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = "Server could not resolve conflict $conflictId"
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = e.message ?: "Failed to resolve conflict"
                )
            }
        }
    }

    fun ignore(conflictId: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                val success = apiClient.ignoreConflict(conflictId)
                if (success) {
                    _uiState.value = _uiState.value.copy(
                        successMessage = "Ignored conflict $conflictId",
                        selectedConflictId = null,
                        selectedDiff = null
                    )
                    refresh(_uiState.value.successMessage)
                } else {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = "Server could not ignore conflict $conflictId"
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = e.message ?: "Failed to ignore conflict"
                )
            }
        }
    }

    fun clearFeedback() {
        _uiState.value = _uiState.value.copy(error = null, successMessage = null)
    }
}
