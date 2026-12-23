package ru.aktime.core.preferences

import androidx.datastore.preferences.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PreferencesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun allOptionsSurviveReopeningAndReset() = runTest {
        val file = folder.root.resolve("test.preferences_pb")
        var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        fun open() = Personalization(PreferenceDataStoreFactory.create(scope = scope) { file })
        val svc = open()
        val options = (Opt.look + Opt.navigation + Opt.today + Opt.schedule + Opt.tasks).filter { it != Opt.theme && it != Opt.dynamic }
        assertEquals(39, options.distinctBy { it.id }.size)
        svc.choose("55716", "ИСПП-31", 2)
        svc.toggleShort("2026-12-17")
        for (opt in options) when (opt) {
            is Flag -> svc.set(opt, !opt.default)
            is Choice -> svc.set(opt,opt.items.firstOrNull { it.first != opt.default }?.first ?: "today")
            is Hidden -> svc.set(opt,setOf("tasks"))
            is Order -> svc.set(opt,"tasks,today")
            is NumberOption -> svc.set(opt,5)
        }
        val before = svc.flow.first()
        options.forEach { assertNotEquals(it.id,it.default,before[it]) }
        scope.coroutineContext.job.cancelAndJoin()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val reopened = open()
        assertEquals(before,reopened.flow.first())
        val backup=reopened.exportSettings()
        reopened.reset(options)
        reopened.importSettings(backup,options)
        assertEquals(before,reopened.flow.first())
        reopened.set(Opt.hidden,setOf("today"))
        assertEquals("schedule",reopened.flow.first()[Opt.start])
        reopened.set(Opt.start,"catalog")
        reopened.set(Opt.catalogTab,false)
        assertEquals("schedule",reopened.flow.first()[Opt.start])
        coroutineScope {
            listOf("review","debts","reader").map { id -> launch { reopened.moduleEnabled(id,false) } }.joinAll()
        }
        reopened.moduleEnabled("debts",true)
        assertEquals(setOf("today","review","reader"),reopened.flow.first()[Opt.hidden])
        reopened.reset(options)
        val reset = reopened.flow.first()
        options.forEach { assertEquals(it.id,it.default,reset[it]) }
        assertEquals("55716",reset.group)
        assertEquals(2,reset.subgroup)
        assertTrue("2026-12-17" in reset.shortDays)
        scope.coroutineContext.job.cancelAndJoin()
    }
}
