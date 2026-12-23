package ru.aktime.app

import android.app.Application
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.dsl.module
import ru.aktime.core.common.MoscowClock
import ru.aktime.core.model.*
import ru.aktime.core.data.*
import ru.aktime.core.navigation.Registry
import ru.aktime.core.network.Arcotel
import ru.aktime.core.preferences.*

class AkApplication : Application(), SyncHost, androidx.work.Configuration.Provider {
    override val workManagerConfiguration by lazy { androidx.work.Configuration.Builder().build() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    override val repository by lazy { LocalRepository.create(this, Arcotel()) }
    override val preferences by lazy { Personalization(akPreferences) }
    val registry = Registry(installed)
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@AkApplication)
            modules(module {
                single<Workbook> { repository }
                single<ScheduleRepository> { repository }
                single<CollegeClock> { MoscowClock }
                single { preferences }
            } + installed.map { it.koinModule })
        }
        scope.launch { repository.initialize() }
        SyncWorker.schedule(this)
        scope.launch { preferences.flow.collect { ModuleWorker.update(this@AkApplication,it) } }
        scope.launch {
            preferences.flow.map { it.group }.distinctUntilChanged().filter { it.isNotBlank() }.collect {
                SyncWorker.onSelection(this@AkApplication)
            }
        }
        scope.launch {
            preferences.flow.map { it[Opt.hidden] }.distinctUntilChanged().collect { hidden ->
                installed.forEach { it.onAvailability(this@AkApplication, it.isRequired || it.id !in hidden) }
            }
        }
    }
}
