package app.grams.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.grams.ui.halftone.HalftoneField
import app.grams.ui.halftone.halftone
import app.grams.ui.theme.Grams
import app.grams.ui.theme.GramsIcons
import app.grams.ui.theme.GramsShapes

// region Press feedback

/** HeroUI's signature press feedback: a quick spring scale to 97%. */
@Composable
fun Modifier.pressScale(interaction: MutableInteractionSource, pressedScale: Float = 0.97f): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow),
        label = "press",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

// endregion

// region Buttons

enum class ButtonVariant { Solid, Flat, Bordered, Light, Ghost }

enum class ButtonSize(val height: Dp, val padding: Dp, val icon: Dp) {
    Sm(34.dp, 12.dp, 16.dp),
    Md(44.dp, 16.dp, 18.dp),
    Lg(52.dp, 20.dp, 20.dp),
}

@Composable
fun HeroButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: ButtonVariant = ButtonVariant.Solid,
    size: ButtonSize = ButtonSize.Md,
    icon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    loading: Boolean = false,
    enabled: Boolean = true,
    shape: Shape = GramsShapes.medium,
) {
    val c = Grams.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val active = enabled && !loading
    val (bg, fg, border) = when (variant) {
        ButtonVariant.Solid -> Triple(c.accent, c.onAccent, null)
        ButtonVariant.Flat -> Triple(c.surfaceAlt, c.foreground, null)
        ButtonVariant.Bordered -> Triple(Color.Transparent, c.foreground, c.border)
        ButtonVariant.Light -> Triple(if (pressed) c.surfaceAlt else Color.Transparent, c.foreground, null)
        ButtonVariant.Ghost -> Triple(if (pressed) c.accent else Color.Transparent, if (pressed) c.onAccent else c.foreground, c.foreground)
    }
    val bgAnimated by animateColorAsState(bg, label = "bg")
    Row(
        modifier = modifier
            .pressScale(interaction)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .heightIn(min = size.height)
            .clip(shape)
            .background(bgAnimated)
            .then(if (border != null) Modifier.border(BorderStroke(1.5.dp, border), shape) else Modifier)
            .clickable(interactionSource = interaction, indication = null, enabled = active, role = Role.Button, onClick = onClick)
            .padding(horizontal = size.padding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            HeroSpinner(size = size.icon, color = fg)
            Spacer(Modifier.width(8.dp))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(size.icon))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = if (size == ButtonSize.Sm) Grams.type.smallStrong else Grams.type.button, color = fg, maxLines = 1)
        if (trailingIcon != null) {
            Spacer(Modifier.width(6.dp))
            Icon(trailingIcon, contentDescription = null, tint = fg, modifier = Modifier.size(size.icon))
        }
    }
}

@Composable
fun HeroIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: ButtonVariant = ButtonVariant.Flat,
    size: Dp = 40.dp,
    enabled: Boolean = true,
    tint: Color? = null,
    container: Color? = null,
) {
    val c = Grams.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bg = container ?: when (variant) {
        ButtonVariant.Solid -> c.accent
        ButtonVariant.Flat -> c.surfaceAlt
        ButtonVariant.Light, ButtonVariant.Ghost -> if (pressed) c.surfaceAlt else Color.Transparent
        ButtonVariant.Bordered -> Color.Transparent
    }
    val fg = tint ?: if (variant == ButtonVariant.Solid) c.onAccent else c.foreground
    Box(
        modifier
            .pressScale(interaction, 0.92f)
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .then(if (variant == ButtonVariant.Bordered) Modifier.border(1.5.dp, c.border, CircleShape) else Modifier)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = fg, modifier = Modifier.size(size * 0.48f))
    }
}

// endregion

// region Surfaces

@Composable
fun Modifier.heroSurface(shape: Shape = GramsShapes.xl, elevated: Boolean = true): Modifier {
    val c = Grams.colors
    return this
        .then(
            if (elevated && !c.isDark) {
                Modifier.shadow(14.dp, shape, ambientColor = c.shadow, spotColor = c.shadow)
            } else {
                Modifier
            },
        )
        .clip(shape)
        .background(c.surface)
        .then(if (c.isDark || !elevated) Modifier.border(1.dp, c.border, shape) else Modifier)
}

@Composable
fun HeroCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(20.dp),
    shape: Shape = GramsShapes.xl,
    elevated: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier
            .then(if (onClick != null) Modifier.pressScale(interaction, 0.985f) else Modifier)
            .heroSurface(shape, elevated)
            .then(
                if (onClick != null) {
                    Modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .padding(padding),
        content = content,
    )
}

@Composable
fun HeroDivider(modifier: Modifier = Modifier, inset: Dp = 0.dp) {
    Box(
        modifier
            .padding(start = inset)
            .fillMaxWidth()
            .height(1.dp)
            .background(Grams.colors.divider),
    )
}

// endregion

// region Selection controls

@Composable
fun HeroSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = Grams.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val track by animateColorAsState(if (checked) c.accent else c.surfaceHigh, label = "track")
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium),
        label = "thumb",
    )
    val thumbWidth by animateDpAsState(if (pressed) 26.dp else 22.dp, label = "thumbWidth")
    Box(
        modifier
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .size(width = 48.dp, height = 28.dp)
            .clip(GramsShapes.pill)
            .background(track)
            .then(
                if (onCheckedChange != null) {
                    Modifier.clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Switch) {
                        onCheckedChange(!checked)
                    }
                } else {
                    Modifier
                },
            )
            .padding(3.dp),
    ) {
        Box(
            Modifier
                .offset(x = if (checked) thumbOffset - (thumbWidth - 22.dp) else thumbOffset)
                .size(width = thumbWidth, height = 22.dp)
                .shadow(3.dp, GramsShapes.pill)
                .clip(GramsShapes.pill)
                .background(if (checked) c.onAccent else Color.White),
        )
    }
}

/** HeroUI "solid" tabs: a grey track with a raised cursor that springs between options. */
@Composable
fun HeroTabs(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    icons: List<ImageVector?>? = null,
    compact: Boolean = false,
) {
    val c = Grams.colors
    BoxWithConstraints(
        modifier
            .clip(GramsShapes.medium)
            .background(c.surfaceAlt)
            .padding(4.dp),
    ) {
        val tabWidth = maxWidth / options.size.coerceAtLeast(1)
        val cursorX by animateDpAsState(
            targetValue = tabWidth * selected,
            animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow),
            label = "cursor",
        )
        val height = if (compact) 32.dp else 38.dp
        Box(
            Modifier
                .offset(x = cursorX)
                .width(tabWidth)
                .height(height)
                .then(if (!c.isDark) Modifier.shadow(4.dp, GramsShapes.small, ambientColor = c.shadow, spotColor = c.shadow) else Modifier)
                .clip(GramsShapes.small)
                .background(if (c.isDark) c.surfaceHigh else c.surface),
        )
        Row(Modifier.fillMaxWidth().height(height)) {
            options.forEachIndexed { index, label ->
                val isSelected = index == selected
                val fg by animateColorAsState(if (isSelected) c.foreground else c.muted, label = "tab")
                Row(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(GramsShapes.small)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab,
                        ) { onSelect(index) },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val icon = icons?.getOrNull(index)
                    if (icon != null) {
                        Icon(icon, null, tint = fg, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(label, style = Grams.type.smallStrong, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun HeroChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    count: Int? = null,
) {
    val c = Grams.colors
    val interaction = remember { MutableInteractionSource() }
    val bg by animateColorAsState(if (selected) c.accent else c.surface, label = "chipBg")
    val fg by animateColorAsState(if (selected) c.onAccent else c.foreground, label = "chipFg")
    Row(
        modifier
            .pressScale(interaction, 0.94f)
            .height(34.dp)
            .clip(GramsShapes.pill)
            .background(bg)
            .border(1.dp, if (selected) c.accent else c.border, GramsShapes.pill)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = Grams.type.smallStrong, color = fg)
        if (count != null) {
            Spacer(Modifier.width(6.dp))
            Text(count.toString(), style = Grams.type.mono, color = if (selected) c.onAccent.copy(alpha = 0.65f) else c.muted)
        }
    }
}

enum class ChipTone { Dot, Solid, Outline }

/** HeroUI "dot" chip for statuses: a small indicator followed by a label. */
@Composable
fun StatusChip(text: String, modifier: Modifier = Modifier, tone: ChipTone = ChipTone.Dot, pulsing: Boolean = false) {
    val c = Grams.colors
    val pulse: androidx.compose.runtime.State<Float>? = if (pulsing) {
        rememberInfiniteTransition(label = "pulse").animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), androidx.compose.animation.core.RepeatMode.Reverse),
            label = "pulse",
        )
    } else {
        null
    }
    val bg = when (tone) {
        ChipTone.Solid -> c.accent
        else -> Color.Transparent
    }
    val fg = if (tone == ChipTone.Solid) c.onAccent else c.foreground
    Row(
        modifier
            .height(26.dp)
            .clip(GramsShapes.pill)
            .background(bg)
            .then(if (tone != ChipTone.Solid) Modifier.border(1.dp, c.border, GramsShapes.pill) else Modifier)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tone == ChipTone.Dot) {
            Box(
                Modifier
                    .size(7.dp)
                    .graphicsLayer { alpha = pulse?.value ?: 1f }
                    .clip(CircleShape)
                    .background(c.foreground),
            )
            Spacer(Modifier.width(7.dp))
        }
        Text(text.uppercase(), style = Grams.type.label, color = fg, maxLines = 1)
    }
}

// endregion

// region Inputs

@Composable
fun HeroInput(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    secure: Boolean = false,
    leadingIcon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    description: String? = null,
    error: String? = null,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    mono: Boolean = false,
) {
    val c = Grams.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val bg by animateColorAsState(if (focused) c.surfaceHigh else c.surfaceAlt, label = "inputBg")
    val textStyle: TextStyle = (if (mono) Grams.type.mono.copy(fontSize = Grams.type.body.fontSize) else Grams.type.body).copy(color = c.foreground)
    Column(modifier) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            textStyle = textStyle,
            cursorBrush = SolidColor(c.foreground),
            interactionSource = interaction,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            visualTransformation = if (secure) PasswordVisualTransformation() else VisualTransformation.None,
            decorationBox = { inner ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .clip(GramsShapes.medium)
                        .background(bg)
                        .then(if (error != null) Modifier.border(1.5.dp, c.foreground, GramsShapes.medium) else Modifier)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (leadingIcon != null) {
                        Icon(leadingIcon, null, tint = c.muted, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(label, style = Grams.type.small, color = if (focused) c.foreground else c.muted)
                        Spacer(Modifier.height(2.dp))
                        Box {
                            if (value.isEmpty() && placeholder != null) {
                                Text(placeholder, style = textStyle.copy(color = c.faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            inner()
                        }
                    }
                    if (trailing != null) {
                        Spacer(Modifier.width(8.dp))
                        trailing()
                    }
                }
            },
        )
        val helper = error ?: description
        if (helper != null) {
            Row(Modifier.padding(start = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (error != null) {
                    Icon(GramsIcons.Alert, null, tint = c.foreground, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(helper, style = Grams.type.small, color = if (error != null) c.foreground else c.muted)
            }
        }
    }
}

// endregion

// region Progress

@Composable
fun HeroSpinner(size: Dp = 22.dp, color: Color = Grams.colors.foreground, stroke: Dp = 2.dp) {
    val transition = rememberInfiniteTransition(label = "spinner")
    val a by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(800, easing = LinearEasing)), label = "a")
    val b by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "b")
    Canvas(Modifier.size(size)) {
        val w = stroke.toPx()
        drawArc(color, startAngle = a, sweepAngle = 100f, useCenter = false, style = Stroke(w, cap = StrokeCap.Round))
        drawArc(color.copy(alpha = 0.35f), startAngle = -b, sweepAngle = 70f, useCenter = false, style = Stroke(w, cap = StrokeCap.Round))
    }
}

/** A pill progress bar whose empty track is a fine halftone screen. */
@Composable
fun HeroProgressBar(progress: Float, modifier: Modifier = Modifier, height: Dp = 8.dp) {
    val c = Grams.colors
    val animated by animateFloatAsState(progress.coerceIn(0f, 1f), animationSpec = tween(350), label = "progress")
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(GramsShapes.pill)
            .background(c.surfaceAlt)
            .halftone(c.ink.copy(alpha = 0.35f), HalftoneField.Linear(Offset(1f, 0f), Offset(0f, 0f)), cell = 3.dp, amount = { 0.55f }),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(animated)
                .clip(GramsShapes.pill)
                .background(c.accent),
        )
    }
}

// endregion

// region Lists and labels

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text.uppercase(), style = Grams.type.label, color = Grams.colors.muted, modifier = Modifier.weight(1f))
        trailing?.invoke(this)
    }
}

@Composable
fun IconTile(icon: ImageVector, modifier: Modifier = Modifier, inverted: Boolean = false, size: Dp = 36.dp) {
    val c = Grams.colors
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(if (inverted) c.accent else c.surfaceAlt),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (inverted) c.onAccent else c.foreground, modifier = Modifier.size(size * 0.5f))
    }
}

/** A titled group of rows, rendered like a HeroUI listbox inside a card. */
@Composable
fun SettingsGroup(
    title: String?,
    modifier: Modifier = Modifier,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        if (title != null) {
            SectionLabel(title, Modifier.padding(start = 6.dp, bottom = 10.dp))
        }
        Column(Modifier.fillMaxWidth().heroSurface(GramsShapes.xl).padding(vertical = 6.dp), content = content)
        if (footer != null) {
            Text(footer, style = Grams.type.small, color = Grams.colors.muted, modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 10.dp))
        }
    }
}

@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = Grams.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bg by animateColorAsState(if (pressed) c.surfaceAlt else Color.Transparent, label = "rowBg")
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .clip(GramsShapes.large)
            .background(bg)
            .then(
                if (onClick != null) {
                    Modifier.clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            IconTile(icon)
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = Grams.type.bodyStrong, color = c.foreground)
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = Grams.type.small, color = c.muted)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        } else if (onClick != null) {
            Spacer(Modifier.width(8.dp))
            Icon(GramsIcons.ChevronRight, null, tint = c.faint, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    SettingsRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        enabled = enabled,
        modifier = modifier,
        onClick = { onCheckedChange(!checked) },
        trailing = { HeroSwitch(checked = checked, onCheckedChange = null, enabled = enabled) },
    )
}

@Composable
fun ValueText(text: String) {
    Text(text, style = Grams.type.small, color = Grams.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp))
}

// endregion

// region Dialog

@Composable
fun HeroDialog(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissText: String = "Cancel",
    icon: ImageVector? = null,
) {
    Dialog(onDismissRequest = onDismiss) {
        HeroCard(Modifier.fillMaxWidth(), padding = PaddingValues(24.dp), shape = GramsShapes.xl) {
            if (icon != null) {
                IconTile(icon, size = 44.dp, inverted = true)
                Spacer(Modifier.height(18.dp))
            }
            Text(title, style = Grams.type.headline, color = Grams.colors.foreground)
            Spacer(Modifier.height(8.dp))
            Text(message, style = Grams.type.body, color = Grams.colors.muted,
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()))
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HeroButton(dismissText, onDismiss, Modifier.weight(1f), variant = ButtonVariant.Flat)
                HeroButton(confirmText, onConfirm, Modifier.weight(1f))
            }
        }
    }
}

// endregion

/** Monogram on a halftone disc, used for the bot and group identity. */
@Composable
fun HalftoneAvatar(text: String, modifier: Modifier = Modifier, size: Dp = 48.dp) {
    val c = Grams.colors
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(c.surfaceAlt)
            .halftone(c.ink.copy(alpha = 0.5f), HalftoneField.Radial(Offset(0.2f, 0.15f), 1.0f), cell = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(size * 0.62f)
                .clip(CircleShape)
                .background(c.accent),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text.trim().take(1).uppercase().ifEmpty { "G" },
                style = Grams.type.title,
                color = c.onAccent,
            )
        }
    }
}

