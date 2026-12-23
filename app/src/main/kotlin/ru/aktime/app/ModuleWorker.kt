package ru.aktime.app

import android.app.*
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.work.*
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import ru.aktime.core.common.MoscowClock
import ru.aktime.core.model.*
import ru.aktime.core.navigation.*
import ru.aktime.core.preferences.*

internal fun quiet(hour:Int,from:Int,until:Int) =
    if(from<=until) hour in from until until else hour>=from || hour<until

class ModuleWorker(context:Context, params:WorkerParameters):CoroutineWorker(context,params) {
    override suspend fun doWork():Result {
        val app=applicationContext as AkApplication
        val p=app.preferences.flow.first()
        val now=MoscowClock.now()
        val active=app.registry.enabled(p).filterIsInstance<ModuleFeature>()
        val jobs=active.filter { p[it.background] }.map { it.id }.toSet()
        val repo=app.repository
        if("changes" in jobs && p.group.isNotEmpty() && now.hour>=p[ru.aktime.feature.changes.checkAt]) {
            val mark="${p.group}/${now.toLocalDate()}"
            if(repo.notes.first().none { it.module=="morning" && it.id==mark }) {
                val monday=now.toLocalDate().monday()
                if(repo.refresh(p.group,listOf(monday,monday.plusWeeks(1)),true))
                    repo.put(Note("morning",mark,"Проверено"))
            }
        }
        val manager=app.getSystemService(NotificationManager::class.java)
        val silent=quiet(now.hour,p[Opt.quietStart],p[Opt.quietEnd])
        val notes=repo.notes.first()
        for(f in active.filter { p[it.notices] || p[it.background] }) {
            val last=notes.firstOrNull { it.module=="alerts" && it.id==f.id }
            val events=notes.filter { it.module==f.id && it.forStudent(p.group,p.subgroup) &&
                it["done"]!="true" && it["date"].let { d->d.isBlank() || d>=now.toLocalDate().toString() } }
            val revisions=events.map { it.updated }
            if(p[f.background] && f.id!="changes") {
                val stamp=notes.find { it.module=="digest" && it.id==f.id }
                val summary=mapOf("date" to now.toLocalDate().toString(),"count" to revisions.size.toString(),
                    "today" to events.count { it["date"]==now.toLocalDate().toString() }.toString())
                if(stamp?.fields!=summary) repo.put(Note("digest",f.id,f.title,summary))
            }
            if(!p[f.notices] || !manager.areNotificationsEnabled()) continue
            if(revisions.isEmpty()) { manager.cancel(f.id,1);continue }
            if(silent) continue
            val latest=revisions.max()
            val count=revisions.count { it>(last?.updated ?: 0L) }
            if(count==0) continue
            val channel="module."+f.id
            manager.createNotificationChannel(NotificationChannel(channel,f.title,NotificationManager.IMPORTANCE_DEFAULT))
            val open=Intent(app,MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse("aktime://modules/"+f.id))
            val link=PendingIntent.getActivity(app,0,open,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val notice=Notification.Builder(app,channel)
                .setContentTitle(f.title).setContentText("Обновлений · $count")
                .setSmallIcon(ru.aktime.core.designsystem.R.drawable.ic_school)
                .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(link).build()
            if(android.os.Build.VERSION.SDK_INT>=33 && app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=
                android.content.pm.PackageManager.PERMISSION_GRANTED) break
            manager.notify(f.id,1,notice)
            repo.put(Note("alerts",f.id,f.title,updated=latest))
        }
        return Result.success()
    }

    companion object {
        fun update(app:AkApplication,settings:Profile) {
            val wm=WorkManager.getInstance(app)
            val manager=app.getSystemService(NotificationManager::class.java)
            val enabled=app.registry.enabled(settings)
            val jobs=app.registry.modules.filter { f ->
                if(f !in enabled || !settings[f.notices]) manager.cancel(f.id,1)
                f in enabled && (settings[f.background] || settings[f.notices])
            }
            if(jobs.isEmpty()) wm.cancelUniqueWork("optionalModules")
            else wm.enqueueUniquePeriodicWork("optionalModules",ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ModuleWorker>(1,TimeUnit.HOURS).build())
        }
    }
}
