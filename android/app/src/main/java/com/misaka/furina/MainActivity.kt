package com.misaka.furina

import android.net.Uri
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.misaka.furina.service.EventService
import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.misaka.furina.data.AppContainer
import com.misaka.furina.ui.chat.ChatScreen
import com.misaka.furina.ui.home.HomeScreen
import com.misaka.furina.ui.im.ImChatScreen
import com.misaka.furina.ui.sessions.SessionListScreen
import com.misaka.furina.ui.theme.FurinaTheme

class MainActivity : ComponentActivity() {
    private val openSession = androidx.compose.runtime.mutableStateOf<String?>(null)
    private val openIm = androidx.compose.runtime.mutableStateOf<String?>(null)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openSession.value = intent.getStringExtra("open_session_id")
        openIm.value = intent.getStringExtra("open_im_id")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openSession.value = intent?.getStringExtra("open_session_id")
        openIm.value = intent?.getStringExtra("open_im_id")
        setContent {
            FurinaTheme {
                val ctx = LocalContext.current
                val permLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { /* 拒绝也不阻塞使用，只是收不到通知 */ }

                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED
                    ) {
                        permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    // 已配对且开着后台推送 → 拉起前台服务
                    val bg = AppContainer.prefs.getBoolean("bg_push", true)
                    if (AppContainer.isPaired && bg) {
                        runCatching { EventService.Controller.start(ctx) }
                    }
                }
                FurinaNavHost(
                    openSessionId = openSession.value,
                    onSessionOpened = { openSession.value = null },
                    openImId = openIm.value,
                    onImOpened = { openIm.value = null }
                )
            }
        }
    }
}

@Composable
private fun FurinaNavHost(
    openSessionId: String? = null,
    onSessionOpened: () -> Unit = {},
    openImId: String? = null,
    onImOpened: () -> Unit = {}
) {
    val nav = rememberNavController()
    val start = "home"

    LaunchedEffect(openImId) {
        if (!openImId.isNullOrBlank() && AppContainer.isPaired) {
            nav.navigate("imchat/$openImId?title=${Uri.encode("对话")}") { launchSingleTop = true }
            onImOpened()
        }
    }

    LaunchedEffect(openSessionId) {
        if (!openSessionId.isNullOrBlank() && AppContainer.isPaired) {
            nav.navigate("chat/$openSessionId?title=${Uri.encode("对话")}") { launchSingleTop = true }
            onSessionOpened()
        }
    }

    NavHost(navController = nav, startDestination = start) {
        composable("home") {
            HomeScreen(
                onOpenAgentSessions = { nav.navigate("sessions") },
                onOpenIm = { id, title -> nav.navigate("imchat/$id?title=${Uri.encode(title)}") }
            )
        }
        composable(
            "imchat/{convId}?title={title}",
            arguments = listOf(
                navArgument("convId") { type = NavType.StringType },
                navArgument("title") { type = NavType.StringType; defaultValue = "对话" }
            )
        ) { entry ->
            ImChatScreen(
                convId = entry.arguments?.getString("convId").orEmpty(),
                rawTitle = entry.arguments?.getString("title").orEmpty().ifBlank { "对话" },
                onBack = { nav.popBackStack() }
            )
        }
        composable("sessions") {
            SessionListScreen(
                onOpenSession = { id, title ->
                    nav.navigate("chat/$id?title=${Uri.encode(title)}")
                },
                onUnpair = {
                    AppContainer.clearSession()
                    nav.navigate("home") { popUpTo(0) }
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
