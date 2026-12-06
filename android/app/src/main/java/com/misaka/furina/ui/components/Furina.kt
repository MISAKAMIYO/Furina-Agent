package com.misaka.furina.ui.components

import androidx.compose.foundation.Image
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import com.misaka.furina.R

/** 芙宁娜素材集中管理（均为透明 PNG，放在 drawable-nodpi）。 */
object Furina {
    // 统一使用电脑端那张 Q 版芙宁娜（去掉白底后的大头贴）
    val avatar = R.drawable.furina_avatar
    val hero = R.drawable.furina_hero
    val happy = avatar
    val cheer = avatar
    val think = avatar
    val sleep = avatar
    val wave = avatar
    val hydro = avatar
    val sing = avatar
    val shy = avatar
    val proud = avatar
}

@Composable
fun FurinaImage(res: Int, size: Dp, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(id = res),
        contentDescription = null,
        modifier = modifier.size(size),
        contentScale = ContentScale.Fit
    )
}

@Composable
fun FurinaAvatar(size: Dp = 48.dp, res: Int = Furina.avatar) {
    Image(
        painter = painterResource(id = res),
        contentDescription = null,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color(0xFFEAF6FF)),
        contentScale = ContentScale.Crop
    )
}

/**
 * 对话气泡：助手消息头像贴在气泡左上角，用户消息靠右无头像。
 * 圆角 18dp + 朝向说话人的小尾巴，配色/字号向电脑端聊天页对齐。
 * markdown = true 时按 Markdown 渲染；长按任意气泡可复制原文。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatBubble(
    text: String,
    mine: Boolean,
    modifier: Modifier = Modifier,
    avatar: Int = Furina.avatar,
    avatarSize: Dp = 28.dp,
    maxWidthFraction: Float = 0.78f,
    markdown: Boolean = false
) {
    val shape = RoundedCornerShape(
        topStart = 18.dp,
        topEnd = 18.dp,
        bottomEnd = if (mine) 6.dp else 18.dp,
        bottomStart = if (mine) 18.dp else 6.dp
    )
    val clipboard = LocalClipboardManager.current
    val ctx = LocalContext.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val bubbleMax = maxWidth * maxWidthFraction
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
            verticalAlignment = Alignment.Top
        ) {
            if (!mine) {
                // 头像与气泡首行对齐（顶部对齐，稍微下移 1dp 视觉更稳）
                FurinaAvatar(avatarSize, avatar)
                Spacer(Modifier.width(8.dp))
            }
            Box(
                Modifier
                    .padding(top = if (mine) 0.dp else 1.dp)
                    .widthIn(max = bubbleMax)
                    .then(if (mine) Modifier else Modifier.shadow(1.dp, shape))
                    .background(
                        if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                        shape
                    )
                    .then(
                        if (mine) Modifier
                        else Modifier.border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f), shape)
                    )
                    .combinedClickable(
                        onClick = {},
                        onLongClick = {
                            clipboard.setText(AnnotatedString(text))
                            Toast.makeText(ctx, "已复制", Toast.LENGTH_SHORT).show()
                        }
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                if (!mine && text.isBlank()) {
                    TypingDots(MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (markdown) {
                    MarkdownText(
                        text,
                        contentColor = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                    )
                } else {
                    Text(
                        text,
                        color = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp)
                    )
                }
            }
        }
    }
}

/** 等待回复时的三点跳动动画。 */
@Composable
private fun TypingDots(color: Color) {
    val transition = rememberInfiniteTransition(label = "typing")
    Row(
        Modifier.height(18.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { index ->
            val alpha by transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = keyframes {
                        durationMillis = 900
                        0.25f at (index * 150)
                        1f at (index * 150 + 300)
                        0.25f at 900
                    },
                    repeatMode = RepeatMode.Restart
                ),
                label = "dot$index"
            )
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = alpha))
            )
        }
    }
}

/** 卡通按钮：胶囊底 + 左侧 Q 版芙宁娜，点击有水波感。 */
@Composable
fun CartoonButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    image: Int = Furina.happy,
    enabled: Boolean = true,
    imageSize: Dp = 34.dp
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .clip(shape)
            .background(
                if (enabled) Brush.horizontalGradient(listOf(Color(0xFF4A9BE8), Color(0xFF7FE3F0)))
                else Brush.horizontalGradient(listOf(Color(0xFFB9C6D6), Color(0xFFD6E2EE)))
            )
            .clickable(enabled = enabled) { onClick() }
            .padding(start = 6.dp, end = 18.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            painter = painterResource(id = image),
            contentDescription = null,
            modifier = Modifier
                .size(imageSize)
                .clip(CircleShape)
                .background(Color(0x33FFFFFF)),
            contentScale = ContentScale.Fit
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text,
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold
        )
    }
}

/** 首页顶部横幅：渐变 + 白裙芙宁娜 + 问候语。 */
@Composable
fun FurinaHero(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    art: Int = Furina.hero
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(148.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF1B3B6F), Color(0xFF2E7FC2), Color(0xFF6FD3E8))))
    ) {
        Column(
            Modifier
                .align(Alignment.CenterStart)
                .padding(start = 18.dp, end = 120.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(title, color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Color(0xFFD6F0FF), style = MaterialTheme.typography.bodySmall)
        }
        Image(
            painter = painterResource(id = art),
            contentDescription = null,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 6.dp)
                .size(150.dp),
            contentScale = ContentScale.Fit
        )
    }
}

/** 列表项卡片：左边卡通头像，右边标题/摘要。 */
@Composable
fun CartoonRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    avatar: Int = Furina.avatar,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable { onClick() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FurinaAvatar(46.dp, avatar)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        trailing?.invoke()
    }
}

@Composable
fun SectionTitle(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
        FurinaImage(Furina.hydro, 22.dp)
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    }
}
