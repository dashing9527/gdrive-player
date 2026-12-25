package com.jackma.driveplayer.ui

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.jackma.driveplayer.GDrivePlayerApp
import com.jackma.driveplayer.data.model.AuthState
import com.jackma.driveplayer.ui.browser.BrowserScreen
import com.jackma.driveplayer.ui.login.LoginScreen
import com.jackma.driveplayer.ui.profile.SettingsScreen
import com.jackma.driveplayer.ui.viewer.AudioPlayerScreen
import com.jackma.driveplayer.ui.viewer.ImageViewerScreen
import com.jackma.driveplayer.ui.viewer.VideoPlayerScreen

@Composable
fun GDriveNavHost() {
    val authState by GDrivePlayerApp.instance.authManager.authState.collectAsState()

    if (authState !is AuthState.SignedIn) {
        LoginScreen()
        return
    }

    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = "browser"
    ) {
        composable("browser") {
            BrowserScreen(
                onOpenVideo = { file ->
                    val encodedId = Uri.encode(file.id)
                    val encodedName = Uri.encode(file.name)
                    navController.navigate("video/$encodedId/$encodedName")
                },
                onOpenImage = { file ->
                    val encodedId = Uri.encode(file.id)
                    navController.navigate("image/$encodedId")
                },
                onOpenAudio = { file ->
                    val encodedId = Uri.encode(file.id)
                    navController.navigate("audio/$encodedId")
                },
                onOpenSettings = {
                    navController.navigate("settings")
                }
            )
        }

        composable("settings") {
            SettingsScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = "video/{fileId}/{fileName}",
            arguments = listOf(
                navArgument("fileId") { type = NavType.StringType },
                navArgument("fileName") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val fileId = Uri.decode(backStackEntry.arguments?.getString("fileId").orEmpty())
            val fileName = Uri.decode(backStackEntry.arguments?.getString("fileName").orEmpty())
            VideoPlayerScreen(
                fileId = fileId,
                fileName = fileName,
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = "image/{fileId}",
            arguments = listOf(
                navArgument("fileId") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val fileId = Uri.decode(backStackEntry.arguments?.getString("fileId").orEmpty())
            ImageViewerScreen(
                fileId = fileId,
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = "audio/{fileId}",
            arguments = listOf(
                navArgument("fileId") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val fileId = Uri.decode(backStackEntry.arguments?.getString("fileId").orEmpty())
            AudioPlayerScreen(
                fileId = fileId,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
