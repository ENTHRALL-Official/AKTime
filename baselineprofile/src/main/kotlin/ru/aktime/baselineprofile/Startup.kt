package ru.aktime.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Startup {
    @get:Rule val profile = BaselineProfileRule()
    @Test fun startupAndSchedule() = profile.collect("ru.aktime.app") {
        pressHome()
        startActivityAndWait()
        device.wait(Until.findObject(By.text("ИИ-63")), 1500)?.click()
        device.wait(Until.findObject(By.textContains("Готово")), 1000)?.click()
        device.wait(Until.findObject(By.text("Месяц")), 4000)?.click()
        device.waitForIdle()
        device.swipe(500, 1200, 500, 500, 25)
    }
}
