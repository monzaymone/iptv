package com.streambox.tv

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.streambox.tv.ui.account.AccountScreen
import com.streambox.tv.ui.components.AuroraBackdrop
import com.streambox.tv.ui.components.StreamBoxWordmark
import com.streambox.tv.ui.home.HomeScreen
import com.streambox.tv.ui.player.PlayerScreen
import com.streambox.tv.ui.profiles.EditProfileScreen
import com.streambox.tv.ui.profiles.LoadingScreen
import com.streambox.tv.ui.profiles.ProfilesScreen
import com.streambox.tv.ui.theme.SbColors
import com.streambox.tv.ui.theme.StreamBoxTheme
import com.streambox.tv.ui.vod.MovieDetailScreen
import com.streambox.tv.ui.vod.SeriesDetailScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            StreamBoxTheme {
                Box(Modifier.fillMaxSize().background(SbColors.Background)) {
                    AuroraBackdrop(Modifier.fillMaxSize())
                    AppNavHost()
                }
            }
        }
    }
}

object Routes {
    const val START = "start"
    const val PROFILES = "profiles"
    const val EDIT = "edit?id={id}"
    const val LOADING = "loading/{pid}"
    const val HOME = "home/{pid}"
    const val MOVIE = "movie/{pid}/{key}"
    const val SERIES = "series/{pid}/{key}"
    const val PLAYER = "player"
    const val ACCOUNT = "account"

    fun edit(id: String? = null) = if (id == null) "edit" else "edit?id=${Uri.encode(id)}"
    fun loading(pid: String) = "loading/${Uri.encode(pid)}"
    fun home(pid: String) = "home/${Uri.encode(pid)}"
    fun movie(pid: String, key: String) = "movie/${Uri.encode(pid)}/${Uri.encode(key)}"
    fun series(pid: String, key: String) = "series/${Uri.encode(pid)}/${Uri.encode(key)}"
}

/** Navigation actions shared by screens. */
class Nav(private val controller: NavHostController) {
    fun back() = controller.popBackStack()
    fun profiles() = controller.navigate(Routes.PROFILES) { popUpTo(0) }
    fun editProfile(id: String? = null) = controller.navigate(Routes.edit(id))
    fun loading(pid: String) = controller.navigate(Routes.loading(pid)) { popUpTo(0) }
    fun home(pid: String) = controller.navigate(Routes.home(pid)) { popUpTo(0) }
    fun movie(pid: String, key: String) = controller.navigate(Routes.movie(pid, key))
    fun series(pid: String, key: String) = controller.navigate(Routes.series(pid, key))
    fun player() = controller.navigate(Routes.PLAYER) { launchSingleTop = true }
    fun account() = controller.navigate(Routes.ACCOUNT) { launchSingleTop = true }
}

@Composable
inline fun <reified VM : ViewModel> appViewModel(key: String? = null, crossinline create: (AppContainer) -> VM): VM {
    val container = LocalContext.current.appContainer
    return viewModel(key = key, factory = viewModelFactory { initializer { create(container) } })
}

@Composable
private fun AppNavHost() {
    val controller = rememberNavController()
    val nav = Nav(controller)
    val container = LocalContext.current.appContainer

    NavHost(navController = controller, startDestination = Routes.START) {
        composable(Routes.START) {
            LaunchedEffect(Unit) {
                val profiles = container.profiles.getAll()
                val last = container.settings.lastProfileIdNow()
                val target = profiles.firstOrNull { it.id == last } ?: profiles.singleOrNull()
                when {
                    profiles.isEmpty() -> controller.navigate(Routes.edit()) { popUpTo(0) }
                    target == null -> nav.profiles()
                    target.lastRefreshed == 0L -> nav.loading(target.id)
                    else -> nav.home(target.id)
                }
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                StreamBoxWordmark(logoSize = 56.dp, fontSize = 36.sp, animated = true)
            }
        }
        composable(Routes.PROFILES) { ProfilesScreen(nav) }
        composable(
            Routes.EDIT,
            arguments = listOf(navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null }),
        ) { entry ->
            EditProfileScreen(nav, entry.arguments?.getString("id"), canGoBack = controller.previousBackStackEntry != null)
        }
        composable(Routes.LOADING) { entry -> LoadingScreen(nav, entry.arguments!!.getString("pid")!!) }
        composable(Routes.HOME) { entry -> HomeScreen(nav, entry.arguments!!.getString("pid")!!) }
        composable(Routes.MOVIE) { entry ->
            MovieDetailScreen(nav, entry.arguments!!.getString("pid")!!, entry.arguments!!.getString("key")!!)
        }
        composable(Routes.SERIES) { entry ->
            SeriesDetailScreen(nav, entry.arguments!!.getString("pid")!!, entry.arguments!!.getString("key")!!)
        }
        composable(Routes.PLAYER) { PlayerScreen(nav) }
        composable(Routes.ACCOUNT) { AccountScreen(nav) }
    }
}
