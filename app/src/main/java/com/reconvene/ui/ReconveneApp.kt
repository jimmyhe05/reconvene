package com.reconvene.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.reconvene.ui.chat.PrivateChatScreen
import com.reconvene.ui.create.CreatePodScreen
import com.reconvene.ui.discover.DiscoverScreen
import com.reconvene.ui.group.GroupScreen
import com.reconvene.ui.groups.GroupsScreen
import com.reconvene.ui.navigation.BlockedPeopleRoute
import com.reconvene.ui.navigation.CreatePodRoute
import com.reconvene.ui.navigation.DiscoverRoute
import com.reconvene.ui.navigation.GroupRoute
import com.reconvene.ui.navigation.GroupsRoute
import com.reconvene.ui.navigation.MeetingSafelyRoute
import com.reconvene.ui.navigation.PodDetailRoute
import com.reconvene.ui.navigation.PrivateChatRoute
import com.reconvene.ui.navigation.ProfileRoute
import com.reconvene.ui.navigation.TermsRoute
import com.reconvene.ui.navigation.TopLevelDestination
import com.reconvene.ui.pod.PodDetailScreen
import com.reconvene.ui.profile.BlockedPeopleScreen
import com.reconvene.ui.profile.MeetingSafelyScreen
import com.reconvene.ui.profile.ProfileScreen
import com.reconvene.ui.terms.TermsGate
import com.reconvene.ui.terms.TermsScreen
import com.reconvene.ui.theme.ReconveneTheme

private const val MAX_NAV_LABEL_SCALE = 1.5f

// podToOpen is a pod a tapped reminder asks for; it's opened over whatever is showing.
@Composable
fun ReconveneApp(podToOpen: String? = null, onPodOpened: () -> Unit = {}) {
    val navController = rememberNavController()
    LaunchedEffect(podToOpen) {
        if (podToOpen != null) {
            navController.navigate(PodDetailRoute(podToOpen)) { launchSingleTop = true }
            onPodOpened()
        }
    }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val onTopLevel = currentDestination == null ||
        TopLevelDestination.entries.any { tab -> currentDestination.hasRoute(tab.route::class) }

    Scaffold(
        bottomBar = {
            if (onTopLevel) {
                ReconveneBottomBar(
                    currentDestination = currentDestination,
                    onTabSelected = navController::navigateToTab,
                )
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = DiscoverRoute,
            modifier = Modifier
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
        ) {
            composable<DiscoverRoute> {
                DiscoverScreen(
                    onCreatePod = dropUnlessResumed { navController.navigate(CreatePodRoute) },
                    onSignIn = { navController.navigateToTab(TopLevelDestination.PROFILE) },
                    // Single top, so a quick double tap opens the pod once.
                    onOpenPod = { podId, walkMinutes ->
                        navController.navigate(PodDetailRoute(podId, walkMinutes)) { launchSingleTop = true }
                    },
                )
            }
            composable<GroupsRoute> {
                GroupsScreen(
                    onSignIn = { navController.navigateToTab(TopLevelDestination.PROFILE) },
                    onOpenGroup = { groupId -> navController.navigate(GroupRoute(groupId)) { launchSingleTop = true } },
                )
            }
            composable<ProfileRoute> {
                ProfileScreen(
                    onOpenPod = { podId -> navController.navigate(PodDetailRoute(podId)) { launchSingleTop = true } },
                    onOpenBlocked = dropUnlessResumed { navController.navigate(BlockedPeopleRoute) },
                    onOpenSafety = dropUnlessResumed { navController.navigate(MeetingSafelyRoute) },
                    onOpenTerms = dropUnlessResumed { navController.navigate(TermsRoute) },
                )
            }
            composable<CreatePodRoute> {
                CreatePodScreen(
                    onBack = dropUnlessResumed { navController.popBackStack() },
                    // The new pod replaces the form, so Back from it goes to Discover.
                    onCreated = { podId ->
                        navController.navigate(PodDetailRoute(podId, justCreated = true)) {
                            popUpTo<CreatePodRoute> { inclusive = true }
                        }
                    },
                )
            }
            composable<PodDetailRoute> {
                PodDetailScreen(
                    onBack = dropUnlessResumed { navController.popBackStack() },
                    onOpenGroup = { groupId -> navController.navigate(GroupRoute(groupId)) { launchSingleTop = true } },
                )
            }
            composable<GroupRoute> { entry ->
                val groupId = entry.toRoute<GroupRoute>().groupId
                GroupScreen(
                    onBack = dropUnlessResumed { navController.popBackStack() },
                    onOpenPod = { podId -> navController.navigate(PodDetailRoute(podId)) { launchSingleTop = true } },
                    onOpenPrivateChat = { otherUid ->
                        navController.navigate(PrivateChatRoute(groupId, otherUid)) { launchSingleTop = true }
                    },
                )
            }
            composable<PrivateChatRoute> {
                PrivateChatScreen(onBack = dropUnlessResumed { navController.popBackStack() })
            }
            composable<BlockedPeopleRoute> {
                BlockedPeopleScreen(onBack = dropUnlessResumed { navController.popBackStack() })
            }
            composable<MeetingSafelyRoute> {
                MeetingSafelyScreen(onBack = dropUnlessResumed { navController.popBackStack() })
            }
            composable<TermsRoute> {
                TermsScreen(onBack = dropUnlessResumed { navController.popBackStack() })
            }
        }
    }
    TermsGate()
}

@Composable
private fun ReconveneBottomBar(
    currentDestination: NavDestination?,
    onTabSelected: (TopLevelDestination) -> Unit,
) {
    val colors = ReconveneTheme.colors
    // A hairline on top and no pill behind the selected tab: it's marked by ink over muted grey.
    val itemColors = NavigationBarItemDefaults.colors(
        selectedIconColor = colors.ink,
        selectedTextColor = colors.ink,
        unselectedIconColor = colors.inkMuted,
        unselectedTextColor = colors.inkMuted,
        indicatorColor = Color.Transparent,
    )
    Column {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        NavigationBar(containerColor = colors.canvas, tonalElevation = 0.dp) {
            TopLevelDestination.entries.forEach { tab ->
                val selected = currentDestination?.hierarchy?.any { it.hasRoute(tab.route::class) } == true
                NavigationBarItem(
                    selected = selected,
                    onClick = { onTabSelected(tab) },
                    icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                    label = { NavLabel(tab.label) },
                    colors = itemColors,
                )
            }
        }
    }
}

// Nav labels stop growing at 1.5x so they still fit at the largest font sizes.
@Composable
private fun NavLabel(@StringRes text: Int) {
    val style = MaterialTheme.typography.labelMedium
    val fontScale = LocalDensity.current.fontScale
    val shrink = if (fontScale > MAX_NAV_LABEL_SCALE) MAX_NAV_LABEL_SCALE / fontScale else 1f
    Text(
        text = stringResource(text),
        style = style.copy(fontSize = style.fontSize * shrink, lineHeight = style.lineHeight * shrink),
    )
}

private fun NavController.navigateToTab(tab: TopLevelDestination) {
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Preview
@Composable
private fun ReconveneAppPreview() {
    ReconveneTheme {
        ReconveneApp()
    }
}
