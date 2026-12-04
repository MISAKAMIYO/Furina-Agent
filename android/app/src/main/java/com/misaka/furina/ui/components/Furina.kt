package com.misaka.furina.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.misaka.furina.R

/** 芙宁娜素材集中管理（均为透明 PNG，放在 drawable-nodpi）。 */
object Furina {
    val avatar = R.drawable.furina_avatar
    val happy = R.drawable.furina_happy
    val cheer = R.drawable.furina_cheer
    val think = R.drawable.furina_think
    val sleep = R.drawable.furina_sleep
    val wave = R.drawable.furina_wave
    val hydro = R.drawable.furina_hydro
    val sing = R.drawable.furina_sing
    val shy = R.drawable.furina_shy
    val proud = R.drawable.furina_proud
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
    art: Int = Furina.cheer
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
            .background(Color.White)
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
