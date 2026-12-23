package ru.aktime.feature.thesis

import org.junit.Assert.*
import org.junit.Test
import java.time.*
import ru.aktime.core.model.*
import ru.aktime.core.study.*

class ScenarioTest {
    @Test fun thesisScenario() {
        assertEquals("− Было\n+ Стало",compare("2.3\nБыло","2.3\nСтало"))
        assertEquals("Текст совпадает",compare("Текст","Текст"))
    }
}
