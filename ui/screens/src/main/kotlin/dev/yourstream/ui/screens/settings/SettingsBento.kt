package dev.yourstream.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yourstream.ui.core.Haptic
import dev.yourstream.ui.core.ListRow
import dev.yourstream.ui.core.LocalMangaStyle
import dev.yourstream.ui.core.focusHighlight
import dev.yourstream.ui.core.initials
import dev.yourstream.ui.core.inkPanel
import dev.yourstream.ui.core.rememberHaptics
import dev.yourstream.ui.screens.R
import dev.yourstream.ui.screens.player.label

private val TelegramBlue = Color(0xFF2AABEE)

internal val LocalBentoCompactTile = compositionLocalOf { false }
internal val LocalBentoGrouped = compositionLocalOf { false }

internal data class BentoOption<T>(
    val value: T,
    val label: String,
    val testLabel: String = label,
)

@Composable
internal fun bentoSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
    checkedTrackColor = MaterialTheme.colorScheme.primary,
    checkedBorderColor = Color.Transparent,
    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    uncheckedBorderColor = MaterialTheme.colorScheme.outlineVariant,
)

@Composable
internal fun BentoSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
    highlighted: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val manga = LocalMangaStyle.current
    val effectiveShape = if (manga) MaterialTheme.shapes.large else shape
    val colors = MaterialTheme.colorScheme
    val border = if (manga) {
        null
    } else if (highlighted) {
        BorderStroke(1.25.dp, colors.primary.copy(alpha = 0.85f))
    } else {
        BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.75f))
    }
    val styledModifier = modifier
        .inkPanel(effectiveShape, border = if (highlighted) 1.5.dp else 1.dp)
        .let { if (onClick != null) it.focusHighlight(effectiveShape) else it }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = styledModifier,
            shape = effectiveShape,
            color = colors.surfaceContainer,
            border = border,
            content = content,
        )
    } else {
        Surface(
            modifier = styledModifier,
            shape = effectiveShape,
            color = colors.surfaceContainer,
            border = border,
            content = content,
        )
    }
}

@Composable
internal fun BentoPill(
    text: String,
    accent: Boolean = false,
) {
    val manga = LocalMangaStyle.current
    val colors = MaterialTheme.colorScheme
    val shape = if (manga) MaterialTheme.shapes.small else CircleShape
    val bg = if (accent) colors.primaryContainer else colors.surfaceContainerHigh
    val fg = if (accent) colors.onPrimaryContainer else colors.onSurfaceVariant
    Surface(
        shape = shape,
        color = bg,
        border = BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
        )
    }
}

@Composable
internal fun BentoThemeSwatches() {
    val colors = MaterialTheme.colorScheme
    val accent = if (LocalMangaStyle.current) colors.tertiary else TelegramBlue
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.size(5.dp).clip(CircleShape).background(colors.primary))
            Box(Modifier.size(5.dp).clip(CircleShape).background(colors.secondary))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.size(5.dp).clip(CircleShape).background(accent))
            Box(Modifier.size(5.dp).clip(CircleShape).background(colors.onSurfaceVariant.copy(alpha = 0.55f)))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BentoHubProfileCard(host: SettingsHost) {
    val state = host.state
    val prefs = host.prefs
    val colors = MaterialTheme.colorScheme
    BentoSurface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .testTag("profile"),
        shape = RoundedCornerShape(20.dp),
        onClick = host.onAccount,
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = CircleShape,
                    color = colors.primary,
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (state.signedIn && !state.signedInAs.isNullOrBlank()) {
                            Text(
                                text = initials(state.signedInAs),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.onPrimary,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.AccountCircle,
                                contentDescription = null,
                                tint = colors.onPrimary,
                            )
                        }
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = if (state.signedIn) state.signedInAs.orEmpty() else stringResource(R.string.settings_not_signed_in),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (state.signedIn) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(TelegramBlue),
                            )
                        }
                    }
                    Text(
                        text = if (state.signedIn) {
                            stringResource(R.string.settings_account)
                        } else {
                            stringResource(R.string.settings_sign_in_hint)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                )
            }

            FlowRow(
                modifier = Modifier.padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (state.signedIn) {
                    BentoPill(
                        pluralStringResource(R.plurals.indexing_pill_chats, state.enabledSources, state.enabledSources),
                    )
                }
                if (host.links.sync != null) {
                    BentoPill(
                        text = stringResource(if (state.syncOn) R.string.settings_pill_sync_on else R.string.settings_pill_sync_off),
                        accent = state.syncOn,
                    )
                }
                val themeText = when {
                    prefs.amoledBlack -> stringResource(R.string.settings_pill_amoled)
                    prefs.theme == ThemeMode.SYSTEM -> stringResource(R.string.settings_theme_system_short)
                    else -> themeLabel(prefs.theme)
                }
                BentoPill("${styleLabel(prefs.style)} · $themeText")
                host.appVersion?.let { version ->
                    BentoPill("v$version")
                }
            }
        }
    }
}

@Composable
internal fun BentoCategoryTile(
    title: String,
    subtitle: String,
    iconSlot: @Composable () -> Unit,
    badge: String?,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BentoSurface(
        modifier = modifier
            .heightIn(min = 108.dp)
            .testTag(tag),
        shape = RoundedCornerShape(18.dp),
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                iconSlot()
                Spacer(Modifier.weight(1f))
                if (!badge.isNullOrBlank()) {
                    BentoPill(badge)
                }
            }
            Column(
                modifier = Modifier.padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BentoPlaybackHeroTile(
    host: SettingsHost,
    onClick: () -> Unit,
) {
    val prefs = host.prefs
    val colors = MaterialTheme.colorScheme
    val highlightPill = when {
        prefs.appAudioDecodersFirst -> stringResource(R.string.settings_pill_ffmpeg)
        prefs.dolbyVisionFallback -> stringResource(R.string.settings_pill_dv_fallback)
        prefs.matchFrameRate -> stringResource(R.string.settings_pill_frame_sync)
        else -> null
    }
    BentoSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings-page:${SettingsPage.PLAYBACK.name}"),
        shape = RoundedCornerShape(18.dp),
        onClick = onClick,
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = CircleShape,
                    color = colors.surfaceContainerHigh,
                    border = BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.65f)),
                    modifier = Modifier.size(32.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = colors.onSurface,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                )
            }
            Text(
                text = stringResource(SettingsPage.PLAYBACK.title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 10.dp),
            )
            FlowRow(
                modifier = Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BentoPill(stringResource(R.string.settings_pill_seek, prefs.seekSeconds))
                BentoPill(stringResource(R.string.settings_pill_hold, speedLabel(prefs.holdSpeed)))
                BentoPill(prefs.defaultFit.label())
                highlightPill?.let { BentoPill(it, accent = true) }
            }
        }
    }
}

@Composable
internal fun BentoUtilityTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BentoSurface(
        modifier = modifier
            .heightIn(min = 94.dp)
            .testTag(tag),
        shape = RoundedCornerShape(18.dp),
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.onSurface,
            )
            Column(
                modifier = Modifier.padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun BentoPageSummaryStrip(text: String) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
        )
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> BentoSegmentedControl(
    title: String,
    options: List<BentoOption<T>>,
    selected: T,
    tag: String,
    supporting: String? = null,
    pillTagPrefix: String = "choice",
    onSelect: (T) -> Unit,
) {
    val haptics = rememberHaptics()
    val colors = MaterialTheme.colorScheme
    val manga = LocalMangaStyle.current
    val useTrack = options.size <= 4 && options.all { it.label.length <= 14 }
    val trackShape = if (manga) MaterialTheme.shapes.medium else RoundedCornerShape(12.dp)
    val pillShape = if (manga) MaterialTheme.shapes.small else RoundedCornerShape(9.dp)
    val chipShape = if (manga) MaterialTheme.shapes.small else RoundedCornerShape(10.dp)

    BentoSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            supporting?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (useTrack) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    shape = trackShape,
                    color = colors.surfaceContainerLowest,
                    border = BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.6f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        options.forEach { option ->
                            val isSelected = option.value == selected
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 38.dp)
                                    .clip(pillShape)
                                    .background(if (isSelected) colors.primary else Color.Transparent)
                                    .focusHighlight(pillShape)
                                    .clickable(role = Role.RadioButton) {
                                        if (!isSelected) {
                                            haptics.perform(Haptic.SELECT)
                                            onSelect(option.value)
                                        }
                                    }
                                    .testTag("$pillTagPrefix:${option.testLabel}")
                                    .padding(horizontal = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = option.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isSelected) colors.onPrimary else colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            } else {
                FlowRow(
                    modifier = Modifier.padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    options.forEach { option ->
                        val isSelected = option.value == selected
                        Box(
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .clip(chipShape)
                                .background(if (isSelected) colors.primary else colors.surfaceContainerHigh)
                                .then(
                                    if (isSelected) {
                                        Modifier
                                    } else {
                                        Modifier.border(0.5.dp, colors.outlineVariant.copy(alpha = 0.7f), chipShape)
                                    },
                                )
                                .focusHighlight(chipShape)
                                .clickable(role = Role.RadioButton) {
                                    if (!isSelected) {
                                        haptics.perform(Haptic.SELECT)
                                        onSelect(option.value)
                                    }
                                }
                                .testTag("$pillTagPrefix:${option.testLabel}")
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (isSelected) colors.onPrimary else colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun BentoToggleTile(
    title: String,
    icon: ImageVector,
    checked: Boolean,
    tag: String,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val colors = MaterialTheme.colorScheme
    val shape = if (LocalMangaStyle.current) MaterialTheme.shapes.large else RoundedCornerShape(18.dp)
    BentoSurface(
        modifier = modifier
            .heightIn(min = 108.dp)
            .focusHighlight(shape)
            .testTag(tag)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = { next ->
                    haptics.perform(if (next) Haptic.TOGGLE_ON else Haptic.TOGGLE_OFF)
                    onChange(next)
                },
            ),
        shape = RoundedCornerShape(18.dp),
        highlighted = checked,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = if (checked) colors.onSurface else colors.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Switch(
                    checked = checked,
                    onCheckedChange = null,
                    colors = bentoSwitchColors(),
                )
            }
            Column(
                modifier = Modifier.padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(if (checked) R.string.settings_pill_on else R.string.settings_pill_off),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (checked) colors.primary else colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun BentoSwitchCard(
    title: String,
    supporting: String?,
    icon: ImageVector,
    checked: Boolean,
    tag: String,
    onChange: (Boolean) -> Unit,
) {
    val haptics = rememberHaptics()
    val colors = MaterialTheme.colorScheme
    val manga = LocalMangaStyle.current
    val shape = if (manga) MaterialTheme.shapes.large else RoundedCornerShape(16.dp)
    val iconShape = if (manga) MaterialTheme.shapes.small else RoundedCornerShape(10.dp)
    val border = if (manga) {
        null
    } else if (checked) {
        BorderStroke(1.dp, colors.outline.copy(alpha = 0.7f))
    } else {
        BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.75f))
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .inkPanel(shape, border = if (checked) 1.25.dp else 1.dp)
            .focusHighlight(shape)
            .testTag(tag)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = { next ->
                    haptics.perform(if (next) Haptic.TOGGLE_ON else Haptic.TOGGLE_OFF)
                    onChange(next)
                },
            ),
        shape = shape,
        color = colors.surfaceContainer,
        border = border,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = iconShape,
                color = colors.surfaceContainerHigh,
                modifier = Modifier.size(36.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = if (checked) colors.onSurface else colors.onSurfaceVariant,
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                supporting?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Switch(
                checked = checked,
                onCheckedChange = null,
                colors = bentoSwitchColors(),
            )
        }
    }
}

@Composable
internal fun BentoActionRow(
    title: String,
    supporting: String?,
    icon: ImageVector?,
    tag: String? = null,
    onClick: (() -> Unit)? = null,
) {
    if (LocalBentoGrouped.current) {
        ListRow(
            title = title,
            supporting = supporting,
            leading = icon?.let { { Icon(it, contentDescription = null) } },
            onClick = onClick,
            trailing = onClick?.let {
                {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            modifier = if (tag != null) Modifier.testTag(tag) else Modifier,
        )
        return
    }
    val colors = MaterialTheme.colorScheme
    val manga = LocalMangaStyle.current
    val iconShape = if (manga) MaterialTheme.shapes.small else RoundedCornerShape(10.dp)
    BentoSurface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .let { if (tag != null) it.testTag(tag) else it },
        shape = RoundedCornerShape(16.dp),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null) {
                Surface(
                    shape = iconShape,
                    color = colors.surfaceContainerHigh,
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = colors.onSurface,
                        )
                    }
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                supporting?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (onClick != null) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                )
            }
        }
    }
}
