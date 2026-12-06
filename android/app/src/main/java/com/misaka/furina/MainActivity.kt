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
import com.misaka.furina.data.Api
import com.misaka.furina.data.AppContainer
import com.misaka.furina.data.MobileEvents
import com.misaka.furina.ui.chat.ChatScreen
import com.misaka.furina.ui.computer.ComputerScreen
import com.misaka.furina.ui.home.HomeScreen
import com.misaka.furina.ui.gomoku.GomokuScreen
import com.misaka.furina.ui.im.ImChatScreen
import com.misaka.furina.ui.imagegen.ImageGenScreen
import com.misaka.furina.ui.likability.LikabilityScreen
import com.misaka.furina.ui.memory.MemoryScreen
import com.misaka.furina.ui.music.MusicRemoteScreen
import com.misaka.furina.ui.music.MusicScreen
import com.misaka.furina.ui.sessions.SessionListScreen
import com.misaka.furina.ui.translate.TranslateScreen
import com.misaka.furina.ui.theme.FurinaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
                    if (AppContainer.isPaired) {
                        runCatching { MobileEvents.start() }
                        if (bg) runCatching { EventService.Controller.start(ctx) }
                        // 静默续签：把旧的有期限 token 换成长期 token，
                        // 免得放久了过期又要重新扫码配对
                        withContext(Dispatchers.IO) { runCatching { Api.refreshToken() } }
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
                onOpenIm = { id, title -> nav.navigate("imchat/$id?title=${Uri.encode(title)}") },
                onOpenMusic = { nav.navigate("music") },
                onOpenGomoku = { nav.navigate("gomoku") },
                onOpenMemory = { nav.navigate("memory") },
                onOpenComputer = { nav.navigate("computer") },
                onOpenLikability = { nav.navigate("likability") },
                onOpenImageGen = { nav.navigate("imagegen") },
                onOpenTranslate = { nav.navigate("translate") },
                onQuickChat = { id, title, draft ->
                    nav.navigate("chat/$id?title=${Uri.encode(title)}&draft=${Uri.encode(draft)}")
                }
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
        composable("music") {
            MusicScreen(
                onBack = { nav.popBackStack() },
                onOpenRemote = { nav.navigate("music/remote") }
            )
        }
        composable("music/remote") {
            MusicRemoteScreen(onBack = { nav.popBackStack() })
        }
        composable("gomoku") {
            GomokuScreen(onBack = { nav.popBackStack() })
        }
        composable("memory") {
            MemoryScreen(onBack = { nav.popBackStack() })
        }
        composable("computer") {
            ComputerScreen(onBack = { nav.popBackStack() })
        }
        composable("likability") {
            LikabilityScreen(onBack = { nav.popBackStack() })
        }
        composable("imagegen") {
            ImageGenScreen(onBack = { nav.popBackStack() })
        }
        composable("translate") {
            TranslateScreen(onBack = { nav.popBackStack() })
        }
        composable(
            "chat/{sessionId}?title={title}&draft={draft}",
            arguments = listOf(
                navArgument("sessionId") { type = NavType.StringType },
                navArgument("title") { type = NavType.StringType; defaultValue = "对话" },
                navArgument("draft") { type = NavType.StringType; defaultValue = "" }
            )
        ) { entry ->
            val sessionId = entry.arguments?.getString("sessionId").orEmpty()
            val title = entry.arguments?.getString("title").orEmpty().ifBlank { "对话" }
            val draft = java.net.URLDecoder.decode(entry.arguments?.getString("draft").orEmpty(), "UTF-8")
            ChatScreen(
                sessionId = sessionId,
                rawTitle = title,
                initialText = draft,
                onBack = { nav.popBackStack() }
            )
        }
    }
}
