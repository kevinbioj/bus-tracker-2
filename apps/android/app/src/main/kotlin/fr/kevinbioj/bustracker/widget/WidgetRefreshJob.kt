package fr.kevinbioj.bustracker.widget

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import fr.kevinbioj.bustracker.BusTrackerApplication

class WidgetRefreshJob : JobService() {
	override fun onStartJob(parameters: JobParameters): Boolean {
		(application as BusTrackerApplication).widgets.retry(parameters.jobId).invokeOnCompletion { jobFinished(parameters, false) }
		return true
	}

	override fun onStopJob(parameters: JobParameters): Boolean = false

	companion object {
		fun schedule(context: Context, id: Int) {
			val job = JobInfo.Builder(id, ComponentName(context, WidgetRefreshJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) job.setExpedited(true)
			context.getSystemService(JobScheduler::class.java).schedule(job.build())
		}
	}
}
