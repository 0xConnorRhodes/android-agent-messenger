package com.connor.agentmessenger.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.mikepenz.markdown.compose.LocalMarkdownColors
import com.mikepenz.markdown.compose.LocalMarkdownDimens
import com.mikepenz.markdown.compose.LocalMarkdownPadding
import com.mikepenz.markdown.compose.LocalMarkdownTypography
import com.mikepenz.markdown.compose.elements.MarkdownBulletList
import com.mikepenz.markdown.compose.elements.MarkdownCodeFence
import com.mikepenz.markdown.compose.elements.MarkdownHeader
import com.mikepenz.markdown.compose.elements.MarkdownOrderedList
import com.mikepenz.markdown.compose.elements.MarkdownParagraph
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.ast.ASTNode

/**
 * Block-quote renderer that shows the WHOLE quote.
 *
 * The stock `MarkdownBlockQuote` from multiplatform-markdown-renderer 0.27.0
 * uses `node.findChildOfType(PARAGRAPH)`, so a multi-paragraph quote
 * (`> a` / `>` / `> b`) renders only its FIRST paragraph and silently drops
 * the rest — agent replies that quote back multi-paragraph text looked
 * truncated even though the stored message was complete. This component
 * renders every block-level child of the quote node.
 */
@Composable
fun FullMarkdownBlockQuote(
    content: String,
    node: ASTNode,
    style: TextStyle = LocalMarkdownTypography.current.quote,
) {
    val blockQuoteColor = LocalMarkdownColors.current.text
    val blockQuoteThickness = LocalMarkdownDimens.current.blockQuoteThickness
    val blockQuote = LocalMarkdownPadding.current.blockQuote
    val blockQuoteText = LocalMarkdownPadding.current.blockQuoteText
    val blockQuoteBar = LocalMarkdownPadding.current.blockQuoteBar

    Column(
        modifier = Modifier
            .drawBehind {
                drawLine(
                    color = blockQuoteColor,
                    strokeWidth = blockQuoteThickness.toPx(),
                    start = Offset(
                        blockQuoteBar.calculateStartPadding(LayoutDirection.Ltr).toPx(),
                        blockQuoteBar.calculateTopPadding().toPx(),
                    ),
                    end = Offset(
                        blockQuoteBar.calculateStartPadding(LayoutDirection.Ltr).toPx(),
                        size.height - blockQuoteBar.calculateBottomPadding().toPx(),
                    ),
                )
            }
            .padding(blockQuote),
    ) {
        RenderQuoteChildren(content, node.children, style, blockQuoteText)
    }
}

/** Renders block-level children of a block quote, spacing between them. */
@Composable
private fun RenderQuoteChildren(
    content: String,
    children: List<ASTNode>,
    style: TextStyle,
    blockQuoteText: PaddingValues,
) {
    var rendered = 0
    @Composable fun gap() {
        if (rendered++ > 0) Spacer(Modifier.height(8.dp))
    }
    children.forEach { child ->
        when (child.type) {
            MarkdownElementTypes.PARAGRAPH -> {
                gap()
                MarkdownParagraph(
                    content,
                    child,
                    modifier = Modifier.padding(blockQuoteText),
                    style = style,
                )
            }
            MarkdownElementTypes.ORDERED_LIST -> {
                gap()
                MarkdownOrderedList(content, child, style = LocalMarkdownTypography.current.ordered)
            }
            MarkdownElementTypes.UNORDERED_LIST -> {
                gap()
                MarkdownBulletList(content, child, style = LocalMarkdownTypography.current.bullet)
            }
            MarkdownElementTypes.BLOCK_QUOTE -> {
                gap()
                FullMarkdownBlockQuote(content, child, style)
            }
            MarkdownElementTypes.CODE_FENCE -> {
                gap()
                MarkdownCodeFence(content, child)
            }
            MarkdownElementTypes.ATX_1 -> {
                gap()
                MarkdownHeader(content, child, LocalMarkdownTypography.current.h1)
            }
            MarkdownElementTypes.ATX_2 -> {
                gap()
                MarkdownHeader(content, child, LocalMarkdownTypography.current.h2)
            }
            MarkdownElementTypes.ATX_3 -> {
                gap()
                MarkdownHeader(content, child, LocalMarkdownTypography.current.h3)
            }
            MarkdownElementTypes.ATX_4 -> {
                gap()
                MarkdownHeader(content, child, LocalMarkdownTypography.current.h4)
            }
            MarkdownElementTypes.ATX_5 -> {
                gap()
                MarkdownHeader(content, child, LocalMarkdownTypography.current.h5)
            }
            MarkdownElementTypes.ATX_6 -> {
                gap()
                MarkdownHeader(content, child, LocalMarkdownTypography.current.h6)
            }
            // WHITE_SPACE / EOL separators carry no visible content; any other
            // unknown block recurses into children so nothing is silently
            // dropped (mirrors the stock renderer's top-level fallback for
            // types it has no component for, e.g. GFM tables).
            else -> RenderQuoteChildren(content, child.children, style, blockQuoteText)
        }
    }
}
