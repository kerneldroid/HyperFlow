package io.github.kerneldroid.hyperflow.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kerneldroid.hyperflow.BuildConfig
import io.github.kerneldroid.hyperflow.R
import io.github.kerneldroid.hyperflow.data.AppThemeMode
import io.github.kerneldroid.hyperflow.data.BypassMode
import io.github.kerneldroid.hyperflow.data.CircleToSearchBinding
import io.github.kerneldroid.hyperflow.data.HyperFlowConfig
import io.github.kerneldroid.hyperflow.data.NavHideStrategy
import io.github.kerneldroid.hyperflow.data.WindowAnimStyle
import io.github.kerneldroid.hyperflow.shizuku.ShizukuStatus
import io.github.kerneldroid.hyperflow.system.AccessibilityServiceState
import io.github.kerneldroid.hyperflow.system.AnimationScaleController
import io.github.kerneldroid.hyperflow.system.AppLanguage
import io.github.kerneldroid.hyperflow.system.AppLocaleManager
import io.github.kerneldroid.hyperflow.system.CircleToSearchAvailability
import io.github.kerneldroid.hyperflow.system.CircleToSearchTriggerMethod
import io.github.kerneldroid.hyperflow.system.HyperOsDiagnostics
import io.github.kerneldroid.hyperflow.system.HyperOsStateSnapshot
import io.github.kerneldroid.hyperflow.system.LauncherAppInfo
import io.github.kerneldroid.hyperflow.system.NavWriteResult
import io.github.kerneldroid.hyperflow.system.SafetyStatusSnapshot
import io.github.kerneldroid.hyperflow.system.SystemAnimScales
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import kotlin.math.roundToInt

private val HyperOsDecelEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

private enum class HyperFlowSubPage {
    NONE,
    NAV_BAR,
    GESTURES,
    ANIMATIONS,
    ASSISTANT,
    REDIRECT,
    SYSTEM,
    ABOUT
}

@Composable
fun HyperFlowRootScreen(viewModel: HyperFlowViewModel) {
    val config by viewModel.config.collectAsStateWithLifecycle()
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val launchers by viewModel.launchers.collectAsStateWithLifecycle()
    val navMessage by viewModel.lastNavMessage.collectAsStateWithLifecycle()
    val systemAnimScales by viewModel.systemAnimScales.collectAsStateWithLifecycle()
    val remoteTransitionsReady by viewModel.remoteTransitionsReady.collectAsStateWithLifecycle()
    val safetyStatus by viewModel.safetyStatus.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    var activeSubPage by rememberSaveable { mutableStateOf(HyperFlowSubPage.NONE) }
    val scrollBehavior = MiuixScrollBehavior()

    BackHandler(enabled = activeSubPage != HyperFlowSubPage.NONE) {
        activeSubPage = HyperFlowSubPage.NONE
    }

    LaunchedEffect(activeSubPage, pagerState.currentPage) {
        scrollBehavior.state.heightOffset = 0f
    }

    LaunchedEffect(navMessage) {
        val pair = navMessage ?: return@LaunchedEffect
        val (result, isRestore) = pair
        val text = when (result) {
            NavWriteResult.Success -> if (isRestore) {
                context.getString(R.string.nav_result_restored)
            } else {
                context.getString(R.string.nav_result_ok)
            }
            NavWriteResult.NoPrivilege -> context.getString(
                R.string.nav_result_no_priv,
                snapshot.privilegeBackendName
            )
            is NavWriteResult.Failed -> context.getString(R.string.nav_result_failed, result.reason)
        }
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        viewModel.clearNavMessage()
    }

    val topTitle = when (activeSubPage) {
        HyperFlowSubPage.NONE -> if (pagerState.currentPage == 0) {
            stringResource(R.string.app_name)
        } else {
            stringResource(R.string.tab_settings)
        }
        HyperFlowSubPage.NAV_BAR -> stringResource(R.string.section_nav_bar)
        HyperFlowSubPage.GESTURES -> stringResource(R.string.subpage_gestures_title)
        HyperFlowSubPage.ANIMATIONS -> stringResource(R.string.subpage_animations_title)
        HyperFlowSubPage.ASSISTANT -> stringResource(R.string.subpage_assistant_title)
        HyperFlowSubPage.REDIRECT -> stringResource(R.string.section_redirect)
        HyperFlowSubPage.SYSTEM -> stringResource(R.string.subpage_system_title)
        HyperFlowSubPage.ABOUT -> stringResource(R.string.about_title)
    }

    val isSubPage = activeSubPage != HyperFlowSubPage.NONE

    HyperFlowTheme(themeMode = config.themeMode) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = topTitle,
                    scrollBehavior = scrollBehavior,
                    navigationIcon = {
                        AnimatedVisibility(
                            visible = isSubPage,
                            enter = fadeIn(tween(220, easing = HyperOsDecelEasing)) +
                                scaleIn(
                                    initialScale = 0.85f,
                                    animationSpec = tween(220, easing = HyperOsDecelEasing)
                                ),
                            exit = fadeOut(tween(160)) +
                                scaleOut(targetScale = 0.85f, animationSpec = tween(160))
                        ) {
                            IconButton(
                                onClick = { activeSubPage = HyperFlowSubPage.NONE },
                                modifier = Modifier.padding(start = 8.dp)
                            ) {
                                Icon(
                                    imageVector = HyperFlowIcons.ArrowBackRounded,
                                    contentDescription = null,
                                    tint = MiuixTheme.colorScheme.onBackground
                                )
                            }
                        }
                    }
                )
            },
            bottomBar = {
                AnimatedVisibility(
                    visible = !isSubPage,
                    enter = slideInVertically(
                        animationSpec = tween(260, easing = HyperOsDecelEasing)
                    ) { it } + fadeIn(tween(220)),
                    exit = slideOutVertically(
                        animationSpec = tween(200, easing = HyperOsDecelEasing)
                    ) { it } + fadeOut(tween(160))
                ) {
                    NavigationBar {
                        NavigationBarItem(
                            selected = pagerState.currentPage == 0,
                            onClick = {
                                coroutineScope.launch {
                                    pagerState.animateScrollToPage(
                                        page = 0,
                                        animationSpec = tween(280, easing = HyperOsDecelEasing)
                                    )
                                }
                            },
                            icon = HyperFlowIcons.HomeRounded,
                            label = stringResource(R.string.tab_launcher)
                        )
                        NavigationBarItem(
                            selected = pagerState.currentPage == 1,
                            onClick = {
                                coroutineScope.launch {
                                    pagerState.animateScrollToPage(
                                        page = 1,
                                        animationSpec = tween(280, easing = HyperOsDecelEasing)
                                    )
                                }
                            },
                            icon = HyperFlowIcons.SettingsRounded,
                            label = stringResource(R.string.tab_settings)
                        )
                    }
                }
            }
        ) { innerPadding ->
            val listModifier = Modifier
                .fillMaxSize()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection)

            AnimatedContent(
                targetState = activeSubPage,
                transitionSpec = {
                    val enteringSubPage = targetState != HyperFlowSubPage.NONE
                    if (enteringSubPage) {
                        (slideInHorizontally(
                            animationSpec = tween(300, easing = HyperOsDecelEasing)
                        ) { fullWidth -> fullWidth / 3 } +
                            fadeIn(tween(220, easing = HyperOsDecelEasing))) togetherWith
                            (slideOutHorizontally(
                                animationSpec = tween(300, easing = HyperOsDecelEasing)
                            ) { fullWidth -> -fullWidth / 6 } +
                                fadeOut(tween(160)))
                    } else {
                        (slideInHorizontally(
                            animationSpec = tween(280, easing = HyperOsDecelEasing)
                        ) { fullWidth -> -fullWidth / 6 } +
                            fadeIn(tween(220, easing = HyperOsDecelEasing))) togetherWith
                            (slideOutHorizontally(
                                animationSpec = tween(280, easing = HyperOsDecelEasing)
                            ) { fullWidth -> fullWidth / 3 } +
                                fadeOut(tween(160)))
                    }
                },
                label = "HyperFlowRouteTransition"
            ) { page ->
                when (page) {
                    HyperFlowSubPage.NONE -> {
                        HorizontalPager(
                            state = pagerState,
                            beyondViewportPageCount = 1,
                            modifier = Modifier.fillMaxSize()
                        ) { tabIndex ->
                            if (tabIndex == 0) {
                                LauncherOverviewTab(
                                    config = config,
                                    snapshot = snapshot,
                                    launchers = launchers,
                                    viewModel = viewModel,
                                    onOpenSubPage = { activeSubPage = it },
                                    modifier = listModifier,
                                    contentPadding = innerPadding
                                )
                            } else {
                                SettingsOverviewTab(
                                    config = config,
                                    snapshot = snapshot,
                                    viewModel = viewModel,
                                    onOpenSubPage = { activeSubPage = it },
                                    modifier = listModifier,
                                    contentPadding = innerPadding
                                )
                            }
                        }
                    }
                    HyperFlowSubPage.NAV_BAR -> NavBarSubScreen(
                        config = config,
                        snapshot = snapshot,
                        viewModel = viewModel,
                        modifier = listModifier,
                        contentPadding = innerPadding
                    )
                    HyperFlowSubPage.GESTURES -> GesturesSubScreen(
                        config = config,
                        viewModel = viewModel,
                        modifier = listModifier,
                        contentPadding = innerPadding
                    )
                    HyperFlowSubPage.ANIMATIONS -> AnimationsSubScreen(
                        config = config,
                        snapshot = snapshot,
                        systemAnimScales = systemAnimScales,
                        remoteTransitionsReady = remoteTransitionsReady,
                        viewModel = viewModel,
                        modifier = listModifier,
                        contentPadding = innerPadding
                    )
                    HyperFlowSubPage.ASSISTANT -> AssistantSubScreen(
                        config = config,
                        snapshot = snapshot,
                        viewModel = viewModel,
                        modifier = listModifier,
                        contentPadding = innerPadding
                    )
                    HyperFlowSubPage.REDIRECT -> RedirectSubScreen(
                        config = config,
                        viewModel = viewModel,
                        modifier = listModifier,
                        contentPadding = innerPadding
                    )
                    HyperFlowSubPage.SYSTEM -> SystemSubScreen(
                        config = config,
                        snapshot = snapshot,
                        safetyStatus = safetyStatus,
                        viewModel = viewModel,
                        modifier = listModifier,
                        contentPadding = innerPadding
                    )
                    HyperFlowSubPage.ABOUT -> AboutScreen(
                        snapshot = snapshot,
                        modifier = listModifier,
                        contentPadding = innerPadding
                    )
                }
            }
        }
    }
}

@Composable
private fun PrefIcon(imageVector: ImageVector) {
    Icon(
        imageVector = imageVector,
        contentDescription = null,
        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
        modifier = Modifier
            .padding(end = 12.dp)
            .size(22.dp)
    )
}

@Composable
private fun EndValueLabel(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onSurfaceVariantActions
    )
}

/**
 * Minimalist outlined circular status glyph: transparent fill, rounded stroke ring with a clean
 * checkmark when active or a cross when paused/disabled.
 */
@Composable
private fun StatusCircleGlyph(
    active: Boolean,
    isError: Boolean,
    modifier: Modifier = Modifier
) {
    val dark = isSystemInDarkTheme()
    val strokeColor = when {
        active -> if (dark) Color(0xFF34D399) else Color(0xFF16A34A)
        isError -> MiuixTheme.colorScheme.error
        else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
    }

    Canvas(modifier = modifier.size(22.dp)) {
        val strokePx = 1.85.dp.toPx()
        val radius = (size.minDimension - strokePx) * 0.5f
        val center = Offset(size.width * 0.5f, size.height * 0.5f)

        drawCircle(
            color = strokeColor,
            radius = radius,
            center = center,
            style = Stroke(width = strokePx)
        )

        if (active) {
            val checkPath = Path().apply {
                moveTo(size.width * 0.31f, size.height * 0.51f)
                lineTo(size.width * 0.45f, size.height * 0.65f)
                lineTo(size.width * 0.70f, size.height * 0.37f)
            }
            drawPath(
                path = checkPath,
                color = strokeColor,
                style = Stroke(
                    width = strokePx,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        } else {
            val inset = size.width * 0.34f
            val far = size.width * 0.66f
            drawLine(
                color = strokeColor,
                start = Offset(inset, inset),
                end = Offset(far, far),
                strokeWidth = strokePx,
                cap = StrokeCap.Round
            )
            drawLine(
                color = strokeColor,
                start = Offset(far, inset),
                end = Offset(inset, far),
                strokeWidth = strokePx,
                cap = StrokeCap.Round
            )
        }
    }
}

/**
 * Lag-free MIUIX slider wrapper that tracks finger movement in local Compose state and commits
 * to DataStore only on release, preventing repeated disk writes and overlay window rebuilds.
 */
@Composable
private fun SmoothSliderPreference(
    value: Int,
    valueRange: ClosedFloatingPointRange<Float>,
    title: String,
    formatValue: (Int) -> String,
    onValueCommitted: (Int) -> Unit,
    enabled: Boolean = true
) {
    var draftValue by remember(value) { mutableFloatStateOf(value.toFloat()) }
    val displayInt = draftValue.roundToInt()

    SliderPreference(
        value = draftValue,
        onValueChange = { draftValue = it },
        onValueChangeFinished = {
            val snapped = draftValue.roundToInt()
            if (snapped != value) {
                onValueCommitted(snapped)
            }
        },
        valueRange = valueRange,
        title = title,
        enabled = enabled,
        endActions = { EndValueLabel(formatValue(displayInt)) }
    )
}

@Composable
private fun LauncherOverviewTab(
    config: HyperFlowConfig,
    snapshot: HyperOsStateSnapshot,
    launchers: List<LauncherAppInfo>,
    viewModel: HyperFlowViewModel,
    onOpenSubPage: (HyperFlowSubPage) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues
) {
    val context = LocalContext.current
    val targetLauncherLabel = launchers.firstOrNull {
        it.packageName == config.targetLauncherPackage
    }?.label

    val isServiceActive = snapshot.accessibilityEnabled && config.enabled
    val statusTitle = when {
        !snapshot.accessibilityEnabled -> stringResource(R.string.status_accessibility_off)
        config.enabled -> stringResource(R.string.status_active)
        else -> stringResource(R.string.status_paused)
    }

    val statusSummary = when {
        !snapshot.accessibilityEnabled -> stringResource(R.string.status_enable_hint)
        config.bypassMode == BypassMode.NATIVE_BRIDGE -> {
            if (targetLauncherLabel != null) {
                stringResource(R.string.status_redirect_to, targetLauncherLabel)
            } else {
                stringResource(R.string.status_pick_launcher)
            }
        }
        else -> stringResource(R.string.status_edge_active)
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
            start = 12.dp,
            end = 12.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusCircleGlyph(
                            active = isServiceActive,
                            isError = !snapshot.accessibilityEnabled
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = statusTitle,
                            style = MiuixTheme.textStyles.title3,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = statusSummary,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    if (!snapshot.accessibilityEnabled) {
                        Spacer(modifier = Modifier.height(12.dp))
                        TextButton(
                            text = stringResource(R.string.action_enable_accessibility),
                            onClick = { HyperOsDiagnostics.openAccessibilitySettings(context) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.textButtonColorsPrimary()
                        )
                    }
                }
                if (snapshot.accessibilityEnabled) {
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SwitchPreference(
                        title = stringResource(R.string.master_switch_title),
                        checked = config.enabled,
                        onCheckedChange = { viewModel.setEnabled(it) }
                    )
                }
            }
        }

        item {
            SmallTitle(text = stringResource(R.string.section_launcher))
            Card(modifier = Modifier.fillMaxWidth()) {
                if (launchers.isEmpty()) {
                    ArrowPreference(
                        title = stringResource(R.string.launcher_picker_title),
                        summary = stringResource(R.string.launcher_none_installed),
                        startAction = { PrefIcon(HyperFlowIcons.AppsRounded) },
                        onClick = { viewModel.refreshSystemState() }
                    )
                } else {
                    val items = launchers.map { it.label }
                    val selectedIdx = launchers.indexOfFirst {
                        it.packageName == config.targetLauncherPackage
                    }.coerceAtLeast(0)

                    OverlayDropdownPreference(
                        title = stringResource(R.string.launcher_picker_title),
                        summary = targetLauncherLabel ?: stringResource(R.string.launcher_none_selected),
                        startAction = { PrefIcon(HyperFlowIcons.AppsRounded) },
                        items = items,
                        selectedIndex = selectedIdx,
                        onSelectedIndexChange = { idx ->
                            launchers.getOrNull(idx)?.let { viewModel.setTargetLauncher(it.packageName) }
                        }
                    )
                }

                val modeOptions = listOf(
                    stringResource(R.string.mode_option_redirect),
                    stringResource(R.string.mode_option_edge)
                )
                val modeIndex = if (config.bypassMode == BypassMode.NATIVE_BRIDGE) 0 else 1
                OverlayDropdownPreference(
                    title = stringResource(R.string.mode_title),
                    summary = if (modeIndex == 0) {
                        stringResource(R.string.mode_redirect_summary)
                    } else {
                        stringResource(R.string.mode_edge_summary)
                    },
                    startAction = { PrefIcon(HyperFlowIcons.SwipeUpRounded) },
                    items = modeOptions,
                    selectedIndex = modeIndex,
                    onSelectedIndexChange = { idx ->
                        viewModel.setBypassMode(
                            if (idx == 0) BypassMode.NATIVE_BRIDGE else BypassMode.EDGE_GESTURES
                        )
                    }
                )

                ArrowPreference(
                    title = stringResource(R.string.launcher_open_default_title),
                    summary = stringResource(
                        R.string.launcher_open_default_summary,
                        snapshot.defaultHomeLabel ?: stringResource(R.string.launcher_unknown)
                    ),
                    startAction = { PrefIcon(HyperFlowIcons.HomeRounded) },
                    onClick = { HyperOsDiagnostics.openDefaultHomeSettings(context) }
                )

                if (config.targetLauncherPackage.isNotBlank()) {
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        TextButton(
                            text = stringResource(R.string.launcher_open_now),
                            onClick = {
                                HyperOsDiagnostics.launchTargetLauncher(context, config.targetLauncherPackage)
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        item {
            SmallTitle(text = stringResource(R.string.section_features))
            Card(modifier = Modifier.fillMaxWidth()) {
                if (config.bypassMode == BypassMode.NATIVE_BRIDGE) {
                    ArrowPreference(
                        title = stringResource(R.string.section_redirect),
                        summary = stringResource(R.string.subpage_redirect_summary),
                        startAction = { PrefIcon(HyperFlowIcons.SwipeUpRounded) },
                        endActions = {
                            EndValueLabel(stringResource(R.string.redirect_delay_value, config.redirectDelayMs))
                        },
                        onClick = { onOpenSubPage(HyperFlowSubPage.REDIRECT) }
                    )
                } else {
                    val navBadge = if (config.navHideStrategy == NavHideStrategy.AOSP_GESTURAL_INSET) {
                        stringResource(R.string.badge_inset_24)
                    } else {
                        stringResource(R.string.badge_inset_0)
                    }
                    val gesturesAnyOn = config.edgeLeftBack || config.edgeRightBack || config.edgeBottomNav
                    val assistantAnyOn = config.edgeCornerAssistant || config.circleToSearchEnabled

                    ArrowPreference(
                        title = stringResource(R.string.section_nav_bar),
                        summary = stringResource(R.string.subpage_nav_bar_summary),
                        startAction = { PrefIcon(HyperFlowIcons.NavigationBarRounded) },
                        endActions = { EndValueLabel(navBadge) },
                        onClick = { onOpenSubPage(HyperFlowSubPage.NAV_BAR) }
                    )
                    ArrowPreference(
                        title = stringResource(R.string.subpage_gestures_title),
                        summary = stringResource(R.string.subpage_gestures_summary),
                        startAction = { PrefIcon(HyperFlowIcons.TuneRounded) },
                        endActions = {
                            EndValueLabel(
                                stringResource(if (gesturesAnyOn) R.string.badge_on else R.string.badge_off)
                            )
                        },
                        onClick = { onOpenSubPage(HyperFlowSubPage.GESTURES) }
                    )
                    ArrowPreference(
                        title = stringResource(R.string.subpage_animations_title),
                        summary = stringResource(R.string.subpage_animations_summary),
                        startAction = { PrefIcon(HyperFlowIcons.AnimationRounded) },
                        endActions = {
                            EndValueLabel(
                                stringResource(
                                    if (config.shellAnimationsEnabled) R.string.badge_on else R.string.badge_off
                                )
                            )
                        },
                        onClick = { onOpenSubPage(HyperFlowSubPage.ANIMATIONS) }
                    )
                    ArrowPreference(
                        title = stringResource(R.string.subpage_assistant_title),
                        summary = stringResource(R.string.subpage_assistant_summary),
                        startAction = { PrefIcon(HyperFlowIcons.AssistantRounded) },
                        endActions = {
                            EndValueLabel(
                                stringResource(if (assistantAnyOn) R.string.badge_on else R.string.badge_off)
                            )
                        },
                        onClick = { onOpenSubPage(HyperFlowSubPage.ASSISTANT) }
                    )
                }
            }
        }
    }
}

@Composable
private fun NavBarSubScreen(
    config: HyperFlowConfig,
    snapshot: HyperOsStateSnapshot,
    viewModel: HyperFlowViewModel,
    modifier: Modifier,
    contentPadding: PaddingValues
) {
    val context = LocalContext.current
    val backendName = snapshot.privilegeBackendName
    val hasNavPrivilege = snapshot.writeSecureSettingsGranted ||
        snapshot.shizukuStatus == ShizukuStatus.AUTHORIZED

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
            start = 12.dp,
            end = 12.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!hasNavPrivilege) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    ArrowPreference(
                        title = stringResource(R.string.nav_need_priv_title),
                        summary = stringResource(R.string.nav_need_priv_summary, backendName),
                        startAction = { PrefIcon(HyperFlowIcons.KeyRounded) },
                        onClick = { copyAdbCommand(context) }
                    )
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                val strategyOptions = listOf(
                    stringResource(R.string.nav_strategy_aosp_inset),
                    stringResource(R.string.nav_strategy_fsg_zero)
                )
                val strategyIdx = if (config.navHideStrategy == NavHideStrategy.AOSP_GESTURAL_INSET) 0 else 1
                OverlayDropdownPreference(
                    title = stringResource(R.string.nav_strategy_title),
                    summary = if (strategyIdx == 0) {
                        stringResource(R.string.nav_strategy_aosp_summary)
                    } else {
                        stringResource(R.string.nav_strategy_fsg_summary)
                    },
                    items = strategyOptions,
                    selectedIndex = strategyIdx,
                    onSelectedIndexChange = { idx ->
                        viewModel.setNavHideStrategy(
                            if (idx == 0) NavHideStrategy.AOSP_GESTURAL_INSET
                            else NavHideStrategy.HYPEROS_FSG_ZERO_INSET
                        )
                    }
                )
                SwitchPreference(
                    title = stringResource(R.string.nav_auto_hide_title),
                    summary = stringResource(R.string.nav_auto_hide_summary),
                    checked = config.navGuardAutoRecover,
                    onCheckedChange = { viewModel.setNavGuardAutoRecover(it) }
                )
                if (config.navHideStrategy == NavHideStrategy.AOSP_GESTURAL_INSET) {
                    Text(
                        text = stringResource(R.string.nav_strategy_aosp_note),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                } else {
                    SwitchPreference(
                        title = stringResource(R.string.nav_hide_pill_title),
                        summary = stringResource(R.string.nav_hide_pill_summary),
                        checked = config.hideGestureLine,
                        onCheckedChange = { viewModel.setHideGestureLine(it) }
                    )
                }
                ArrowPreference(
                    title = stringResource(R.string.nav_open_hyperos_settings_title),
                    summary = stringResource(R.string.nav_open_hyperos_settings_summary),
                    startAction = { PrefIcon(HyperFlowIcons.NavigationBarRounded) },
                    onClick = { HyperOsDiagnostics.openHyperOsNavigationSettings(context) }
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TextButton(
                        text = stringResource(R.string.nav_apply_now),
                        onClick = { viewModel.applyFullScreenNow() },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                    TextButton(
                        text = stringResource(R.string.nav_restore_buttons),
                        onClick = { viewModel.restoreThreeButtonNow() },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun GesturesSubScreen(
    config: HyperFlowConfig,
    viewModel: HyperFlowViewModel,
    modifier: Modifier,
    contentPadding: PaddingValues
) {
    val context = LocalContext.current

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
            start = 12.dp,
            end = 12.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SmallTitle(text = stringResource(R.string.section_gestures))
            Card(modifier = Modifier.fillMaxWidth()) {
                SwitchPreference(
                    title = stringResource(R.string.edge_left_back_title),
                    checked = config.edgeLeftBack,
                    onCheckedChange = { viewModel.setEdgeLeftBack(it) }
                )
                SwitchPreference(
                    title = stringResource(R.string.edge_right_back_title),
                    checked = config.edgeRightBack,
                    onCheckedChange = { viewModel.setEdgeRightBack(it) }
                )
                SwitchPreference(
                    title = stringResource(R.string.edge_side_hold_recents_title),
                    summary = stringResource(R.string.edge_side_hold_recents_summary),
                    checked = config.edgeSideHoldRecents,
                    onCheckedChange = { viewModel.setEdgeSideHoldRecents(it) }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                SwitchPreference(
                    title = stringResource(R.string.edge_bottom_nav_title),
                    checked = config.edgeBottomNav,
                    onCheckedChange = { viewModel.setEdgeBottomNav(it) }
                )
                SwitchPreference(
                    title = stringResource(R.string.edge_reserve_center_title),
                    summary = stringResource(R.string.edge_reserve_center_summary),
                    checked = config.reserveBottomCenter,
                    onCheckedChange = { viewModel.setReserveBottomCenter(it) }
                )
                SwitchPreference(
                    title = stringResource(R.string.edge_quick_switch_title),
                    checked = config.edgeQuickSwitch,
                    onCheckedChange = { viewModel.setEdgeQuickSwitch(it) }
                )
                SwitchPreference(
                    title = stringResource(R.string.edge_landscape_guard_title),
                    checked = config.edgeLandscapeGuard,
                    onCheckedChange = { viewModel.setEdgeLandscapeGuard(it) }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                SwitchPreference(
                    title = stringResource(R.string.edge_haptics_title),
                    checked = config.edgeHaptics,
                    onCheckedChange = { viewModel.setEdgeHaptics(it) }
                )
                SwitchPreference(
                    title = stringResource(R.string.edge_visual_pill_title),
                    checked = config.edgeVisualPill,
                    onCheckedChange = { viewModel.setEdgeVisualPill(it) }
                )
                SwitchPreference(
                    title = stringResource(R.string.edge_bottom_pill_title),
                    summary = stringResource(R.string.edge_bottom_pill_summary),
                    checked = config.showBottomPill,
                    onCheckedChange = { viewModel.setShowBottomPill(it) }
                )
                SwitchPreference(
                    title = stringResource(R.string.edge_passthrough_title),
                    summary = stringResource(R.string.edge_passthrough_summary),
                    checked = config.edgeTouchPassthrough,
                    onCheckedChange = { viewModel.setEdgeTouchPassthrough(it) }
                )
                SwitchPreference(
                    title = stringResource(R.string.auto_adapt_stock_title),
                    summary = stringResource(R.string.auto_adapt_stock_summary),
                    checked = config.autoAdaptStockLauncher,
                    onCheckedChange = { viewModel.setAutoAdaptStockLauncher(it) }
                )
                SwitchPreference(
                    title = stringResource(R.string.edge_highlight_zones_title),
                    checked = config.showTouchZonesDebug,
                    onCheckedChange = { viewModel.setShowTouchZonesDebug(it) }
                )
            }
        }

        item {
            SmallTitle(text = stringResource(R.string.section_geometry))
            Card(modifier = Modifier.fillMaxWidth()) {
                SmoothSliderPreference(
                    value = config.edgeWidthDp,
                    valueRange = 12f..40f,
                    title = stringResource(R.string.geometry_edge_width_title),
                    formatValue = { context.getString(R.string.geometry_dp_value, it) },
                    onValueCommitted = { viewModel.setEdgeWidthDp(it) }
                )
                SmoothSliderPreference(
                    value = config.sideBottomOffsetDp,
                    valueRange = 0f..320f,
                    title = stringResource(R.string.geometry_side_bottom_offset_title),
                    formatValue = { context.getString(R.string.geometry_dp_value, it) },
                    onValueCommitted = { viewModel.setSideBottomOffsetDp(it) }
                )
                SmoothSliderPreference(
                    value = config.bottomHeightDp,
                    valueRange = 12f..36f,
                    title = stringResource(R.string.geometry_bottom_height_title),
                    formatValue = { context.getString(R.string.geometry_dp_value, it) },
                    onValueCommitted = { viewModel.setBottomHeightDp(it) }
                )
                SmoothSliderPreference(
                    value = config.swipeThresholdDp,
                    valueRange = 24f..90f,
                    title = stringResource(R.string.geometry_swipe_threshold_title),
                    formatValue = { context.getString(R.string.geometry_dp_value, it) },
                    onValueCommitted = { viewModel.setSwipeThresholdDp(it) }
                )
            }
        }
    }
}

@Composable
private fun AnimationsSubScreen(
    config: HyperFlowConfig,
    snapshot: HyperOsStateSnapshot,
    systemAnimScales: SystemAnimScales,
    remoteTransitionsReady: Boolean,
    viewModel: HyperFlowViewModel,
    modifier: Modifier,
    contentPadding: PaddingValues
) {
    val context = LocalContext.current
    val apiSupported = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE
    val engineReady = apiSupported && snapshot.shizukuStatus == ShizukuStatus.AUTHORIZED && remoteTransitionsReady
    val statusText = when {
        !apiSupported -> stringResource(R.string.anim_engine_unsupported)
        snapshot.shizukuStatus != ShizukuStatus.AUTHORIZED ->
            stringResource(R.string.anim_engine_need_shizuku, snapshot.privilegeBackendName)
        else -> stringResource(R.string.anim_engine_ready, snapshot.privilegeBackendName)
    }

    val styleOptions = listOf(
        stringResource(R.string.anim_style_hyper_spring),
        stringResource(R.string.anim_style_ios_fluid),
        stringResource(R.string.anim_style_snappy_pixel)
    )
    val styleIndex = when (config.animStyle) {
        WindowAnimStyle.HYPER_SPRING -> 0
        WindowAnimStyle.IOS_FLUID -> 1
        WindowAnimStyle.SNAPPY_PIXEL -> 2
    }

    val scaleLabels = AnimationScaleController.PRESET_VALUES.map { preset ->
        if (preset == 0f) {
            stringResource(R.string.anim_scale_off)
        } else {
            val formatted = if (preset % 1f == 0f) preset.toInt().toString() else preset.toString()
            stringResource(R.string.anim_scale_value, formatted)
        }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(
            start = 12.dp,
            end = 12.dp,
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SmallTitle(text = stringResource(R.string.section_anim_engine))
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StatusCircleGlyph(active = engineReady, isError = !engineReady)
                    Text(
                        text = statusText,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                SwitchPreference(
                    title = stringResource(R.string.anim_engine_master_title),
                    summary = stringResource(R.string.anim_engine_master_summary),
                    startAction = { PrefIcon(HyperFlowIcons.AnimationRounded) },
                    checked = config.shellAnimationsEnabled,
                    enabled = apiSupported,
                    onCheckedChange = viewModel::setShellAnimationsEnabled
                )
            }
        }

        item {
            SmallTitle(text = stringResource(R.string.section_anim_gestures))
            Card(modifier = Modifier.fillMaxWidth()) {
                val gestureAnimActive = apiSupported && config.shellAnimationsEnabled
                SwitchPreference(
                    title = stringResource(R.string.anim_home_close_title),
                    summary = stringResource(R.string.anim_home_close_summary),
                    checked = config.animHomeCloseEnabled,
                    enabled = gestureAnimActive,
                    onCheckedChange = viewModel::setAnimHomeCloseEnabled
                )
                SwitchPreference(
                    title = stringResource(R.string.anim_icon_return_title),
                    summary = stringResource(R.string.anim_icon_return_summary),
                    checked = config.animIconReturnEnabled,
                    enabled = gestureAnimActive && config.animHomeCloseEnabled,
                    onCheckedChange = viewModel::setAnimIconReturnEnabled
                )
                SwitchPreference(
                    title = stringResource(R.string.anim_quick_switch_title),
                    summary = stringResource(R.string.anim_quick_switch_summary),
                    checked = config.animQuickSwitchEnabled,
                    enabled = gestureAnimActive,
                    onCheckedChange = viewModel::setAnimQuickSwitchEnabled
                )
                OverlayDropdownPreference(
                    title = stringResource(R.string.anim_style_title),
                    summary = styleOptions[styleIndex],
                    items = styleOptions,
                    selectedIndex = styleIndex,
                    enabled = gestureAnimActive,
                    onSelectedIndexChange = { idx ->
                        val picked = when (idx) {
                            1 -> WindowAnimStyle.IOS_FLUID
                            2 -> WindowAnimStyle.SNAPPY_PIXEL
                            else -> WindowAnimStyle.HYPER_SPRING
                        }
                        viewModel.setAnimStyle(picked)
                    }
                )
                SmoothSliderPreference(
                    value = config.animDurationMs,
                    valueRange = 140f..450f,
                    title = stringResource(R.string.anim_duration_title),
                    enabled = gestureAnimActive,
                    formatValue = { context.getString(R.string.anim_duration_value, it) },
                    onValueCommitted = viewModel::setAnimDurationMs
                )
                SmoothSliderPreference(
                    value = config.animCornerRadiusDp,
                    valueRange = 0f..48f,
                    title = stringResource(R.string.anim_corner_radius_title),
                    enabled = gestureAnimActive,
                    formatValue = { context.getString(R.string.anim_corner_radius_value, it) },
                    onValueCommitted = viewModel::setAnimCornerRadiusDp
                )
            }
        }

        item {
            SmallTitle(text = stringResource(R.string.section_anim_scales))
            Card(modifier = Modifier.fillMaxWidth()) {
                val winIdx = AnimationScaleController.nearestPresetIndex(systemAnimScales.windowScale)
                OverlayDropdownPreference(
                    title = stringResource(R.string.anim_scale_window_title),
                    summary = scaleLabels[winIdx],
                    items = scaleLabels,
                    selectedIndex = winIdx,
                    onSelectedIndexChange = { idx ->
                        val v = AnimationScaleController.PRESET_VALUES.getOrElse(idx) { 1.0f }
                        viewModel.setSystemAnimScale(AnimationScaleController.KEY_WINDOW, v)
                    }
                )
                val transIdx = AnimationScaleController.nearestPresetIndex(systemAnimScales.transitionScale)
                OverlayDropdownPreference(
                    title = stringResource(R.string.anim_scale_transition_title),
                    summary = scaleLabels[transIdx],
                    items = scaleLabels,
                    selectedIndex = transIdx,
                    onSelectedIndexChange = { idx ->
                        val v = AnimationScaleController.PRESET_VALUES.getOrElse(idx) { 1.0f }
                        viewModel.setSystemAnimScale(AnimationScaleController.KEY_TRANSITION, v)
                    }
                )
                val animIdx = AnimationScaleController.nearestPresetIndex(systemAnimScales.animatorScale)
                OverlayDropdownPreference(
                    title = stringResource(R.string.anim_scale_animator_title),
                    summary = scaleLabels[animIdx],
                    items = scaleLabels,
                    selectedIndex = animIdx,
                    onSelectedIndexChange = { idx ->
                        val v = AnimationScaleController.PRESET_VALUES.getOrElse(idx) { 1.0f }
                        viewModel.setSystemAnimScale(AnimationScaleController.KEY_ANIMATOR, v)
                    }
                )
            }
        }
    }
}

@Composable
private fun AssistantSubScreen(
    config: HyperFlowConfig,
    snapshot: HyperOsStateSnapshot,
    viewModel: HyperFlowViewModel,
    modifier: Modifier,
    contentPadding: PaddingValues
) {
    val context = LocalContext.current
    val cts = snapshot.circleToSearch
    val ctsStatusText = when (cts.availability) {
        CircleToSearchAvailability.READY_HELPER -> stringResource(R.string.cts_status_ready_helper)
        CircleToSearchAvailability.READY_SYSTEM -> if (cts.hasContextualSearchFeature) {
            stringResource(R.string.cts_status_ready_system)
        } else {
            stringResource(R.string.cts_status_ready_google)
        }
        CircleToSearchAvailability.NEEDS_DEFAULT_ASSISTANT ->
            stringResource(R.string.cts_status_need_assistant)
        CircleToSearchAvailability.GOOGLE_NOT_INSTALLED ->
            stringResource(R.string.cts_status_no_google)
    }
    val ctsStatusColor = when (cts.availability) {
        CircleToSearchAvailability.READY_SYSTEM,
        CircleToSearchAvailability.READY_HELPER -> MiuixTheme.colorScheme.primary
        CircleToSearchAvailability.NEEDS_DEFAULT_ASSISTANT -> MiuixTheme.colorScheme.onSurfaceVariantSummary
        else -> MiuixTheme.colorScheme.error
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
            start = 12.dp,
            end = 12.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SmallTitle(text = stringResource(R.string.section_assistant))
            Card(modifier = Modifier.fillMaxWidth()) {
                SwitchPreference(
                    title = stringResource(R.string.corner_assistant_title),
                    summary = stringResource(R.string.corner_assistant_summary),
                    startAction = { PrefIcon(HyperFlowIcons.AssistantRounded) },
                    checked = config.edgeCornerAssistant,
                    onCheckedChange = { viewModel.setEdgeCornerAssistant(it) }
                )
                ArrowPreference(
                    title = stringResource(R.string.cts_assistant_settings_title),
                    summary = stringResource(R.string.cts_assistant_settings_summary),
                    onClick = { HyperOsDiagnostics.openDefaultAssistantSettings(context) }
                )
            }
        }

        item {
            SmallTitle(text = stringResource(R.string.section_cts))
            Card(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(ctsStatusColor.copy(alpha = 0.10f))
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    Text(
                        text = ctsStatusText,
                        style = MiuixTheme.textStyles.footnote1,
                        color = ctsStatusColor,
                        fontWeight = FontWeight.Medium
                    )
                }

                SwitchPreference(
                    title = stringResource(R.string.cts_enable_title),
                    summary = stringResource(R.string.cts_enable_summary),
                    startAction = { PrefIcon(HyperFlowIcons.SearchRounded) },
                    checked = config.circleToSearchEnabled,
                    onCheckedChange = { viewModel.setCircleToSearchEnabled(it) }
                )

                if (config.circleToSearchEnabled) {
                    val bindings = listOf(
                        CircleToSearchBinding.BOTTOM_HOLD to stringResource(R.string.cts_binding_bottom_hold),
                        CircleToSearchBinding.CORNER_SWIPE to stringResource(R.string.cts_binding_corner_swipe),
                        CircleToSearchBinding.SIDE_HOLD to stringResource(R.string.cts_binding_side_hold)
                    )
                    val selectedIdx = bindings.indexOfFirst {
                        it.first == config.circleToSearchBinding
                    }.coerceAtLeast(0)
                    OverlayDropdownPreference(
                        title = stringResource(R.string.cts_binding_title),
                        items = bindings.map { it.second },
                        selectedIndex = selectedIdx,
                        onSelectedIndexChange = { idx ->
                            bindings.getOrNull(idx)?.let { viewModel.setCircleToSearchBinding(it.first) }
                        }
                    )
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        TextButton(
                            text = stringResource(R.string.cts_test_now),
                            onClick = {
                                viewModel.testCircleToSearch { method ->
                                    val msgRes = when (method) {
                                        CircleToSearchTriggerMethod.HELPER_APP -> R.string.cts_test_via_helper
                                        CircleToSearchTriggerMethod.CONTEXTUAL_SEARCH_BINDER -> R.string.cts_test_via_system
                                        CircleToSearchTriggerMethod.VOICE_INTERACTION_SERVICE -> R.string.cts_test_via_vis
                                        CircleToSearchTriggerMethod.ASSIST_INTENT -> R.string.cts_test_via_assist
                                        CircleToSearchTriggerMethod.UNAVAILABLE -> R.string.cts_test_unavailable
                                    }
                                    Toast.makeText(context, msgRes, Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RedirectSubScreen(
    config: HyperFlowConfig,
    viewModel: HyperFlowViewModel,
    modifier: Modifier,
    contentPadding: PaddingValues
) {
    val context = LocalContext.current

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
            start = 12.dp,
            end = 12.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                SwitchPreference(
                    title = stringResource(R.string.redirect_unlock_title),
                    summary = stringResource(R.string.redirect_unlock_summary),
                    checked = config.redirectOnUnlock,
                    onCheckedChange = { viewModel.setRedirectOnUnlock(it) }
                )
                SwitchPreference(
                    title = stringResource(R.string.redirect_recents_title),
                    summary = stringResource(R.string.redirect_recents_summary),
                    checked = config.smartRecentsGuard,
                    onCheckedChange = { viewModel.setSmartRecentsGuard(it) }
                )
                SmoothSliderPreference(
                    value = config.redirectDelayMs,
                    valueRange = 0f..400f,
                    title = stringResource(R.string.redirect_delay_title),
                    formatValue = { context.getString(R.string.redirect_delay_value, it) },
                    onValueCommitted = { viewModel.setRedirectDelayMs(it) }
                )
            }
        }
    }
}

@Composable
private fun SettingsOverviewTab(
    config: HyperFlowConfig,
    snapshot: HyperOsStateSnapshot,
    viewModel: HyperFlowViewModel,
    onOpenSubPage: (HyperFlowSubPage) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues
) {
    val context = LocalContext.current
    val backendName = snapshot.privilegeBackendName
    var selectedLanguage by remember { mutableStateOf(AppLocaleManager.getCurrentLanguage(context)) }

    val systemReady = snapshot.accessibilityEnabled &&
        (snapshot.writeSecureSettingsGranted || snapshot.shizukuStatus == ShizukuStatus.AUTHORIZED)

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
            start = 12.dp,
            end = 12.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SmallTitle(text = stringResource(R.string.section_system_setup))
            Card(modifier = Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = stringResource(R.string.subpage_system_title),
                    summary = stringResource(R.string.subpage_system_summary),
                    startAction = { PrefIcon(HyperFlowIcons.ShieldRounded) },
                    endActions = {
                        EndValueLabel(
                            stringResource(if (systemReady) R.string.setup_on else R.string.setup_off)
                        )
                    },
                    onClick = { onOpenSubPage(HyperFlowSubPage.SYSTEM) }
                )
                SwitchPreference(
                    title = stringResource(R.string.nav_keyboard_gap_title, backendName),
                    summary = stringResource(R.string.nav_keyboard_gap_summary),
                    startAction = { PrefIcon(HyperFlowIcons.KeyboardRounded) },
                    checked = config.keyboardGapFixEnabled,
                    onCheckedChange = { viewModel.setKeyboardGapFix(it) }
                )
            }
        }

        item {
            SmallTitle(text = stringResource(R.string.section_appearance))
            Card(modifier = Modifier.fillMaxWidth()) {
                val themeModes = listOf(
                    AppThemeMode.MONET_SYSTEM to stringResource(R.string.theme_monet_system),
                    AppThemeMode.MONET_LIGHT to stringResource(R.string.theme_monet_light),
                    AppThemeMode.MONET_DARK to stringResource(R.string.theme_monet_dark),
                    AppThemeMode.SYSTEM to stringResource(R.string.theme_system),
                    AppThemeMode.LIGHT to stringResource(R.string.theme_light),
                    AppThemeMode.DARK to stringResource(R.string.theme_dark)
                )
                val selectedIdx = themeModes.indexOfFirst { it.first == config.themeMode }.coerceAtLeast(0)
                OverlayDropdownPreference(
                    title = stringResource(R.string.theme_mode_title),
                    startAction = { PrefIcon(HyperFlowIcons.PaletteRounded) },
                    items = themeModes.map { it.second },
                    selectedIndex = selectedIdx,
                    onSelectedIndexChange = { idx ->
                        themeModes.getOrNull(idx)?.let { viewModel.setThemeMode(it.first) }
                    }
                )

                val languageOptions = listOf(
                    AppLanguage.SYSTEM to stringResource(R.string.language_system),
                    AppLanguage.ENGLISH to stringResource(R.string.language_english),
                    AppLanguage.RUSSIAN to stringResource(R.string.language_russian),
                    AppLanguage.CHINESE_SIMPLIFIED to stringResource(R.string.language_chinese)
                )
                val langIdx = languageOptions.indexOfFirst { it.first == selectedLanguage }.coerceAtLeast(0)
                OverlayDropdownPreference(
                    title = stringResource(R.string.language_title),
                    startAction = { PrefIcon(HyperFlowIcons.LanguageRounded) },
                    items = languageOptions.map { it.second },
                    selectedIndex = langIdx,
                    onSelectedIndexChange = { idx ->
                        languageOptions.getOrNull(idx)?.let { (lang, _) ->
                            if (lang != selectedLanguage) {
                                selectedLanguage = lang
                                AppLocaleManager.setLanguage(context, lang)
                            }
                        }
                    }
                )
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = stringResource(R.string.about_title),
                    summary = stringResource(
                        R.string.about_summary,
                        BuildConfig.VERSION_NAME,
                        BuildConfig.VERSION_CODE
                    ),
                    startAction = { PrefIcon(HyperFlowIcons.InfoRounded) },
                    onClick = { onOpenSubPage(HyperFlowSubPage.ABOUT) }
                )
            }
        }
    }
}

@Composable
private fun SystemSubScreen(
    config: HyperFlowConfig,
    snapshot: HyperOsStateSnapshot,
    safetyStatus: SafetyStatusSnapshot,
    viewModel: HyperFlowViewModel,
    modifier: Modifier,
    contentPadding: PaddingValues
) {
    val context = LocalContext.current
    val backendName = snapshot.privilegeBackendName

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
            start = 12.dp,
            end = 12.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SmallTitle(text = stringResource(R.string.section_system_setup))
            Card(modifier = Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = stringResource(R.string.setup_accessibility_title),
                    summary = if (snapshot.accessibilityEnabled) {
                        stringResource(R.string.setup_on)
                    } else {
                        stringResource(R.string.setup_off)
                    },
                    startAction = { PrefIcon(HyperFlowIcons.AccessibilityRounded) },
                    onClick = { HyperOsDiagnostics.openAccessibilitySettings(context) }
                )
                ArrowPreference(
                    title = stringResource(R.string.setup_restricted_title),
                    summary = stringResource(R.string.setup_restricted_summary),
                    startAction = { PrefIcon(HyperFlowIcons.ShieldRounded) },
                    onClick = { HyperOsDiagnostics.openAppDetailsSettings(context) }
                )
                ArrowPreference(
                    title = stringResource(R.string.setup_battery_title),
                    summary = if (snapshot.batteryOptimizationIgnored) {
                        stringResource(R.string.setup_battery_ok)
                    } else {
                        stringResource(R.string.setup_battery_needed)
                    },
                    startAction = { PrefIcon(HyperFlowIcons.BatteryRounded) },
                    onClick = { HyperOsDiagnostics.openBatteryOptimizationSettings(context) }
                )
                ArrowPreference(
                    title = stringResource(R.string.setup_autostart_title),
                    summary = stringResource(R.string.setup_autostart_summary),
                    startAction = { PrefIcon(HyperFlowIcons.BoltRounded) },
                    onClick = { HyperOsDiagnostics.openHyperOsAutostartSettings(context) }
                )
            }
        }

        item {
            SmallTitle(text = stringResource(R.string.section_permissions))
            Card(modifier = Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = stringResource(R.string.adb_grant_title),
                    summary = stringResource(R.string.adb_grant_summary, backendName),
                    startAction = { PrefIcon(HyperFlowIcons.TerminalRounded) },
                    onClick = { copyAdbCommand(context) }
                )
                ArrowPreference(
                    title = backendName,
                    summary = when (snapshot.shizukuStatus) {
                        ShizukuStatus.AUTHORIZED -> stringResource(R.string.backend_ready)
                        ShizukuStatus.PERMISSION_REQUIRED -> stringResource(R.string.backend_need_perm)
                        ShizukuStatus.NOT_RUNNING -> stringResource(R.string.backend_not_running)
                    },
                    startAction = { PrefIcon(HyperFlowIcons.KeyRounded) },
                    onClick = {
                        val ok = viewModel.requestShizukuPermission()
                        if (!ok) {
                            Toast.makeText(
                                context,
                                context.getString(R.string.backend_not_available_toast, backendName),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        viewModel.refreshSystemState()
                    }
                )
            }
        }

        item {
            SmallTitle(text = stringResource(R.string.section_safety_control))
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StatusCircleGlyph(
                        active = !safetyStatus.safeModeTripped,
                        isError = safetyStatus.safeModeTripped
                    )
                    Text(
                        text = stringResource(
                            if (safetyStatus.safeModeTripped) {
                                R.string.safety_status_safe_mode
                            } else {
                                R.string.safety_status_healthy
                            }
                        ),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
                if (safetyStatus.lastErrorSummary.isNotBlank()) {
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.safety_last_error),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                        Text(
                            text = safetyStatus.lastErrorSummary,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onBackground
                        )
                    }
                }
                if (safetyStatus.safeModeTripped) {
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        TextButton(
                            text = stringResource(R.string.safety_reset_safe_mode),
                            onClick = { viewModel.resetSafeMode() },
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                SwitchPreference(
                    title = stringResource(R.string.tile_banking_mode_title),
                    summary = stringResource(R.string.tile_banking_mode_summary),
                    checked = config.tileBankingMode,
                    onCheckedChange = { viewModel.setTileBankingMode(it) }
                )
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    TextButton(
                        text = stringResource(R.string.safety_emergency_restore),
                        onClick = { viewModel.emergencyRestoreSystemNav() },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    TextButton(
                        text = stringResource(R.string.safety_clean_uninstall),
                        onClick = { viewModel.cleanUninstallPrep() },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        item {
            SmallTitle(text = stringResource(R.string.section_diagnostics))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DiagnosticRow(
                        label = stringResource(R.string.diag_a11y_state),
                        value = when (snapshot.accessibilityState) {
                            AccessibilityServiceState.RUNNING -> stringResource(R.string.diag_a11y_running)
                            AccessibilityServiceState.BOUND_NOT_RUNNING -> stringResource(R.string.diag_a11y_bound)
                            AccessibilityServiceState.ENABLED_IN_SETTINGS_BUT_DEAD -> stringResource(R.string.diag_a11y_dead)
                            AccessibilityServiceState.DISABLED -> stringResource(R.string.diag_a11y_disabled)
                        }
                    )
                    DiagnosticRow(
                        label = stringResource(R.string.diag_default_home),
                        value = snapshot.defaultHomePackage ?: stringResource(R.string.launcher_unknown)
                    )
                    DiagnosticRow(
                        label = stringResource(R.string.diag_force_fsg),
                        value = when (snapshot.forceFsgNavBar) {
                            1 -> stringResource(R.string.diag_value_enabled)
                            0 -> stringResource(R.string.diag_value_disabled)
                            else -> stringResource(R.string.diag_value_unset)
                        }
                    )
                    DiagnosticRow(
                        label = stringResource(R.string.diag_nav_mode),
                        value = when (snapshot.navigationMode) {
                            2 -> stringResource(R.string.diag_nav_mode_gestural)
                            1 -> stringResource(R.string.diag_nav_mode_two_button)
                            0 -> stringResource(R.string.diag_nav_mode_buttons)
                            else -> stringResource(R.string.diag_value_unset)
                        }
                    )
                    DiagnosticRow(
                        label = stringResource(R.string.diag_write_secure),
                        value = if (snapshot.writeSecureSettingsGranted) {
                            stringResource(R.string.diag_granted)
                        } else {
                            stringResource(R.string.diag_not_granted)
                        }
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    TextButton(
                        text = stringResource(R.string.diag_refresh),
                        onClick = { viewModel.refreshSystemState() },
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        text = stringResource(R.string.diag_copy_report),
                        onClick = {
                            val report = viewModel.buildDiagnosticReport()
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            cm?.setPrimaryClip(ClipData.newPlainText("HyperFlow Diagnostics", report))
                            Toast.makeText(context, R.string.diag_report_copied, Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun AboutScreen(
    snapshot: HyperOsStateSnapshot,
    modifier: Modifier,
    contentPadding: PaddingValues
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 32.dp,
            start = 12.dp,
            end = 12.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    HyperFlowHeroIcon(modifier = Modifier.size(88.dp))
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MiuixTheme.textStyles.title2,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.14f))
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = stringResource(
                                R.string.about_summary,
                                BuildConfig.VERSION_NAME,
                                BuildConfig.VERSION_CODE
                            ),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.about_description),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    DiagnosticRow(
                        label = stringResource(R.string.about_author_title),
                        value = stringResource(R.string.about_author_value)
                    )
                    DiagnosticRow(
                        label = stringResource(R.string.about_ui_title),
                        value = stringResource(R.string.about_ui_value)
                    )
                    DiagnosticRow(
                        label = stringResource(R.string.about_backend_title),
                        value = snapshot.privilegeBackendName
                    )
                    HorizontalDivider()
                    Text(
                        text = stringResource(R.string.about_clean_room_credits),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    DiagnosticRow(
                        label = stringResource(R.string.about_license_title),
                        value = stringResource(R.string.about_license_value)
                    )
                }
            }
        }
    }
}

@Composable
private fun HyperFlowHeroIcon(modifier: Modifier = Modifier) {
    val primaryColor = MiuixTheme.colorScheme.primary
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(
                        primaryColor,
                        Color(0xFF1D5BF5),
                        Color(0xFF123DB8)
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val upper = Path().apply {
                moveTo(w * 0.28f, h * 0.44f)
                lineTo(w * 0.50f, h * 0.25f)
                lineTo(w * 0.72f, h * 0.44f)
            }
            drawPath(
                path = upper,
                color = Color.White,
                style = Stroke(width = w * 0.075f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            val lower = Path().apply {
                moveTo(w * 0.36f, h * 0.58f)
                lineTo(w * 0.50f, h * 0.46f)
                lineTo(w * 0.64f, h * 0.58f)
            }
            drawPath(
                path = lower,
                color = Color.White.copy(alpha = 0.72f),
                style = Stroke(width = w * 0.065f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            val pillW = w * 0.44f
            val pillH = h * 0.072f
            drawRoundRect(
                color = Color.White,
                topLeft = Offset((w - pillW) * 0.5f, h * 0.70f),
                size = Size(pillW, pillH),
                cornerRadius = CornerRadius(pillH * 0.5f, pillH * 0.5f)
            )
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
        Text(
            text = value,
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.Medium
        )
    }
}

private fun copyAdbCommand(context: Context) {
    val cmd = HyperOsDiagnostics.getAdbGrantCommand(context)
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.adb_clip_label), cmd))
    Toast.makeText(context, R.string.adb_command_copied, Toast.LENGTH_SHORT).show()
}
