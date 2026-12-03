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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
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
import io.github.kerneldroid.hyperflow.BuildConfig
import io.github.kerneldroid.hyperflow.R
import io.github.kerneldroid.hyperflow.data.AppThemeMode
import io.github.kerneldroid.hyperflow.data.BypassMode
import io.github.kerneldroid.hyperflow.data.CircleToSearchBinding
import io.github.kerneldroid.hyperflow.data.HyperFlowConfig
import io.github.kerneldroid.hyperflow.data.NavHideStrategy
import io.github.kerneldroid.hyperflow.shizuku.ShizukuStatus
import io.github.kerneldroid.hyperflow.system.AppLanguage
import io.github.kerneldroid.hyperflow.system.AppLocaleManager
import io.github.kerneldroid.hyperflow.system.CircleToSearchAvailability
import io.github.kerneldroid.hyperflow.system.CircleToSearchTriggerMethod
import io.github.kerneldroid.hyperflow.system.HyperOsDiagnostics
import io.github.kerneldroid.hyperflow.system.HyperOsStateSnapshot
import io.github.kerneldroid.hyperflow.system.LauncherAppInfo
import io.github.kerneldroid.hyperflow.system.NavWriteResult
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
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
import kotlin.math.roundToInt

private val HyperOsDecelEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

@Composable
fun HyperFlowRootScreen(viewModel: HyperFlowViewModel) {
    val config by viewModel.config.collectAsStateWithLifecycle()
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val launchers by viewModel.launchers.collectAsStateWithLifecycle()
    val navMessage by viewModel.lastNavMessage.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    var showAbout by rememberSaveable { mutableStateOf(false) }
    val scrollBehavior = MiuixScrollBehavior()

    BackHandler(enabled = showAbout) {
        showAbout = false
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

    val topTitle = when {
        showAbout -> stringResource(R.string.about_title)
        pagerState.currentPage == 0 -> stringResource(R.string.app_name)
        else -> stringResource(R.string.tab_settings)
    }

    HyperFlowTheme(themeMode = config.themeMode) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = topTitle,
                    scrollBehavior = scrollBehavior,
                    navigationIcon = {
                        AnimatedVisibility(
                            visible = showAbout,
                            enter = fadeIn(tween(220, easing = HyperOsDecelEasing)) +
                                scaleIn(
                                    initialScale = 0.85f,
                                    animationSpec = tween(220, easing = HyperOsDecelEasing)
                                ),
                            exit = fadeOut(tween(160)) +
                                scaleOut(targetScale = 0.85f, animationSpec = tween(160))
                        ) {
                            IconButton(
                                onClick = { showAbout = false },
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
                    visible = !showAbout,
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
                .nestedScroll(scrollBehavior.nestedScrollConnection)

            AnimatedContent(
                targetState = showAbout,
                transitionSpec = {
                    if (targetState) {
                        (slideInHorizontally(
                            animationSpec = tween(320, easing = HyperOsDecelEasing)
                        ) { fullWidth -> fullWidth / 3 } +
                            fadeIn(tween(240, easing = HyperOsDecelEasing))) togetherWith
                            (slideOutHorizontally(
                                animationSpec = tween(320, easing = HyperOsDecelEasing)
                            ) { fullWidth -> -fullWidth / 6 } +
                                fadeOut(tween(180)))
                    } else {
                        (slideInHorizontally(
                            animationSpec = tween(300, easing = HyperOsDecelEasing)
                        ) { fullWidth -> -fullWidth / 6 } +
                            fadeIn(tween(220, easing = HyperOsDecelEasing))) togetherWith
                            (slideOutHorizontally(
                                animationSpec = tween(300, easing = HyperOsDecelEasing)
                            ) { fullWidth -> fullWidth / 3 } +
                                fadeOut(tween(180)))
                    }
                },
                label = "HyperFlowPageTransition"
            ) { isAbout ->
                if (isAbout) {
                    AboutScreen(
                        snapshot = snapshot,
                        modifier = listModifier,
                        contentPadding = innerPadding
                    )
                } else {
                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 1,
                        modifier = Modifier.fillMaxSize()
                    ) { page ->
                        if (page == 0) {
                            LauncherTab(
                                config = config,
                                snapshot = snapshot,
                                launchers = launchers,
                                viewModel = viewModel,
                                modifier = listModifier,
                                contentPadding = innerPadding
                            )
                        } else {
                            SettingsTab(
                                config = config,
                                snapshot = snapshot,
                                viewModel = viewModel,
                                onOpenAbout = { showAbout = true },
                                modifier = listModifier,
                                contentPadding = innerPadding
                            )
                        }
                    }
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
private fun LauncherTab(
    config: HyperFlowConfig,
    snapshot: HyperOsStateSnapshot,
    launchers: List<LauncherAppInfo>,
    viewModel: HyperFlowViewModel,
    modifier: Modifier,
    contentPadding: PaddingValues
) {
    val context = LocalContext.current
    val backendName = snapshot.privilegeBackendName
    val targetLauncherLabel = launchers.firstOrNull {
        it.packageName == config.targetLauncherPackage
    }?.label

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

    val dotColor = when {
        !snapshot.accessibilityEnabled -> MiuixTheme.colorScheme.error
        config.enabled -> MiuixTheme.colorScheme.primary
        else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
    }

    val hasNavPrivilege = snapshot.writeSecureSettingsGranted ||
        snapshot.shizukuStatus == ShizukuStatus.AUTHORIZED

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
        CircleToSearchAvailability.NOT_SUPPORTED ->
            stringResource(R.string.cts_status_unsupported)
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
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
            start = 12.dp,
            end = 12.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(dotColor)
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

                    LaunchedEffect(launchers, config.targetLauncherPackage) {
                        if (config.targetLauncherPackage.isBlank() && launchers.isNotEmpty()) {
                            viewModel.setTargetLauncher(launchers.first().packageName)
                        }
                    }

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

        if (config.bypassMode == BypassMode.NATIVE_BRIDGE) {
            item {
                SmallTitle(text = stringResource(R.string.section_redirect))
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
                    SliderPreference(
                        value = config.redirectDelayMs.toFloat(),
                        onValueChange = { viewModel.setRedirectDelayMs(it.roundToInt()) },
                        valueRange = 0f..400f,
                        title = stringResource(R.string.redirect_delay_title),
                        summary = stringResource(R.string.redirect_delay_value, config.redirectDelayMs)
                    )
                }
            }
        } else {
            item {
                SmallTitle(text = stringResource(R.string.section_nav_bar))
                Card(modifier = Modifier.fillMaxWidth()) {
                    if (!hasNavPrivilege) {
                        ArrowPreference(
                            title = stringResource(R.string.nav_need_priv_title),
                            summary = stringResource(R.string.nav_need_priv_summary, backendName),
                            startAction = { PrefIcon(HyperFlowIcons.KeyRounded) },
                            onClick = { copyAdbCommand(context) }
                        )
                    }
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
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    } else {
                        SwitchPreference(
                            title = stringResource(R.string.nav_hide_pill_title),
                            summary = stringResource(R.string.nav_hide_pill_summary),
                            checked = config.hideGestureLine,
                            onCheckedChange = { viewModel.setHideGestureLine(it) }
                        )
                    }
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

            // Circle to Search Card with live detection & test button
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

                    if (!cts.googleIsDefaultAssistant && cts.googleAppInstalled) {
                        ArrowPreference(
                            title = stringResource(R.string.cts_assistant_settings_title),
                            summary = stringResource(R.string.cts_assistant_settings_summary),
                            onClick = { HyperOsDiagnostics.openDefaultAssistantSettings(context) }
                        )
                    }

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
                    SwitchPreference(
                        title = stringResource(R.string.edge_bottom_nav_title),
                        checked = config.edgeBottomNav,
                        onCheckedChange = { viewModel.setEdgeBottomNav(it) }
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
                        title = stringResource(R.string.edge_highlight_zones_title),
                        checked = config.showTouchZonesDebug,
                        onCheckedChange = { viewModel.setShowTouchZonesDebug(it) }
                    )
                }
            }

            item {
                SmallTitle(text = stringResource(R.string.section_geometry))
                Card(modifier = Modifier.fillMaxWidth()) {
                    SliderPreference(
                        value = config.edgeWidthDp.toFloat(),
                        onValueChange = { viewModel.setEdgeWidthDp(it.roundToInt()) },
                        valueRange = 12f..40f,
                        title = stringResource(R.string.geometry_edge_width_title),
                        summary = stringResource(R.string.geometry_dp_value, config.edgeWidthDp)
                    )
                    SliderPreference(
                        value = config.sideBottomOffsetDp.toFloat(),
                        onValueChange = { viewModel.setSideBottomOffsetDp(it.roundToInt()) },
                        valueRange = 0f..320f,
                        title = stringResource(R.string.geometry_side_bottom_offset_title),
                        summary = stringResource(R.string.geometry_dp_value, config.sideBottomOffsetDp)
                    )
                    SliderPreference(
                        value = config.bottomHeightDp.toFloat(),
                        onValueChange = { viewModel.setBottomHeightDp(it.roundToInt()) },
                        valueRange = 12f..36f,
                        title = stringResource(R.string.geometry_bottom_height_title),
                        summary = stringResource(R.string.geometry_dp_value, config.bottomHeightDp)
                    )
                    SliderPreference(
                        value = config.swipeThresholdDp.toFloat(),
                        onValueChange = { viewModel.setSwipeThresholdDp(it.roundToInt()) },
                        valueRange = 24f..90f,
                        title = stringResource(R.string.geometry_swipe_threshold_title),
                        summary = stringResource(R.string.geometry_dp_value, config.swipeThresholdDp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(
    config: HyperFlowConfig,
    snapshot: HyperOsStateSnapshot,
    viewModel: HyperFlowViewModel,
    onOpenAbout: () -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues
) {
    val context = LocalContext.current
    val backendName = snapshot.privilegeBackendName
    var selectedLanguage by remember { mutableStateOf(AppLocaleManager.getCurrentLanguage(context)) }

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
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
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
                }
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

                ArrowPreference(
                    title = stringResource(R.string.about_title),
                    summary = stringResource(
                        R.string.about_summary,
                        BuildConfig.VERSION_NAME,
                        BuildConfig.VERSION_CODE
                    ),
                    startAction = { PrefIcon(HyperFlowIcons.InfoRounded) },
                    onClick = onOpenAbout
                )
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
