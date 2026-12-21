package com.onip.cartoonip.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import com.onip.cartoonip.data.AppContainer
import com.onip.cartoonip.ui.capture.CaptureScreen
import com.onip.cartoonip.ui.home.HomeScreen
import com.onip.cartoonip.ui.journal.JournalScreen
import com.onip.cartoonip.ui.login.LoginScreen
import com.onip.cartoonip.ui.overview.OverviewScreen
import com.onip.cartoonip.ui.profile.ProfileScreen
import com.onip.cartoonip.ui.reperage.ReperageFormScreen
import com.onip.cartoonip.ui.reperage.ReperageScreen
import com.onip.cartoonip.ui.team.AttendanceScreen
import com.onip.cartoonip.ui.team.TeamScreen

@Composable
fun CartoOnipNavHost(navController: NavHostController = rememberNavController()) {
    val session by AppContainer.sessionManager.session.collectAsState()
    val startDestination = if (session != null) Routes.HOME else Routes.LOGIN
    val context = LocalContext.current

    val onNavigate: (String) -> Unit = { route ->
        if (route == Routes.LOGIN) {
            navController.navigate(Routes.LOGIN) { popUpTo(0) }
        } else {
            navController.navigate(route)
        }
    }

    // Session fermée en cours d'utilisation (expirée, ou déconnexion) : retour à la connexion.
    LaunchedEffect(session) {
        if (session == null && navController.currentDestination?.route != Routes.LOGIN) {
            navController.navigate(Routes.LOGIN) { popUpTo(0) }
        }
    }

    NavHost(navController = navController, startDestination = startDestination) {
        composable(Routes.LOGIN) {
            LoginScreen(
                onLoginSuccess = {
                    navController.navigate(Routes.HOME) {
                        popUpTo(Routes.LOGIN) { inclusive = true }
                    }
                },
            )
        }
        composable(Routes.HOME) {
            HomeScreen(onNavigate = onNavigate)
        }
        composable(Routes.CAPTURE) {
            CaptureScreen(onNavigate = onNavigate)
        }
        composable(Routes.REPERAGE) {
            ReperageScreen(
                onBack = { navController.popBackStack() },
                onNew = { navController.navigate(Routes.REPERAGE_FORM) },
                onEdit = { id ->
                    // Fiche déjà envoyée au serveur : plus modifiable sur le téléphone (la
                    // correction se fait depuis le tableau de bord).
                    if (AppContainer.siteStore.get(id)?.syncedAt != null) {
                        Toast.makeText(context, LOCKED_MESSAGE, Toast.LENGTH_LONG).show()
                    } else {
                        navController.navigate(Routes.reperageFormEdit(id))
                    }
                },
                onVisitSite = { zoneSiteId -> navController.navigate(Routes.reperageFormForSite(zoneSiteId)) },
            )
        }
        composable(
            route = Routes.REPERAGE_FORM_FOR_SITE,
            arguments = listOf(navArgument("zoneSiteId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val zoneSiteId = backStackEntry.arguments?.getString("zoneSiteId")
            ReperageFormScreen(onBack = { navController.popBackStack() }, zoneSiteId = zoneSiteId)
        }
        composable(Routes.REPERAGE_FORM) {
            // Nouvelle fiche sans site choisi : pour le chef d'équipe, un site non prévu.
            ReperageFormScreen(onBack = { navController.popBackStack() }, freeSite = true)
        }
        composable(
            route = Routes.REPERAGE_FORM_EDIT,
            arguments = listOf(navArgument("siteId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val id = backStackEntry.arguments?.getString("siteId")
            ReperageFormScreen(onBack = { navController.popBackStack() }, editId = id)
        }
        composable(
            route = Routes.CAPTURE_EDIT,
            arguments = listOf(navArgument("householdId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val id = backStackEntry.arguments?.getString("householdId")
            // Après « Mettre à jour », retour au Journal d'où la modification est partie (au lieu
            // d'en empiler un nouveau, que la touche Retour ramenait sur la fiche modifiée).
            CaptureScreen(
                onNavigate = { route ->
                    if (route != Routes.JOURNAL || !navController.popBackStack(Routes.JOURNAL, false)) onNavigate(route)
                },
                editId = id,
            )
        }
        composable(
            route = Routes.CAPTURE_PARCELLE,
            arguments = listOf(navArgument("householdId") { type = NavType.StringType }),
        ) { backStackEntry ->
            CaptureScreen(onNavigate = onNavigate, parcelleFrom = backStackEntry.arguments?.getString("householdId"))
        }
        composable(Routes.JOURNAL) {
            JournalScreen(
                onAddToParcelle = { id -> navController.navigate(Routes.captureParcelle(id)) },
                onBack = { navController.popBackStack() },
                onEdit = { id ->
                    if (AppContainer.captureStore.get(id)?.syncedAt != null) {
                        Toast.makeText(context, LOCKED_MESSAGE, Toast.LENGTH_LONG).show()
                    } else {
                        navController.navigate(Routes.captureEdit(id))
                    }
                },
            )
        }
        composable(Routes.OVERVIEW) {
            OverviewScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.TEAM) {
            TeamScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.ATTENDANCE) {
            AttendanceScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.PROFILE) {
            ProfileScreen(
                onBack = { navController.popBackStack() },
                onLogout = { onNavigate(Routes.LOGIN) },
            )
        }
    }
}

// Une donnée synchronisée ne se modifie plus sur le téléphone : la version du serveur fait foi.
private const val LOCKED_MESSAGE = "Déjà envoyé au serveur : cette fiche ne peut plus être modifiée sur le téléphone. Demandez la correction depuis le tableau de bord."
