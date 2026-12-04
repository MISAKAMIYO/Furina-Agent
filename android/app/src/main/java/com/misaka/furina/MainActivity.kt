package com.misaka.furina

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.misaka.furina.data.AppContainer
import com.misaka.furina.ui.chat.ChatScreen
import com.misaka.furina.ui.pair.PairScreen
import com.misaka.furina.ui.sessions.SessionListScreen
import com.misaka.furina.ui.theme.FurinaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            FurinaTheme { FurinaNavHost() }
        }
    }
}

@Composable
private fun FurinaNavHost() {
    val nav = rememberNavController()
    val start = if (AppContainer.isPaired) "sessions" else "pair"

    NavHost(navController = nav, startDestination = start) {
        composable("pair") {
            PairScreen(
                onPaired = {
                    nav.navigate("sessions") {
                        popUpTo("pair") { inclusive = true }
                    }
                }
            )
        }
        composable("sessions") {
            SessionListScreen(
                onOpenSession = { id, title ->
                    nav.navigate("chat/$id?title=${Uri.encode(title)}")
                },
                onUnpair = {
                    AppContainer.clearSession()
                    nav.navigate("pair") { popUpTo("sessions") { inclusive = true } }
                }
            )
        }
        composable(
            "chat/{sessionId}?title={title}",
            arguments = listOf(
                navArgument("sessionId") { type = NavType.StringType },
                navArgument("title") { type = NavType.StringType; defaultValue = "对话" }
            )
        ) { entry ->
            val sessionId = entry.arguments?.getString("sessionId").orEmpty()
            val title = entry.arguments?.getString("title").orEmpty().ifBlank { "对话" }
            ChatScreen(sessionId = sessionId, rawTitle = title, onBack = { nav.popBackStack() })
        }
    }
}
