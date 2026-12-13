package com.mdm.agent.sync

import android.app.job.JobParameters
import android.app.job.JobService
import com.mdm.agent.storage.SecureStorage

class DeviceSyncJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (!SecureStorage(this).hasEnrollment()) {
            DeviceSyncManager.cancelScheduled(applicationContext)
            return false
        }
        DeviceSyncManager.runFromJob(applicationContext) {
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true
}
