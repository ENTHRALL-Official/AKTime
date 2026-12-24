package ru.aktime.app

import org.junit.Assert.*
import org.junit.Test
import androidx.datastore.preferences.core.*
import ru.aktime.core.preferences.*
import ru.aktime.core.navigation.Registry
import ru.aktime.core.model.Note
import java.time.LocalDateTime

class RegistryTest {
    @Test fun discoverHideRestore() {
        val registry = Registry(installed)
        assertTrue(registry.all.map { it.id }.containsAll(listOf("today","schedule","settings","onboarding","tasks")))
        val p = Profile(preferencesOf(stringSetPreferencesKey("nav.hidden") to setOf("schedule","tasks","settings"),
            stringPreferencesKey("nav.start") to "tasks"))
        assertEquals("schedule",registry.start(p).id)
        assertTrue(registry.visible(p).any { it.id == "settings" })
        assertFalse(registry.home(p).any { it.id.startsWith("tasks.") })
        assertTrue(registry.home(Profile()).any { it.id == "tasks.upcoming" })
    }

    @Test fun moduleDiscoveryAndWidgets() {
        val registry=Registry(installed)
        assertEquals(17,registry.modules.size)
        assertTrue(registry.modules.single { it.id == "widgets" }.widgets.isEmpty())
        assertTrue(registry.all.none { it.id in setOf("board","teamwork","helpdesk","inbox") })
        assertEquals(listOf("schedule", "settings"), registry.visible(Profile()).map { it.id })
        val all=mutablePreferencesOf()
        registry.modules.forEach { m ->
            all[stringPreferencesKey(m.size.id)]="small"
            assertFalse(m.isRequired)
        }
        registry.modules.forEach { m ->
            val id=m.widgets.singleOrNull()?.id ?: return@forEach
            val key=stringSetPreferencesKey("nav.hidden")
            all[key]=emptySet()
            assertTrue(registry.home(Profile(all)).any { it.id==id })
            all[key]=setOf(m.id)
            assertFalse(registry.home(Profile(all)).any { it.id==id })
            all[key]=emptySet()
            all[stringPreferencesKey("today.order")]=id
            assertEquals(id,registry.home(Profile(all)).first().id)
            all[stringSetPreferencesKey("today.hidden")]=setOf(id)
            assertFalse(registry.home(Profile(all)).any { it.id==id })
            all[stringSetPreferencesKey("today.hidden")]=emptySet()
        }
        assertTrue(runCatching { Registry(installed+installed.first()) }.isFailure)
        all[stringSetPreferencesKey("today.hidden")]=registry.widgets.map { it.id }.toSet()
        assertTrue(registry.home(Profile(all)).isEmpty())
    }
    @Test fun defaultStyleAndExplicitNavigationChoices() {
        val registry = Registry(installed)
        assertEquals("glass", Profile()[Opt.preset])
        val saved = Profile(preferencesOf(
            stringPreferencesKey("nav.pins") to "tasks,catalog",
            stringPreferencesKey("look.preset") to "classic"
        ))
        assertEquals("classic", saved[Opt.preset])
        assertEquals(setOf("schedule", "settings", "tasks", "catalog"), registry.visible(saved).map { it.id }.toSet())
        assertTrue(registry.enabled(Profile()).any { it.id == "today" })
    }
    @Test fun detailedTourTargetsAllModulesWithDisabledModuleInCatalog() {
        val registry = Registry(installed)
        val enabled = registry.available.map { it.id }.toSet() - "exams"
        val steps = tourSteps(DetailedTour, registry, enabled)
        assertEquals("tab/schedule", steps.first().anchor)
        assertTrue(steps.any { it.anchor == "catalog/row/exams" && it.screen == ru.aktime.core.navigation.CatalogKey })
        assertEquals(registry.modules.size, steps.count { it.anchor.startsWith("module/") || it.anchor.startsWith("catalog/row/") })
        assertTrue(tourSteps(SimpleTour, registry, enabled).none { it.anchor == "tab/tasks" })
    }
    @Test fun hiddenCatalogIsStillReachableFromSettingsAndDoesNotUseAPin() {
        val registry = Registry(installed)
        val data = mutablePreferencesOf(
            booleanPreferencesKey("nav.catalog") to false,
            stringPreferencesKey("nav.start") to "catalog",
            stringPreferencesKey("nav.pins") to "catalog,today,tasks,commute"
        )
        val p = Profile(data)
        assertEquals("schedule",registry.start(p).id)
        assertEquals(setOf("today","schedule","tasks","settings","commute"),registry.visible(p).map { it.id }.toSet())
        assertTrue(registry.enabled(p).any { it.id=="catalog" })
        registry.modules.forEach { m ->
            data[stringSetPreferencesKey("nav.hidden")] = setOf(m.id)
            val hidden = Profile(data)
            assertFalse(m in registry.catalog(hidden))
            assertFalse(m in registry.visible(hidden))
            assertTrue(m.widgets.none { it in registry.enabledWidgets(hidden) })
            assertTrue(m in registry.available)
        }
        data[stringSetPreferencesKey("nav.hidden")] = emptySet()
        assertTrue(registry.catalog(Profile(data)).containsAll(registry.modules))
    }
    @Test fun overnightQuietHours() {
        assertTrue(quiet(23,22,8))
        assertTrue(quiet(0,22,8))
        assertFalse(quiet(8,22,8))
        assertFalse(quiet(13,22,8))
        assertTrue(quiet(13,12,15))
        assertFalse(quiet(12,12,12))
    }

    @Test fun moduleRemindersFollowTheScheduleAndRetryTime() {
        val now=LocalDateTime.parse("2026-12-17T10:00")
        fun due(module:String,vararg fields:Pair<String,String>) =
            isModuleReminderDue(Note(module,"id","",mapOf(*fields)),now)

        assertFalse(due("planner","date" to "2026-12-18"))
        assertTrue(due("planner","date" to "2026-12-17"))
        assertTrue(due("exams","date" to "2026-12-19"))
        assertFalse(due("exams","date" to "2026-12-20"))
        assertTrue(due("review","date" to "2026-12-16"))
        assertFalse(due("review","date" to "2026-12-16","last" to "2026-12-17"))
        assertFalse(due("review","date" to "2026-12-18","again" to "2026-12-17T10:10"))
        assertTrue(due("review","date" to "2026-12-18","again" to "2026-12-17T09:55"))
    }
}
