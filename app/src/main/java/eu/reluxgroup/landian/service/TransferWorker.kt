package eu.reluxgroup.landian.service

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import eu.reluxgroup.landian.core.data.db.TransferDirection
import eu.reluxgroup.landian.ipc.CrossProfileBridgeClient

/**
 * WorkManager CoroutineWorker executing file transfers completely off the Main Thread (zero ANRs).
 */
@HiltWorker
class TransferWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val bridgeClient: CrossProfileBridgeClient,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val sourcePath = inputData.getString(KEY_SOURCE_PATH) ?: return Result.failure()
        val targetDir = inputData.getString(KEY_TARGET_DIR).orEmpty()
        val directionName = inputData.getString(KEY_DIRECTION) ?: TransferDirection.PERSONAL_TO_WORK.name
        val isMove = inputData.getBoolean(KEY_IS_MOVE, false)
        val direction = runCatching { TransferDirection.valueOf(directionName) }
            .getOrDefault(TransferDirection.PERSONAL_TO_WORK)

        val result = bridgeClient.transferFile(
            sourcePath = sourcePath,
            targetDirPath = targetDir,
            direction = direction,
            isMove = isMove,
            onProgress = { pct ->
                setProgressAsync(workDataOf(KEY_PROGRESS to (pct * 100).toInt()))
            },
        )
        return if (result.isSuccess) {
            Result.success(workDataOf(KEY_RESULT_PATH to (result.getOrNull()?.targetPath ?: "")))
        } else {
            Result.failure(workDataOf(KEY_ERROR to (result.exceptionOrNull()?.message ?: "Transfer failed")))
        }
    }

    companion object {
        const val KEY_SOURCE_PATH = "source_path"
        const val KEY_TARGET_DIR = "target_dir"
        const val KEY_DIRECTION = "direction"
        const val KEY_IS_MOVE = "is_move"
        const val KEY_PROGRESS = "progress"
        const val KEY_RESULT_PATH = "result_path"
        const val KEY_ERROR = "error"

        fun enqueue(
            context: Context,
            sourcePath: String,
            targetDir: String = "",
            direction: TransferDirection = TransferDirection.PERSONAL_TO_WORK,
            isMove: Boolean = false,
        ) {
            val data: Data = workDataOf(
                KEY_SOURCE_PATH to sourcePath,
                KEY_TARGET_DIR to targetDir,
                KEY_DIRECTION to direction.name,
                KEY_IS_MOVE to isMove,
            )
            val request = OneTimeWorkRequestBuilder<TransferWorker>()
                .setInputData(data)
                .build()
            WorkManager.getInstance(context).enqueue(request)
        }
    }
}
