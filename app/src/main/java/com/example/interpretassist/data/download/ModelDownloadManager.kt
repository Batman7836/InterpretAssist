package com.example.interpretassist.data.download

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.interpretassist.data.models.ModelStorageManager
import com.example.interpretassist.domain.model.ModelInstallStatus
import com.example.interpretassist.domain.model.ModelPackId
import com.example.interpretassist.domain.model.ModelPackState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach

class ModelDownloadManager(
    context: Context,
    private val storageManager: ModelStorageManager
) {
    private val workManager = WorkManager.getInstance(context.applicationContext)

    fun observeAllPackStates(): Flow<List<ModelPackState>> =
        combine(
            storageManager.diskStates,
            workManager.getWorkInfosByTagFlow(ModelDownloadWorker.WORK_TAG_MODELS)
                .onEach { infos ->
                    if (infos.any { it.state == WorkInfo.State.SUCCEEDED }) {
                        storageManager.refreshDiskStatesSync()
                    }
                }
        ) { diskMap, workInfos ->
            storageManager.catalog.map { spec ->
                val diskState = diskMap[spec.id] ?: ModelPackState(spec = spec)
                val activeInfo = workInfos.firstOrNull { info ->
                    info.tags.contains(tagForPack(spec.id)) && !info.state.isFinished
                }
                val failedInfo = workInfos.firstOrNull { info ->
                    info.tags.contains(tagForPack(spec.id)) && info.state == WorkInfo.State.FAILED
                }

                when {
                    activeInfo != null -> {
                        val stageName = activeInfo.progress.getString(ModelDownloadWorker.KEY_STAGE)
                        val status = when {
                            activeInfo.state == WorkInfo.State.ENQUEUED -> ModelInstallStatus.QUEUED
                            stageName == ModelInstallStatus.EXTRACTING.name -> ModelInstallStatus.EXTRACTING
                            stageName == ModelInstallStatus.VERIFYING.name -> ModelInstallStatus.VERIFYING
                            else -> ModelInstallStatus.DOWNLOADING
                        }
                        val downloaded = activeInfo.progress.getLong(
                            ModelDownloadWorker.KEY_DOWNLOADED_BYTES,
                            0L
                        )
                        val total = activeInfo.progress.getLong(
                            ModelDownloadWorker.KEY_TOTAL_BYTES,
                            spec.expectedBytes
                        )
                        diskState.copy(
                            status = status,
                            downloadedBytes = downloaded,
                            totalBytes = total,
                            errorMessage = null
                        )
                    }
                    !diskState.isInstalled && failedInfo != null -> {
                        diskState.copy(
                            status = ModelInstallStatus.ERROR,
                            errorMessage = failedInfo.outputData.getString(ModelDownloadWorker.KEY_ERROR)
                                ?: "Download failed"
                        )
                    }
                    else -> diskState
                }
            }
        }

    fun enqueueDownload(id: ModelPackId, wifiOnly: Boolean) {
        val spec = storageManager.specFor(id)
        if (!spec.isDownloadSupportedNow) return

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
            )
            .build()

        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(ModelDownloadWorker.KEY_PACK_ID to id.name))
            .addTag(ModelDownloadWorker.WORK_TAG_MODELS)
            .addTag(tagForPack(id))
            .build()

        workManager.enqueueUniqueWork(
            ModelDownloadWorker.uniqueWorkName(id),
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun cancelDownload(id: ModelPackId) {
        workManager.cancelUniqueWork(ModelDownloadWorker.uniqueWorkName(id))
    }

    private fun tagForPack(id: ModelPackId): String = "pack_${id.name}"
}
