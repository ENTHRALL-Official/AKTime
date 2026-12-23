package ru.aktime.feature.schedule

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import ru.aktime.core.model.*
import ru.aktime.core.preferences.*
import java.time.*

@OptIn(ExperimentalCoroutinesApi::class)
class StateTest {
    @get:Rule val files = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()
    @Before fun before() { Dispatchers.setMain(dispatcher) }
    @After fun after() { Dispatchers.resetMain() }

    @Test fun calendarReturnAndMidnight() = runTest(dispatcher) {
        val now = MutableStateFlow(LocalDateTime.parse("2026-12-31T23:59"))
        val clock = object : CollegeClock {
            override fun now() = now.value
            override val minutes = now.asStateFlow()
        }
        val requests = mutableListOf<List<LocalDate>>()
        val repo = object : ScheduleRepository {
            override val groups = flowOf(emptyList<CatalogItem>())
            override val tasks = flowOf(emptyList<Assignment>())
            override fun weeks(group:String,start:LocalDate,end:LocalDate) = flowOf(emptyList<Week>())
            override suspend fun refresh(group:String,mondays:List<LocalDate>,force:Boolean):Boolean {
                requests.add(mondays)
                return false
            }
            override suspend fun refreshCatalog() = false
            override suspend fun save(task:Assignment) = Unit
            override suspend fun remove(task:Assignment) = Unit
        }
        val prefs = Personalization(PreferenceDataStoreFactory.create(scope = backgroundScope) { files.root.resolve("vm.preferences_pb") })
        prefs.choose("1","A",0)
        val state = SavedStateHandle()
        val vm = ScheduleVm(repo,prefs,clock,state)
        withTimeout(3000) { vm.selection.filterNotNull().first() }
        runCurrent()
        now.value = now.value.plusMinutes(1)
        runCurrent()
        assertEquals(LocalDate.of(2027,1,1),vm.selection.value!!.day)
        val month = YearMonth.of(2027,5)
        vm.month(month)
        runCurrent()
        assertEquals(6,requests.last().size)
        assertTrue(vm.status.value.failed)
        vm.day(month.atDay(3),null,month)
        assertEquals(month,vm.selection.value!!.returnMonth)
        assertEquals("2027-05-03",state.get<String>("day"))
        vm.month(month)
        assertEquals(month.atDay(3),vm.selection.value!!.day)
        vm.viewModelScope.cancel()

        requests.clear()
        val requested=LocalDate.of(2027,2,5)
        val linked=ScheduleVm(repo,prefs,clock,SavedStateHandle(),requestedDay=requested.toString())
        withTimeout(3000) { linked.selection.filterNotNull().first() }
        runCurrent()
        assertEquals(requested,linked.selection.value?.day)
        assertEquals(listOf(listOf(requested.monday())),requests)
        linked.viewModelScope.cancel()
    }
}
