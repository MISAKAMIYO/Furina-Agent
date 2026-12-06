package com.misaka.furina.ui.gomoku

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.misaka.furina.data.Api
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** 手机五子棋：复用电脑端引擎，玩家执黑先手，AI 执白。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GomokuScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var board by remember { mutableStateOf<List<List<Int>>>(emptyList()) }
    var gameId by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("playing") }
    var winner by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }

    fun applyPayload(obj: JSONObject) {
        val data = obj.optJSONObject("data") ?: return
        gameId = data.optString("game_id", gameId)
        val arr: JSONArray? = data.optJSONArray("board")
        if (arr != null) {
            board = (0 until arr.length()).map { r ->
                val rowArr = arr.optJSONArray(r) ?: JSONArray()
                (0 until rowArr.length()).map { c -> rowArr.optInt(c, 0) }
            }
        }
        status = data.optString("status", "playing")
        winner = data.optString("winner", "")
        message = obj.optString("message", "")
    }

    fun newGame() {
        scope.launch {
            loading = true
            runCatching { withContext(Dispatchers.IO) { Api.gomokuNew() } }
                .onSuccess { applyPayload(it) }
                .onFailure { message = it.message ?: "创建棋局失败" }
            loading = false
        }
    }

    fun play(row: Int, col: Int) {
        if (busy || status != "playing" || board.getOrNull(row)?.getOrNull(col) != 0) return
        busy = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { Api.gomokuMove(gameId, row, col) } }
                .onSuccess { applyPayload(it) }
                .onFailure { message = it.message ?: "落子失败" }
            busy = false
        }
    }

    LaunchedEffect(Unit) { newGame() }

    val statusText = when {
        status == "ended" && winner == "user" -> "你赢了！"
        status == "ended" && winner == "ai" -> "AI 赢了，再来一局？"
        status == "ended" && winner == "draw" -> "平局"
        busy -> "AI 思考中…"
        else -> "你执黑，点棋盘落子"
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            "五子棋",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
                )
            }
        }
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(14.dp))
            Text(
                statusText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            if (message.isNotBlank()) {
                Text(
                    message,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            Spacer(Modifier.height(12.dp))

            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        RoundedCornerShape(16.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (loading) {
                    CircularProgressIndicator()
                } else if (board.isNotEmpty()) {
                    GomokuBoard(board = board, enabled = status == "playing" && !busy, onTap = { r, c -> play(r, c) })
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { newGame() }, enabled = !busy) { Text("重新开始") }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "棋盘和电脑端共用一局，手机落子后 AI 立刻应手。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun GomokuBoard(
    board: List<List<Int>>,
    enabled: Boolean,
    onTap: (Int, Int) -> Unit
) {
    val n = board.size
    val lineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    val blackStone = MaterialTheme.colorScheme.onSurface
    val whiteStone = Color(0xFFF7FBFF)
    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(board, enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    val cell = size.width.toFloat() / n
                    val col = (offset.x / cell).toInt().coerceIn(0, n - 1)
                    val row = (offset.y / cell).toInt().coerceIn(0, n - 1)
                    onTap(row, col)
                }
            }
    ) {
        val cell = size.width / n
        for (i in 0 until n) {
            val p = cell / 2 + i * cell
            drawLine(lineColor, Offset(p, cell / 2), Offset(p, size.height - cell / 2), 1.dp.toPx())
            drawLine(lineColor, Offset(cell / 2, p), Offset(size.width - cell / 2, p), 1.dp.toPx())
        }
        val radius = cell * 0.40f
        for (row in 0 until n) {
            for (col in 0 until n) {
                val v = board[row][col]
                if (v == 0) continue
                val center = Offset(cell / 2 + col * cell, cell / 2 + row * cell)
                if (v == 1) {
                    drawCircle(blackStone, radius, center)
                } else {
                    drawCircle(whiteStone, radius, center)
                    drawCircle(blackStone.copy(alpha = 0.35f), radius, center, style = Stroke(1.dp.toPx()))
                }
            }
        }
    }
}
