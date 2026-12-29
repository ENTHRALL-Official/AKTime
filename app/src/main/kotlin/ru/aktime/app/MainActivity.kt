package ru.aktime.app

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.WindowInsetsRulers
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import ru.aktime.core.preferences.*
import ru.aktime.core.model.*
import java.time.*
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.lazy.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import androidx.navigation3.runtime.NavKey
import org.koin.androidx.compose.koinViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import org.koin.dsl.navigation3.navigation
import ru.aktime.core.designsystem.*
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.navigation.*
import android.os.Bundle
import android.os.Build
import android.content.Context
import android.content.Intent
import android.content.ActivityNotFoundException
import android.net.Uri
import android.provider.Settings
import androidx.compose.ui.graphics.luminance
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.*
import androidx.navigation3.ui.NavDisplay
import org.koin.compose.navigation3.koinEntryProvider

private val GlassBarMargin = 10.dp
private val GlassBarContentPadding = 4.dp


class MainActivity : ComponentActivity() {
    private var request by mutableStateOf<NavKey?>(null)
    private val updates by lazy { ViewModelProvider(this)[AppUpdates::class.java] }
    private val allowUpdates = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val ready = updates.status.value as? UpdateStatus.Ready
        if (ready != null && packageManager.canRequestPackageInstalls()) installUpdate(ready)
    }

    private fun installUpdate(ready: UpdateStatus.Ready) {
        updates.installerRequested(ready)
        if (!ready.apk.isFile) {
            updates.installationUnavailable(ready)
            return
        }
        try {
            if (packageManager.canRequestPackageInstalls()) startActivity(updateInstallIntent(this, ready.apk))
            else allowUpdates.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", packageName, null)))
        } catch (_: ActivityNotFoundException) {
            updates.installationUnavailable(ready)
        } catch (_: SecurityException) {
            updates.installationUnavailable(ready)
        }
    }

    private fun destination(i: Intent): NavKey? = when(i.action) {
        Intent.ACTION_VIEW -> i.data?.takeIf { it.scheme=="aktime" }?.let { uri ->
            val id = uri.pathSegments.firstOrNull().orEmpty().take(100)
            when (uri.host) {
                "guide" -> GuideKey(questionId=id)
                "modules" -> if(id.isEmpty()) CatalogKey else ModuleKey(id)
                "schedule" -> runCatching { LocalDate.parse(id) }.getOrNull()
                    ?.takeIf { it.year in 1..9999 }?.let { ScheduleDayKey(it.toString()) }
                else -> null
            }
        }
        else -> null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        request = destination(intent)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if(savedInstanceState==null) request=destination(intent)
        val app = application as AkApplication
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                launch {
                    while (true) {
                        updates.check()
                        delay(60_000)
                    }
                }
                launch {
                    AppUpdateBridge.checkRequests.drop(1).collect { updates.check(force = true) }
                }
                updates.status.collect { status ->
                    if (status is UpdateStatus.Ready && status.openInstaller) installUpdate(status)
                }
            }
        }
        setContent {
            val state by app.preferences.flow.collectAsStateWithLifecycle(null)
            val profile = state ?: return@setContent
            AkTheme(profile) {
                val dark = MaterialTheme.colorScheme.background.luminance() < .5f
                SideEffect {
                    val controller = androidx.core.view.WindowCompat.getInsetsController(window,window.decorView)
                    controller.isAppearanceLightStatusBars = !dark
                    controller.isAppearanceLightNavigationBars = !dark
                }
                CompositionLocalProvider(LocalRegistry provides app.registry) {
                    val updateStatus by updates.status.collectAsStateWithLifecycle()
                    key(profile.group.isBlank()) {
                        Root(profile, app.registry, request, { request = null }) {
                            val status = updateStatus ?: return@Root
                            UpdateBanner(status, updates::dismiss, updates::download, ::installUpdate,
                                Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                                    .padding(horizontal = 12.dp, vertical = 8.dp).widthIn(max = 400.dp).fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Root(p: Profile, registry: Registry, request:NavKey?, consume:()->Unit, updateBanner: @Composable () -> Unit) {
    val onboarding = p.group.isBlank()
    val normalTabs = registry.visible(p)
    val start = if (onboarding) registry.all.first { it.id == "onboarding" } else registry.start(p)
    val schedule = registry.tabs.first { it.id == "schedule" }.root
    val normalStack = rememberNavBackStack(start.root)
    val tourStack = rememberNavBackStack(schedule)
    val context = LocalContext.current
    val tourPreferences = remember(context) { context.getSharedPreferences("app_tour", Context.MODE_PRIVATE) }
    val offeredKey = "automatic_offer_shown"
    var choosingTour by rememberSaveable { mutableStateOf(!onboarding && !tourPreferences.getBoolean(offeredKey, false)) }
    var manualChooser by rememberSaveable { mutableStateOf(false) }
    var tourMode by rememberSaveable { mutableStateOf("") }
    var tourIndex by rememberSaveable { mutableIntStateOf(0) }
    val finishTour = {
        tourMode = ""
        tourIndex = 0
        choosingTour = false
        manualChooser = false
    }
    val enabledIds = registry.enabled(p).map { it.id }.toSet()
    val steps = remember(tourMode, registry, enabledIds) {
        if (tourMode.isEmpty()) emptyList() else tourSteps(tourMode, registry, enabledIds)
    }
    val step = steps.getOrNull(tourIndex)
    var targetBounds by remember(step) { mutableStateOf<Rect?>(null) }
    val target = remember(step) { step?.let { TourTarget(it.anchor) { bounds -> targetBounds = bounds } } }
    val stack = if (step == null) normalStack else tourStack
    val nav = remember(stack) { Navigator(stack) }
    val tabs = if (tourMode == DetailedTour) {
        val ids = normalTabs.map { it.id }.toSet() + setOf("tasks", "catalog")
        p.sorted(registry.tabs.filter { it.id in ids }, Opt.tabs) { it.id }.let { ordered ->
            val required = setOf("schedule", "settings", "tasks", "catalog")
            val extra = ordered.firstOrNull { it.id !in required }
            ordered.filter { it.id in required || it == extra }
        }
    } else normalTabs
    LaunchedEffect(choosingTour) {
        if (choosingTour) tourPreferences.edit().putBoolean(offeredKey, true).apply()
    }
    LaunchedEffect(step, nav) {
        if (step != null) nav.select(step.screen)
    }
    val enabledModuleIds = registry.enabled(p).filterIsInstance<ModuleFeature>().map { it.id }.toSet()
    LaunchedEffect(request,onboarding,enabledModuleIds,choosingTour,step != null) {
        if(!onboarding && !choosingTour && step == null && request!=null) {
            if (request !is ModuleKey || request.id in enabledModuleIds) nav.push(request)
            consume()
        }
    }
    val active = stack.lastOrNull()
    val pulse = rememberPulse(p[Opt.haptic] && p[Opt.tap])
    val colors = MaterialTheme.colorScheme
    val rhythm = LocalRhythm.current
    val provider = koinEntryProvider<NavKey>()
    LaunchedEffect(p[Opt.hidden],onboarding,enabledModuleIds,start.root) {
        if (!onboarding) {
            val hidden = (registry.available - registry.enabled(p).toSet()).map { it.root }
            val blocked = normalStack.filter { it in hidden || (it is ModuleKey && it.id !in enabledModuleIds) }
            if (normalStack.firstOrNull() in blocked) {
                normalStack.removeAll { it == start.root }
                normalStack.add(0, start.root)
            }
            normalStack.removeAll { it in blocked }
        }
    }
    val content: @Composable () -> Unit = {
        Scaffold(containerColor = Color.Transparent, contentColor = colors.onBackground,
            contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding), contentAlignment = Alignment.TopCenter) {
                NavDisplay(backStack = stack, onBack = nav::back, entryProvider = provider, entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()
                ), transitionSpec = {
                    fadeIn(tween(rhythm.ms)) togetherWith fadeOut(tween(rhythm.ms))
                }, popTransitionSpec = {
                    fadeIn(tween(rhythm.ms)) togetherWith fadeOut(tween(rhythm.ms))
                })
            }
        }
    }
    val density=LocalDensity.current
    val screenWidth=LocalWindowInfo.current.containerSize.width / density.density
    val glass = p[Opt.preset] == "glass"
    val navigationWidth = screenWidth - if (glass) 2 * (GlassBarMargin + GlassBarContentPadding).value else 0f
    val availableLabelWidth=minOf(80f, navigationWidth / tabs.size.coerceAtLeast(1))
    // Preserve the accessible name when a scaled label would be clipped.
    val iconsOnly=p[Opt.labels]=="none" || density.fontScale>1.35f ||
        availableLabelWidth < 54f * density.fontScale
    val navigationItems: NavigationSuiteScope.() -> Unit = {
            tabs.forEach { feature ->
                val selected = active == feature.root || (active is ScheduleDayKey && feature.id=="schedule") ||
                    (active !is ScheduleDayKey && feature.id=="catalog" && tabs.none { it.root==active })
                item(selected = selected, onClick = {
                    if (!selected) pulse()
                    nav.select(feature.root)
                }, icon = {
                    Box(Modifier.tourAnchor("tab/${feature.id}")) {
                        Glyph(feature.icon, label = if (iconsOnly || (!selected && p[Opt.labels] == "selected")) feature.title else null)
                    }
                },
                    label = if (iconsOnly) null else {
                        { val text = when(feature.id) {
                            "guide" -> "Справка"
                            "catchup" -> "Догнать"
                            "career" -> "Работа"
                            "commute" -> "Дорога"
                            "shifts" -> "Смены"
                            "support" -> "Выплаты"
                            "reader" -> "Чтение"
                            "thesis" -> "Диплом"
                            "debts" -> "Долги"
                            "budget" -> "Бюджет"
                            "planner" -> "План"
                            "contacts" -> "Контакты"
                            "ai" -> "ИИ"
                            else -> feature.title
                        }
                        BasicText(text, maxLines = 1, overflow = if (glass) TextOverflow.Ellipsis else TextOverflow.Clip,
                            autoSize = TextAutoSize.StepBased(10.sp, 12.sp, .5.sp),
                            style = MaterialTheme.typography.labelSmall.copy(color = LocalContentColor.current)) }
                    }, alwaysShowLabel = p[Opt.labels] == "all")
            }
    }
    val openTour = { manualChooser = true; choosingTour = true }
    CompositionLocalProvider(LocalNavigator provides nav, LocalTourTarget provides target,
        LocalOpenTour provides openTour) {
        Box(Modifier.fillMaxSize()) {
            Box(if (step == null) Modifier.fillMaxSize() else Modifier.fillMaxSize().clearAndSetSemantics {}) {
                LiquidGlassHost {
                    if (onboarding) content() else AkNavigation(
                        glass, active is ScheduleDayKey || active == schedule, navigationItems, content
                    )
                    if (!onboarding && !choosingTour && step == null) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) { updateBanner() }
                    }
                }
            }
            if (step != null) {
                BackHandler(onBack = finishTour)
                TourOverlay(step, tourIndex, steps.size,
                    targetBounds.takeIf { active == step.screen },
                    skip = finishTour, next = {
                        if (tourIndex == steps.lastIndex) finishTour() else tourIndex++
                    })
            }
        }
    }
    if (choosingTour) {
        TourChooser(manualChooser, finishTour, start = { mode ->
            Navigator(tourStack).select(schedule)
            tourIndex = 0
            tourMode = mode
            choosingTour = false
        }, reset = {
            tourPreferences.edit().remove(offeredKey).apply()
            finishTour()
        })
    }
}

@Composable
private fun AkNavigation(glass: Boolean, schedule: Boolean, items: NavigationSuiteScope.() -> Unit, content: @Composable () -> Unit) {
    val type = NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfo())
    val isBar = type == NavigationSuiteType.NavigationBar
    val insets = if (isBar) NavigationBarDefaults.windowInsets else NavigationRailDefaults.windowInsets
    val ink = MaterialTheme.colorScheme.onSurface
    val latestContent by rememberUpdatedState(content)
    val screen = remember { movableContentOf { latestContent() } }
    val glassTabs: @Composable () -> Unit = {
        NavigationSuite(modifier = Modifier.padding(horizontal = if (isBar) GlassBarContentPadding else 0.dp),
            layoutType = type, colors = NavigationSuiteDefaults.colors(
                navigationBarContainerColor = Color.Transparent, navigationBarContentColor = ink,
                navigationRailContainerColor = Color.Transparent, navigationRailContentColor = ink
            ), content = items)
    }
    val glassInsets = Modifier.windowInsetsPadding(insets).padding(
        horizontal = if (isBar) GlassBarMargin else 6.dp, vertical = if (isBar) 4.dp else 8.dp
    )
    if (glass && isBar && !LocalProfile.current[Opt.contrast] && Build.VERSION.SDK_INT >= 31) {
        val backdrop = rememberLiveGlassBackdrop()
        var barHeight by remember { mutableIntStateOf(0) }
        val clearance = with(LocalDensity.current) { barHeight.toDp() }
        Layout(modifier = Modifier.fillMaxSize(), content = {
            Box(Modifier.consumeWindowInsets(insets)
                .then(if (schedule) Modifier.captureForGlass(backdrop) else Modifier)) {
                CompositionLocalProvider(LocalScheduleBottomOverlay provides if (schedule) clearance else 0.dp) { screen() }
            }
            Box(Modifier.onSizeChanged { barHeight = it.height }) {
                if (schedule) LiveGlassNavigationSurface(backdrop, glassInsets, glassTabs)
                else GlassNavigationSurface(glassInsets, glassTabs)
            }
        }) { measurables, constraints ->
            val bar = measurables[1].measure(constraints.copy(minHeight = 0))
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            val contentHeight = if (schedule) height else (height - bar.height).coerceAtLeast(0)
            val body = measurables[0].measure(Constraints.fixed(width, contentHeight))
            layout(width, height) {
                body.placeRelative(0, 0)
                bar.placeRelative(0, height - bar.height)
            }
        }
    } else {
        NavigationSuiteScaffoldLayout(
            navigationSuiteType = type,
            navigationSuite = {
                if (glass) GlassNavigationSurface(glassInsets, glassTabs)
                else NavigationSuite(layoutType = type, content = items)
            },
            content = { Box(Modifier.consumeWindowInsets(insets)) { screen() } }
        )
    }
}
