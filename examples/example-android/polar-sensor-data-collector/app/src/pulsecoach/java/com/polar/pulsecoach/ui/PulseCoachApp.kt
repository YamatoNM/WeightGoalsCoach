package com.polar.pulsecoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.Divider
import androidx.compose.material.Icon
import androidx.compose.material.Scaffold
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import com.polar.pulsecoach.ui.auth.LoginScreen
import com.polar.pulsecoach.ui.auth.RegisterScreen
import com.polar.pulsecoach.ui.auth.RootViewModel
import com.polar.pulsecoach.ui.profile.ProfileScreen
import com.polar.pulsecoach.ui.settings.BackupScreen
import com.polar.pulsecoach.ui.settings.RemindersScreen
import com.polar.pulsecoach.ui.settings.SensorScreen
import com.polar.pulsecoach.ui.settings.SettingsScreen
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.polar.pulsecoach.ui.body.BodyScreen
import com.polar.pulsecoach.ui.coach.CoachScreen
import com.polar.pulsecoach.ui.goals.GoalsScreen
import com.polar.pulsecoach.ui.screens.HeartScreen
import com.polar.pulsecoach.ui.screens.TodayScreen
import com.polar.pulsecoach.ui.sessions.SessionDetailScreen
import com.polar.pulsecoach.ui.sessions.SessionDetailViewModel
import com.polar.pulsecoach.ui.sessions.SessionsScreen
import com.polar.pulsecoach.ui.workout.WorkoutScreen
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseText

/** The six tabs of the design's bottom bar, in order. */
enum class PulseTab(val route: String, val label: String, val icon: ImageVector) {
    Today("today", "Today", Icons.Outlined.GridView),
    Heart("heart", "Heart", Icons.Outlined.FavoriteBorder),
    Sessions("sessions", "Sessions", Icons.Outlined.Timer),
    Body("body", "Body", Icons.Outlined.MonitorWeight),
    Coach("coach", "Coach", Icons.Outlined.ChatBubbleOutline),
    Goals("goals", "Goals", Icons.Outlined.TrackChanges)
}

private object Routes {
    const val LOGIN = "login"
    const val REGISTER = "register"
    const val SETTINGS = "settings"
    const val EDIT_PROFILE = "settings/profile"
    const val SENSOR = "settings/sensor"
    const val BACKUP = "settings/backup"
    const val REMINDERS = "settings/reminders"
    const val WORKOUT = "workout"
    const val SESSION = "sessions/{${SessionDetailViewModel.ARG_ID}}"
    fun session(id: Long) = "sessions/$id"
}

/** Picks the flow from the session: signed out → auth, new account → profile setup, else the tabs. */
@Composable
/**
 * [openTab] is a tab route to show once the main screens are up (from a reminder notification);
 * [onTabOpened] clears it so it opens only once.
 */
fun PulseCoachApp(openTab: String? = null, onTabOpened: () -> Unit = {}, rootViewModel: RootViewModel = hiltViewModel()) {
    val session by rootViewModel.session.collectAsState()
    Box(
        Modifier
            .fillMaxSize()
            .background(PulseColors.Background)
    ) {
        val s = session
        when {
            s == null -> AuthFlow()
            !s.profile.profileCompleted -> Box(Modifier.statusBarsPadding()) { ProfileScreen(setup = true, onDone = {}) }
            else -> MainFlow(openTab, onTabOpened)
        }
    }
}

@Composable
private fun AuthFlow() {
    val navController = rememberNavController()
    NavHost(navController, startDestination = Routes.LOGIN, modifier = Modifier.statusBarsPadding()) {
        composable(Routes.LOGIN) { LoginScreen(onCreateAccount = { navController.navigate(Routes.REGISTER) }) }
        composable(Routes.REGISTER) {
            RegisterScreen(onBackToLogin = { if (!navController.popBackStack()) navController.navigate(Routes.LOGIN) })
        }
    }
}

@Composable
private fun MainFlow(requestedTab: String?, onTabOpened: () -> Unit) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentDestination = backStack?.destination
    val selectedTab = PulseTab.values().firstOrNull { tab ->
        currentDestination?.hierarchy?.any { it.route == tab.route } == true
    }

    val openTab: (PulseTab) -> Unit = { tab ->
        navController.navigate(tab.route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(requestedTab) {
        PulseTab.values().firstOrNull { it.route == requestedTab }?.let(openTab)
        if (requestedTab != null) onTabOpened()
    }

    Scaffold(
        backgroundColor = PulseColors.Background,
        bottomBar = {
            // Settings, workout and session detail are full-screen, without the tab bar.
            if (selectedTab != null) {
                PulseBottomBar(
                    selected = selectedTab,
                    onSelect = openTab
                )
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = PulseTab.Today.route,
            modifier = Modifier
                .padding(innerPadding)
                .statusBarsPadding()
        ) {
            composable(PulseTab.Today.route) {
                TodayScreen(
                    onOpenCoach = { openTab(PulseTab.Coach) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onOpenSensor = { navController.navigate(Routes.SENSOR) },
                    // "Start session" on Today opens the live Workout screen.
                    onOpenSessions = { navController.navigate(Routes.WORKOUT) { launchSingleTop = true } }
                )
            }
            composable(PulseTab.Heart.route) { HeartScreen() }
            composable(PulseTab.Sessions.route) {
                SessionsScreen(
                    onStartWorkout = { navController.navigate(Routes.WORKOUT) { launchSingleTop = true } },
                    onOpenSession = { navController.navigate(Routes.session(it)) }
                )
            }
            composable(PulseTab.Body.route) { BodyScreen() }
            composable(PulseTab.Coach.route) { CoachScreen(onOpenSettings = { navController.navigate(Routes.SETTINGS) }) }
            composable(PulseTab.Goals.route) { GoalsScreen(onOpenCoach = { openTab(PulseTab.Coach) }) }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onBack = { navController.popBackStack() },
                    onEditProfile = { navController.navigate(Routes.EDIT_PROFILE) },
                    onOpenSensor = { navController.navigate(Routes.SENSOR) },
                    onOpenBackup = { navController.navigate(Routes.BACKUP) },
                    onOpenReminders = { navController.navigate(Routes.REMINDERS) }
                )
            }
            composable(Routes.EDIT_PROFILE) { ProfileScreen(setup = false, onDone = { navController.popBackStack() }) }
            composable(Routes.SENSOR) { SensorScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.BACKUP) { BackupScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.REMINDERS) { RemindersScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.WORKOUT) {
                WorkoutScreen(
                    onClose = { navController.popBackStack() },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) }
                )
            }
            composable(
                Routes.SESSION,
                arguments = listOf(navArgument(SessionDetailViewModel.ARG_ID) { type = NavType.LongType })
            ) { SessionDetailScreen(onBack = { navController.popBackStack() }) }
        }
    }
}

@Composable
private fun PulseBottomBar(selected: PulseTab, onSelect: (PulseTab) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(PulseColors.NavBackground)
            .navigationBarsPadding()
    ) {
        Divider(color = PulseColors.Border, thickness = 1.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp)
        ) {
            PulseTab.values().forEach { tab ->
                val isSelected = tab == selected
                val color = if (isSelected) PulseColors.Accent else PulseColors.NavInactive
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp)
                        .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelect(tab) }),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
                ) {
                    Icon(tab.icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.height(4.dp))
                    Text(
                        tab.label,
                        color = color,
                        style = PulseText.NavLabel.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        )
                    )
                }
            }
        }
    }
}

/** Shared screen frame: eyebrow label + big title, with the body below. Filled in by later steps. */
@Composable
fun PulseScreenFrame(
    eyebrow: String,
    title: String,
    trailing: @Composable () -> Unit = {},
    content: @Composable () -> Unit = {}
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(PulseColors.Background)
            .padding(start = 20.dp, end = 20.dp, top = 24.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(eyebrow.uppercase(), style = PulseText.Eyebrow, color = PulseColors.TextMuted)
                Spacer(Modifier.height(4.dp))
                Text(title, style = PulseText.ScreenTitle, color = PulseColors.Text)
            }
            trailing()
        }
        Spacer(Modifier.height(16.dp))
        Box(Modifier.fillMaxSize()) { content() }
    }
}
