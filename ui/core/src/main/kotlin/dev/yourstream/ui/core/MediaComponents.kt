package dev.yourstream.ui.core

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey

/**
 * What a card shows: presentation only. Screens map domain models to this; components never see
 * domain types. [key] must be stable and unique within a list.
 */
@Immutable
data class MediaCardModel(
    val key: String,
    val title: String,
    val subtitle: String? = null,
    /** 0..1 watched; null = not started / not applicable. */
    val progress: Float? = null,
    /** Short label in the corner ("4K", "+3"). */
    val badge: String? = null,
    val posterUrl: String? = null,
    /** One line under the subtitle on wide cards ("12 min left", "Next episode"). */
    val caption: String? = null,
    val watched: Boolean = false,
)

enum class CardStyle { POSTER, WIDE }

/**
 * How cards look app-wide (Settings → Layout → Poster card style): the corner radius (null: the
 * look's own shape) and whether posters show their title underneath.
 */
@Immutable
data class CardLook(val cornerRadius: Dp? = null, val hideLabels: Boolean = false)

val LocalCardLook = staticCompositionLocalOf { CardLook() }

/**
 * A row or grid where some card has a caption line ("Next episode", "★ 7.6"): every card keeps
 * room for one, so all cards are the same height. Rows of uneven cards change height as they
 * scroll sideways (the tallest visible card sets it) and push the rows below up and down.
 */
val LocalReserveCaption = staticCompositionLocalOf { false }

/** NuvioMobile's responsive poster grid column count. */
internal fun posterGridColumns(maxWidth: Dp): Int = when {
    maxWidth >= 1400.dp -> 7
    maxWidth >= 1200.dp -> 6
    maxWidth >= 1000.dp -> 5
    maxWidth >= 840.dp -> 4
    maxWidth >= 320.dp -> 3
    else -> 2
}

/** The height of a poster's text block: 1 line in Classic (Nuvio) or 2 lines in Manga, plus subtitle and optional caption. */
@Composable
private fun posterTextHeight(caption: Boolean): Dp {
    val manga = LocalMangaStyle.current
    val t = MaterialTheme.typography
    fun lh(style: androidx.compose.ui.text.TextStyle) =
        if (style.lineHeight != androidx.compose.ui.unit.TextUnit.Unspecified) style.lineHeight else style.fontSize * 1.35f
    return with(androidx.compose.ui.platform.LocalDensity.current) {
        val topPad = if (manga) 8.dp else 6.dp
        val titleLines = if (manga) 2 else 1
        topPad + lh(t.titleSmall).toDp() * titleLines + lh(t.bodySmall).toDp() + (if (caption) lh(t.labelSmall).toDp() else 0.dp) + 2.dp
    }
}

@Composable
private fun cardShape(): androidx.compose.ui.graphics.Shape =
    LocalCardLook.current.cornerRadius?.let { androidx.compose.foundation.shape.RoundedCornerShape(it) } ?: MaterialTheme.shapes.medium

/**
 * The shared frame of every card: focus lift + border, click, long press / Menu key / "more"
 * button → [actions] menu, one merged accessibility node with the actions as custom actions.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CardFrame(
    model: MediaCardModel,
    onClick: () -> Unit,
    actions: List<CardAction>,
    modifier: Modifier,
    content: @Composable (openMenu: () -> Unit) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val haptics = rememberHaptics()
    val progressText = model.progress?.let { stringResource(R.string.cd_progress, (it * 100).toInt()) }
    val watchedText = if (model.watched) stringResource(R.string.cd_watched) else null
    val description = listOfNotNull(model.title, model.subtitle, model.caption, model.badge, progressText, watchedText).joinToString(", ")
    Box(
        modifier
            .testTag("card:${model.key}")
            .focusHighlight()
            .onPreviewKeyEvent { e ->
                if (actions.isNotEmpty() && e.type == KeyEventType.KeyDown && e.key == Key.Menu) { menu = true; true } else false
            }
            .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = if (actions.isEmpty()) null else ({ haptics.perform(Haptic.LONG_PRESS); menu = true }))
            .semantics(mergeDescendants = true) {
                contentDescription = description
                if (actions.isNotEmpty()) customActions = actions.map { a -> CustomAccessibilityAction(a.label) { a.onClick(); true } }
            },
    ) { content { menu = true } }
    if (menu) CardActionsMenu(model.title, actions) { menu = false }
}

/**
 * NuvioMobile's subtle specular edge + top gloss sheen on cards in Classic mode (no-op in Manga).
 */
@Composable
fun Modifier.nuvioCardDepth(shape: androidx.compose.ui.graphics.Shape): Modifier {
    if (LocalMangaStyle.current) return this
    val dark = 0.2126f * MaterialTheme.colorScheme.surface.red +
        0.7152f * MaterialTheme.colorScheme.surface.green +
        0.0722f * MaterialTheme.colorScheme.surface.blue < 0.5f
    if (!dark) {
        return this.border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f), shape)
    }
    return this
        .border(
            width = 1.dp,
            brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.04f)),
            ),
            shape = shape,
        )
        .drawWithContent {
            drawContent()
            val sheenHeight = size.height * 0.22f
            if (sheenHeight > 0f) {
                val path = when (val o = shape.createOutline(size, layoutDirection, this)) {
                    is androidx.compose.ui.graphics.Outline.Rectangle -> androidx.compose.ui.graphics.Path().apply { addRect(o.rect) }
                    is androidx.compose.ui.graphics.Outline.Rounded -> androidx.compose.ui.graphics.Path().apply { addRoundRect(o.roundRect) }
                    is androidx.compose.ui.graphics.Outline.Generic -> o.path
                }
                clipPath(path) {
                    drawRect(
                        brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                            colors = listOf(Color.White.copy(alpha = 0.05f), Color.Transparent),
                            startY = 0f,
                            endY = sheenHeight,
                        ),
                        size = androidx.compose.ui.geometry.Size(size.width, sheenHeight),
                    )
                }
            }
        }
}

/** A 2:3 poster card: artwork, badges, progress, title and subtitle below. */
@Composable
fun PosterCard(model: MediaCardModel, onClick: () -> Unit, modifier: Modifier = Modifier, actions: List<CardAction> = emptyList()) {
    val manga = LocalMangaStyle.current
    CardFrame(model, onClick, actions, modifier) {
        Column {
            val shape = cardShape()
            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).inkPanel(shape).nuvioCardDepth(shape).clip(shape)) {
                Artwork(model.posterUrl, model.title, Modifier.fillMaxSize())
                Overlays(model)
            }
            // Hidden labels: the title stays in the card's accessibility description. The text
            // block has one fixed height (see LocalReserveCaption): rows do not jump while scrolling.
            val reserve = LocalReserveCaption.current
            if (!LocalCardLook.current.hideLabels) Column(
                Modifier.height(posterTextHeight(reserve || (model.caption != null && model.caption != model.badge)))
                    .padding(top = if (manga) 8.dp else 6.dp, start = 2.dp, end = 2.dp),
            ) {
                Text(model.title, style = MaterialTheme.typography.titleSmall, maxLines = if (manga) 2 else 1, overflow = TextOverflow.Ellipsis)
                model.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                // Why it is here ("Tamil · action · ★ 7.6", "Next episode"), when the screen gives a reason.
                model.caption?.takeIf { it != model.badge }?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

/** A 16:9 card for Continue Watching: title over the artwork, progress along the bottom. */
@Composable
fun WideCard(model: MediaCardModel, onClick: () -> Unit, modifier: Modifier = Modifier, actions: List<CardAction> = emptyList()) {
    val manga = LocalMangaStyle.current
    CardFrame(model, onClick, actions, modifier) {
        val shape = cardShape()
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).inkPanel(shape, border = 1.25.dp).nuvioCardDepth(shape).clip(shape)) {
            Artwork(model.posterUrl, model.title, Modifier.fillMaxSize(), showInitials = false)
            Box(Modifier.fillMaxSize().background(BottomScrim))
            if (manga) {
                Column(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)) {
                    Text(model.title, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    listOfNotNull(model.subtitle, model.caption).joinToString(" · ").ifEmpty { null }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                model.badge?.let { Badge(it, Modifier.align(Alignment.TopStart).padding(8.dp)) }
                model.progress?.let { p ->
                    ProgressLine(p, Modifier.align(Alignment.BottomCenter).fillMaxWidth())
                }
            } else {
                Column(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = if (model.progress == null) 10.dp else 16.dp)) {
                    Text(model.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    model.subtitle?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                model.badge?.let { Badge(it, Modifier.align(Alignment.TopStart).padding(8.dp)) }
                model.caption?.let {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color.Black.copy(alpha = 0.72f),
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                    ) {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
                model.progress?.let { p ->
                    ProgressLine(
                        p,
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                        color = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxScope.Overlays(model: MediaCardModel) {
    model.badge?.let { Badge(it, Modifier.align(Alignment.TopStart).padding(6.dp)) }
    if (model.watched) {
        val manga = LocalMangaStyle.current
        Surface(
            shape = MaterialTheme.shapes.extraSmall,
            color = if (manga) MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.92f) else MaterialTheme.colorScheme.primary,
            border = if (manga) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)) else null,
            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
        ) {
            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp).padding(2.dp),
                tint = if (manga) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimary)
        }
    }
    model.progress?.let { p ->
        ProgressLine(p, Modifier.align(Alignment.BottomCenter).fillMaxWidth(), trackColor = Color.Black.copy(alpha = 0.45f))
    }
}

@Composable
fun Badge(text: String, modifier: Modifier = Modifier) {
    val manga = LocalMangaStyle.current
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = if (manga) MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.92f) else Color.Black.copy(alpha = 0.7f),
        border = if (manga) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)) else null,
        modifier = modifier,
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall,
            color = if (manga) MaterialTheme.colorScheme.onSurface else Color.White,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

/** Either card style, sized for a row. */
@Composable
fun MediaCard(model: MediaCardModel, onClick: () -> Unit, modifier: Modifier = Modifier, style: CardStyle = CardStyle.POSTER, actions: List<CardAction> = emptyList()) =
    if (style == CardStyle.WIDE) WideCard(model, onClick, modifier, actions) else PosterCard(model, onClick, modifier, actions)

@Composable
private fun cardWidth(style: CardStyle) = if (style == CardStyle.WIDE) LocalDimens.current.wideCardWidth else LocalDimens.current.posterWidth

/**
 * A titled horizontal row (Home sections). Generic over the screen's item type: [card] maps an
 * item to what is shown, [onClick] gets the item back. D-pad left/right moves through it; focus
 * returns to the last focused card when the row is re-entered.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun <T> MediaRow(
    title: String,
    items: List<T>,
    card: (T) -> MediaCardModel,
    onClick: (T) -> Unit,
    modifier: Modifier = Modifier,
    style: CardStyle = CardStyle.POSTER,
    actions: (T) -> List<CardAction> = { emptyList() },
    onSeeAll: (() -> Unit)? = null,
    /** Where the row's titles come from, shown by the title ("From Telegram"). */
    tag: String? = null,
) {
    val d = LocalDimens.current
    val manga = LocalMangaStyle.current
    val reserve = items.any { card(it).let { m -> m.caption != null && m.caption != m.badge } }
    Column(
        modifier.fillMaxWidth().testTag("row:$title"),
        verticalArrangement = Arrangement.spacedBy(if (manga) 0.dp else 10.dp),
    ) {
        SectionHeader(title, onSeeAll, tag = tag)
        CompositionLocalProvider(LocalReserveCaption provides reserve) {
            LazyRow(
                Modifier.focusRestorer(),
                contentPadding = if (manga) PaddingValues(horizontal = d.gutter, vertical = 8.dp) else PaddingValues(horizontal = d.gutter),
                horizontalArrangement = Arrangement.spacedBy(d.cardGap),
            ) {
                items(items, key = { card(it).key }) { item -> MediaCard(card(item), { onClick(item) }, Modifier.width(cardWidth(style)), style, actions(item)) }
            }
        }
    }
}

/** A row over Paging: skeleton while the first page loads, hidden when it turns out empty. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun <T : Any> PagedMediaRow(
    title: String,
    items: LazyPagingItems<T>,
    card: (T) -> MediaCardModel,
    onClick: (T) -> Unit,
    modifier: Modifier = Modifier,
    style: CardStyle = CardStyle.POSTER,
    actions: (T) -> List<CardAction> = { emptyList() },
    onSeeAll: (() -> Unit)? = null,
    tag: String? = null,
) {
    val refresh = items.loadState.refresh
    if (items.itemCount == 0) {
        if (refresh is LoadState.Loading) SkeletonRow(title, style, modifier)
        return // empty or failed: the row is simply absent (the screen shows its own state)
    }
    val d = LocalDimens.current
    val manga = LocalMangaStyle.current
    val reserve = items.itemSnapshotList.items.any { card(it).let { m -> m.caption != null && m.caption != m.badge } }
    Column(
        modifier.fillMaxWidth().testTag("row:$title"),
        verticalArrangement = Arrangement.spacedBy(if (manga) 0.dp else 10.dp),
    ) {
        SectionHeader(title, onSeeAll, tag = tag)
        CompositionLocalProvider(LocalReserveCaption provides reserve) {
            LazyRow(
                Modifier.focusRestorer(),
                contentPadding = if (manga) PaddingValues(horizontal = d.gutter, vertical = 8.dp) else PaddingValues(horizontal = d.gutter),
                horizontalArrangement = Arrangement.spacedBy(d.cardGap),
            ) {
                items(items.itemCount, key = items.itemKey { card(it).key }) { i ->
                    items[i]?.let { item -> MediaCard(card(item), { onClick(item) }, Modifier.width(cardWidth(style)), style, actions(item)) }
                }
            }
        }
    }
}

/** An adaptive grid from a plain list (3 columns on phones for posters, matching NuvioMobile). */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun <T> MediaGrid(
    items: List<T>,
    card: (T) -> MediaCardModel,
    onClick: (T) -> Unit,
    modifier: Modifier = Modifier,
    style: CardStyle = CardStyle.POSTER,
    actions: (T) -> List<CardAction> = { emptyList() },
    header: (@Composable () -> Unit)? = null,
) {
    val d = LocalDimens.current
    val manga = LocalMangaStyle.current
    val contentPadding = PaddingValues(
        start = d.gutter,
        top = if (manga) d.gutter else 10.dp,
        end = d.gutter,
        bottom = d.gutter + LocalBottomClearance.current,
    )
    val hGap = if (manga || style != CardStyle.POSTER) d.cardGap else 10.dp
    val vGap = if (manga || style != CardStyle.POSTER) d.rowGap else 16.dp
    if (style == CardStyle.POSTER) {
        BoxWithConstraints(modifier.fillMaxSize()) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(posterGridColumns(maxWidth)),
                modifier = Modifier.fillMaxSize().testTag("grid").focusRestorer(),
                contentPadding = contentPadding,
                horizontalArrangement = Arrangement.spacedBy(hGap),
                verticalArrangement = Arrangement.spacedBy(vGap),
            ) {
                header?.let { h -> item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { h() } }
                items(items, key = { card(it).key }) { item -> MediaCard(card(item), { onClick(item) }, style = style, actions = actions(item)) }
            }
        }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(cardWidth(style)),
            modifier = modifier.fillMaxSize().testTag("grid").focusRestorer(),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(hGap),
            verticalArrangement = Arrangement.spacedBy(vGap),
        ) {
            header?.let { h -> item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { h() } }
            items(items, key = { card(it).key }) { item -> MediaCard(card(item), { onClick(item) }, style = style, actions = actions(item)) }
        }
    }
}

/** An adaptive grid over Paging (long library lists); items load as they scroll in. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun <T : Any> PagedMediaGrid(
    items: LazyPagingItems<T>,
    card: (T) -> MediaCardModel,
    onClick: (T) -> Unit,
    modifier: Modifier = Modifier,
    style: CardStyle = CardStyle.POSTER,
    actions: (T) -> List<CardAction> = { emptyList() },
    header: (@Composable () -> Unit)? = null,
) {
    val d = LocalDimens.current
    val manga = LocalMangaStyle.current
    val contentPadding = PaddingValues(
        start = d.gutter,
        top = if (manga) d.gutter else 10.dp,
        end = d.gutter,
        bottom = d.gutter + LocalBottomClearance.current,
    )
    val hGap = if (manga || style != CardStyle.POSTER) d.cardGap else 10.dp
    val vGap = if (manga || style != CardStyle.POSTER) d.rowGap else 16.dp
    if (style == CardStyle.POSTER) {
        BoxWithConstraints(modifier.fillMaxSize()) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(posterGridColumns(maxWidth)),
                modifier = Modifier.fillMaxSize().testTag("grid").focusRestorer(),
                contentPadding = contentPadding,
                horizontalArrangement = Arrangement.spacedBy(hGap),
                verticalArrangement = Arrangement.spacedBy(vGap),
            ) {
                header?.let { h -> item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { h() } }
                items(items.itemCount, key = items.itemKey { card(it).key }) { i ->
                    items[i]?.let { item -> MediaCard(card(item), { onClick(item) }, style = style, actions = actions(item)) } ?: SkeletonCard(style)
                }
                if (items.loadState.append is LoadState.Loading) items(4) { SkeletonCard(style) }
            }
        }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(cardWidth(style)),
            modifier = modifier.fillMaxSize().testTag("grid").focusRestorer(),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(hGap),
            verticalArrangement = Arrangement.spacedBy(vGap),
        ) {
            header?.let { h -> item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { h() } }
            items(items.itemCount, key = items.itemKey { card(it).key }) { i ->
                items[i]?.let { item -> MediaCard(card(item), { onClick(item) }, style = style, actions = actions(item)) } ?: SkeletonCard(style)
            }
            if (items.loadState.append is LoadState.Loading) items(4) { SkeletonCard(style) }
        }
    }
}

/** A focusable list row (episodes, chats, settings). */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    overline: String? = null,
    progress: Float? = null,
    leading: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    ListItem(
        headlineContent = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        overlineContent = overline?.let { { Text(it) } },
        supportingContent = if (supporting != null || progress != null) {
            {
                Column {
                    supporting?.let { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    progress?.let { ProgressLine(it, Modifier.fillMaxWidth().padding(top = 6.dp), trackColor = MaterialTheme.colorScheme.surfaceVariant) }
                }
            }
        } else null,
        leadingContent = leading,
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = modifier.then(if (onClick != null) Modifier.focusHighlight().combinedClickableCompat(onClick) else Modifier),
    )
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit) = this.combinedClickable(role = Role.Button, onClick = onClick)

/** Section title with an optional count and "See all". */
@Composable
fun SectionHeader(title: String, onSeeAll: (() -> Unit)? = null, count: String? = null, tag: String? = null) {
    val manga = LocalMangaStyle.current
    Column(Modifier.fillMaxWidth()) {
        Row(
            if (manga) Modifier.fillMaxWidth().padding(start = LocalDimens.current.gutter, end = LocalDimens.current.gutter - 8.dp, top = 8.dp)
            else Modifier.fillMaxWidth().padding(horizontal = LocalDimens.current.gutter).heightIn(min = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                if (manga) MangaAccentDot()
                // Where the row's titles come from ("From Telegram").
                tag?.let {
                    if (manga) {
                        Row(
                            Modifier
                                .background(Color.Transparent, RoundedCornerShape(4.dp))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .testTag("row-tag"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(Modifier.size(5.dp).background(MaterialTheme.colorScheme.tertiary, CircleShape))
                            Text(it.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        Text(
                            it.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TelegramBlue,
                            modifier = Modifier
                                .background(TelegramBlue.copy(alpha = 0.14f), CircleShape)
                                .border(0.5.dp, TelegramBlue.copy(alpha = 0.35f), CircleShape)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                .testTag("row-tag"),
                        )
                    }
                }
            }
            count?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 8.dp)) }
            onSeeAll?.let {
                if (manga) {
                    TextButton(onClick = it, modifier = Modifier.focusHighlight()) { Text(stringResource(R.string.ui_see_all)) }
                } else {
                    val seeAll = stringResource(R.string.ui_see_all)
                    Box(
                        Modifier.layout { measurable, constraints ->
                            val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                            val visual = 32.dp.roundToPx()
                            layout(visual, visual) {
                                p.placeRelative((visual - p.width) / 2, (visual - p.height) / 2)
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        IconButton(onClick = it, modifier = Modifier.focusHighlight(CircleShape)) {
                            Box(
                                Modifier.size(32.dp)
                                    .background(MaterialTheme.colorScheme.surfaceContainer, CircleShape)
                                    .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = seeAll,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        if (manga) {
            androidx.compose.material3.HorizontalDivider(
                Modifier.padding(horizontal = LocalDimens.current.gutter).padding(top = 4.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
            )
        }
    }
}

/** Telegram's blue, for "From Telegram" tags and badges. */
val TelegramBlue = Color(0xFF2AABEE)

/** A small overflow button that opens a card's menu (keyboard/touch alternative to long press). */
@Composable
fun MoreButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onClick, modifier = modifier.focusHighlight()) { Icon(Icons.Filled.MoreVert, contentDescription = label) }
}
