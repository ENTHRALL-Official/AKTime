package ru.aktime.core.navigation

data class HomeScreenWidgetInfo(
    val widgetId: Int,
    val day: String,
    val theme: String,
    val accent: String,
    val opacity: Int,
    val highlight: Boolean,
    val teacher: Boolean,
    val endTime: Boolean
)

data class HomeScreenWidgetPatch(
    val day: String? = null,
    val theme: String? = null,
    val accent: String? = null,
    val opacity: Int? = null,
    val highlight: Boolean? = null,
    val teacher: Boolean? = null,
    val endTime: Boolean? = null
)

interface WidgetController {
    fun listWidgets(): List<HomeScreenWidgetInfo>
    fun updateWidget(widgetId: Int, patch: HomeScreenWidgetPatch): Boolean
    fun requestPinWidget(day: String, patch: HomeScreenWidgetPatch = HomeScreenWidgetPatch()): Boolean
}

data class AppUpdateInfo(
    val state: String,
    val latestVersion: String? = null,
    val percent: Int? = null,
    val error: String? = null
)

interface UpdateStatusSource {
    fun current(): AppUpdateInfo
    fun triggerCheck()
}
