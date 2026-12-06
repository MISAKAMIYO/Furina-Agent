package com.misaka.furina.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast

/**
 * 轻量 Markdown 渲染：覆盖模型输出里最常见的语法
 * （标题 / 列表 / 代码块 / 行内代码 / 引用 / 表格 / 加粗斜体删除线 / 链接），
 * 不引第三方依赖，保证手机端阅读效果贴近电脑端。
 */
private sealed interface MdBlock {
    data class Paragraph(val text: String) : MdBlock
    data class Heading(val level: Int, val text: String) : MdBlock
    data class BulletList(val items: List<String>, val ordered: Boolean) : MdBlock
    data class Code(val lang: String, val code: String) : MdBlock
    data class Quote(val text: String) : MdBlock
    data class Table(val header: List<String>, val rows: List<List<String>>) : MdBlock
    data object Rule : MdBlock
}

private val HEADING_RE = Regex("^(#{1,6})\\s+(.*)$")
private val BULLET_RE = Regex("^[-*+]\\s+(.*)$")
private val ORDERED_RE = Regex("^\\d{1,3}[.)]\\s+(.*)$")
private val RULE_RE = Regex("^(-{3,}|\\*{3,}|_{3,})$")
private val TABLE_SEP_RE = Regex("^\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?$")

private fun splitTableRow(line: String): List<String> =
    line.trim().removePrefix("|").removeSuffix("|").split("|").map { it.trim() }

private fun parseBlocks(source: String): List<MdBlock> {
    val lines = source.replace("\r\n", "\n").split("\n")
    val blocks = mutableListOf<MdBlock>()
    val para = mutableListOf<String>()

    fun flushParagraph() {
        if (para.isNotEmpty()) {
            blocks.add(MdBlock.Paragraph(para.joinToString("\n")))
            para.clear()
        }
    }

    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()
        when {
            trimmed.isEmpty() -> {
                flushParagraph()
                i++
            }

            trimmed.startsWith("```") -> {
                flushParagraph()
                val lang = trimmed.removePrefix("```").trim()
                val code = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    code.add(lines[i])
                    i++
                }
                if (i < lines.size) i++ // 跳过收尾的 ```
                blocks.add(MdBlock.Code(lang, code.joinToString("\n")))
            }

            HEADING_RE.matches(trimmed) -> {
                flushParagraph()
                val m = HEADING_RE.find(trimmed)!!
                blocks.add(MdBlock.Heading(m.groupValues[1].length, m.groupValues[2].trim()))
                i++
            }

            RULE_RE.matches(trimmed) -> {
                flushParagraph()
                blocks.add(MdBlock.Rule)
                i++
            }

            trimmed.startsWith(">") -> {
                flushParagraph()
                val quoted = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quoted.add(lines[i].trim().removePrefix(">").trim())
                    i++
                }
                blocks.add(MdBlock.Quote(quoted.joinToString("\n")))
            }

            BULLET_RE.matches(trimmed) || ORDERED_RE.matches(trimmed) -> {
                flushParagraph()
                val ordered = ORDERED_RE.matches(trimmed)
                val re = if (ordered) ORDERED_RE else BULLET_RE
                val items = mutableListOf<String>()
                while (i < lines.size && re.matches(lines[i].trim())) {
                    items.add(re.find(lines[i].trim())!!.groupValues[1].trim())
                    i++
                }
                blocks.add(MdBlock.BulletList(items, ordered))
            }

            // 表格：本行有 |，且下一行是 |---|---| 分隔行
            trimmed.contains('|') && i + 1 < lines.size && TABLE_SEP_RE.matches(lines[i + 1].trim()) -> {
                flushParagraph()
                val header = splitTableRow(trimmed)
                val rows = mutableListOf<List<String>>()
                i += 2
                while (i < lines.size && lines[i].contains('|') && lines[i].isNotBlank()) {
                    rows.add(splitTableRow(lines[i]))
                    i++
                }
                blocks.add(MdBlock.Table(header, rows))
            }

            else -> {
                para.add(trimmed)
                i++
            }
        }
    }
    flushParagraph()
    return blocks
}

/** 行内样式：`**加粗**`、`*斜体*`、`` `代码` ``、`~~删除线~~`、`[文字](链接)`。 */
private fun AnnotatedString.Builder.appendInline(
    raw: String,
    linkColor: Color,
    codeBg: Color
) {
    var i = 0
    while (i < raw.length) {
        val c = raw[i]
        when {
            raw.startsWith("**", i) -> {
                val end = raw.indexOf("**", i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(raw.substring(i + 2, end))
                    }
                    i = end + 2
                } else {
                    append(c); i++
                }
            }

            raw.startsWith("~~", i) -> {
                val end = raw.indexOf("~~", i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                        append(raw.substring(i + 2, end))
                    }
                    i = end + 2
                } else {
                    append(c); i++
                }
            }

            c == '`' -> {
                val end = raw.indexOf('`', i + 1)
                if (end > i + 1) {
                    withStyle(
                        SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)
                    ) { append(" ${raw.substring(i + 1, end)} ") }
                    i = end + 1
                } else {
                    append(c); i++
                }
            }

            c == '[' -> {
                val close = raw.indexOf(']', i + 1)
                val open = if (close > i && close + 1 < raw.length && raw[close + 1] == '(') {
                    raw.indexOf(')', close + 2)
                } else -1
                if (close > i && open > close) {
                    val label = raw.substring(i + 1, close)
                    val url = raw.substring(close + 2, open)
                    withLink(
                        LinkAnnotation.Url(
                            url,
                            TextLinkStyles(
                                style = SpanStyle(
                                    color = linkColor,
                                    textDecoration = TextDecoration.Underline
                                )
                            )
                        )
                    ) { append(label) }
                    i = open + 1
                } else {
                    append(c); i++
                }
            }

            c == '*' && !raw.startsWith("**", i) -> {
                val end = raw.indexOf('*', i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(raw.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append(c); i++
                }
            }

            else -> {
                append(c); i++
            }
        }
    }
}

@Composable
private fun inlineText(raw: String, contentColor: Color): AnnotatedString {
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    return remember(raw, contentColor, linkColor, codeBg) {
        buildAnnotatedString {
            appendInline(raw, linkColor, codeBg)
        }
    }
}

@Composable
fun MarkdownText(
    text: String,
    modifier: Modifier = Modifier,
    contentColor: Color = MaterialTheme.colorScheme.onSurface
) {
    val blocks = remember(text) { parseBlocks(text) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { block -> MarkdownBlock(block, contentColor) }
    }
}

@Composable
private fun MarkdownBlock(block: MdBlock, contentColor: Color) {
    val body = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp)
    when (block) {
        is MdBlock.Paragraph -> Text(
            inlineText(block.text, contentColor),
            style = body,
            color = contentColor
        )

        is MdBlock.Heading -> Text(
            inlineText(block.text, contentColor),
            style = when (block.level) {
                1 -> MaterialTheme.typography.titleLarge
                2 -> MaterialTheme.typography.titleMedium
                3 -> MaterialTheme.typography.titleSmall
                else -> body
            }.copy(fontWeight = FontWeight.Bold),
            color = contentColor,
            modifier = Modifier.padding(top = 2.dp)
        )

        is MdBlock.BulletList -> Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            block.items.forEachIndexed { index, item ->
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        if (block.ordered) "${index + 1}." else "•",
                        modifier = Modifier.widthIn(min = 22.dp),
                        style = body,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        inlineText(item, contentColor),
                        style = body,
                        color = contentColor,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        is MdBlock.Code -> CodeBlockView(block.lang, block.code, contentColor)

        is MdBlock.Quote -> Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min)
        ) {
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
            )
            Spacer(Modifier.width(8.dp))
            Text(
                inlineText(block.text, MaterialTheme.colorScheme.onSurfaceVariant),
                style = body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
        }

        MdBlock.Rule -> HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
        )

        is MdBlock.Table -> TableView(block, contentColor)
    }
}

@Composable
private fun CodeBlockView(lang: String, code: String, contentColor: Color) {
    val clipboard = LocalClipboardManager.current
    val ctx = LocalContext.current
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(vertical = 6.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                lang.ifBlank { "代码" },
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            IconButton(
                onClick = {
                    clipboard.setText(AnnotatedString(code))
                    Toast.makeText(ctx, "代码已复制", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    Icons.Default.ContentCopy,
                    contentDescription = "复制代码",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            Text(
                code,
                modifier = Modifier.padding(horizontal = 10.dp),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                ),
                color = contentColor
            )
        }
    }
}

@Composable
private fun TableView(table: MdBlock.Table, contentColor: Color) {
    val hairline = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .border(0.5.dp, hairline, RoundedCornerShape(10.dp))
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            table.header.forEach { cell ->
                Text(
                    inlineText(cell, contentColor),
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        table.rows.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(thickness = 0.5.dp, color = hairline)
            Row(Modifier.fillMaxWidth()) {
                row.forEach { cell ->
                    Text(
                        inlineText(cell, contentColor),
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor
                    )
                }
            }
        }
    }
}
