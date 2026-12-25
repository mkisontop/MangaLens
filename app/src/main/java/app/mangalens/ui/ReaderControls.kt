package app.mangalens.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.mangalens.R

// ---- haptics and wiggle ----

internal enum class Buzz { CONFIRM, REJECT, TICK }

/** The three haptics the app uses, on the closest constant older Android has. */
internal fun View.buzz(kind: Buzz) {
    val constant = when (kind) {
        Buzz.CONFIRM ->
            if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.KEYBOARD_TAP
        Buzz.REJECT ->
            if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
        Buzz.TICK -> HapticFeedbackConstants.CLOCK_TICK
    }
    performHapticFeedback(constant)
}

/**
 * A quick "no, over here" shake. It only turns a graphics layer, so the
 * shaken thing never re-lays out; with reduced motion the haptic that
 * comes with it carries the message alone.
 */
@Stable
internal class Wiggle {
    val angle = Animatable(0f)

    suspend fun play(reduced: Boolean) {
        if (reduced) return
        angle.snapTo(0f)
        angle.animateTo(0f, keyframes {
            durationMillis = 360
            -6f at 90
            5f at 180
            -3f at 270
        })
    }
}

@Composable
internal fun rememberWiggle(): Wiggle = remember { Wiggle() }

internal fun Modifier.wiggle(w: Wiggle): Modifier = graphicsLayer { rotationZ = w.angle.value }

@Composable
internal fun rememberPress(interaction: MutableInteractionSource, held: Boolean = false): State<Float> {
    val pressed by interaction.collectIsPressedAsState()
    val reduced = LocalReducedMotion.current
    val target = if (pressed || held) 1f else 0f
    return animateFloatAsState(
        targetValue = target,
        animationSpec = when {
            reduced -> snap()
            target == 1f -> tween(70, easing = FastOutLinearInEasing)
            else -> spring(dampingRatio = 0.78f, stiffness = 700f)
        },
        label = "sink",
    )
}

@Composable
internal fun ReaderSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    color: Color = LocalPalette.current.surface,
    sunk: () -> Float = { 0f },
    strokeColor: Color = LocalPalette.current.line,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier.graphicsLayer {
            scaleX = 1f - .016f * sunk()
            scaleY = scaleX
        }.clip(shape).background(color).border(1.dp, strokeColor, shape),
        propagateMinConstraints = true,
        content = content,
    )
}

@Composable
internal fun Glyph(id: Int, tint: Color, size: Dp = 22.dp, description: String? = null) {
    Icon(painterResource(id), contentDescription = description, tint = tint, modifier = Modifier.size(size))
}

internal enum class ActionStyle { Primary, Surface, Warn }

@Composable
internal fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: ActionStyle = ActionStyle.Primary,
    height: Dp = 54.dp,
    icon: Int? = null,
    enabled: Boolean = true,
    fillWidth: Boolean = true,
    wiggle: Wiggle? = null,
    contentDescription: String? = null,
) {
    val palette = LocalPalette.current
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val sink = rememberPress(interaction)
    val (bg, fg) = when {
        !enabled -> palette.surfaceHi to palette.inkSoft
        style == ActionStyle.Primary -> palette.accent to palette.onAccent
        style == ActionStyle.Warn -> palette.sunsetWash to palette.danger
        else -> palette.indigoWash to palette.indigo
    }
    val shape = RoundedCornerShape(if (height >= 54.dp) 18.dp else 15.dp)
    Row(
        modifier.then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .then(if (wiggle != null) Modifier.wiggle(wiggle) else Modifier)
            .graphicsLayer {
                scaleX = 1f - .025f * sink.value
                scaleY = scaleX
                alpha = 1f - .09f * sink.value.coerceIn(0f,1f)
            }
            .clip(shape).background(bg)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button) {
                view.buzz(Buzz.CONFIRM)
                onClick()
            }
            .semantics { if (contentDescription != null) this.contentDescription = contentDescription }
            .heightIn(min = height).padding(horizontal = 15.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Glyph(icon, fg, 22.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = if (height >= 54.dp) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall,
            color = fg, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun TextLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 6.dp),
        contentAlignment = Alignment.CenterStart) {
        Text(text, color = LocalPalette.current.indigo, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
internal fun ToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val sink = rememberPress(interaction)
    ReaderSurface(modifier.fillMaxWidth(), RoundedCornerShape(20.dp), color = palette.surface, sunk = { sink.value }) {
        Row(
            Modifier
                .toggleable(checked, interaction, indication = null, role = Role.Switch) {
                    view.buzz(Buzz.TICK)
                    onCheckedChange(it)
                }
                .heightIn(min = 72.dp)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = palette.ink)
                Spacer(Modifier.height(2.dp))
                Text(description, style = MaterialTheme.typography.bodyMedium, color = palette.inkSoft)
            }
            Spacer(Modifier.width(12.dp))
            ReaderSwitch(checked)
        }
    }
}

@Composable
internal fun ReaderSwitch(checked: Boolean, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val reduced = LocalReducedMotion.current
    val x by animateFloatAsState(if (checked) 1f else 0f, if (reduced) snap() else tween(160), label = "switch")
    val track = androidx.compose.ui.graphics.lerp(palette.stroke, palette.accent, x)
    Box(modifier.size(46.dp, 28.dp).background(track, CircleShape).padding(4.dp)) {
        Box(Modifier.offset(x = 18.dp * x).size(20.dp).background(
            androidx.compose.ui.graphics.lerp(palette.surface, palette.onAccent, x), CircleShape),
            contentAlignment = Alignment.Center) {
            if (checked) Icon(Icons.Filled.Check, null, tint = palette.accent, modifier = Modifier.size(14.dp))
        }
    }
}

internal data class ChoiceTile<T>(val value: T, val title: String, val caption: String? = null, val glyph: String? = null)

@Composable
internal fun <T> ChoiceTiles(
    options: List<ChoiceTile<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    columns: Int,
    modifier: Modifier = Modifier,
    minHeight: Dp = 72.dp,
) {
    Column(modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        options.chunked(columns.coerceAtLeast(1)).forEach { row ->
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                row.forEach { option ->
                    ChoiceTileBox(
                        option, option.value == selected, { onSelect(option.value) }, minHeight,
                        Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        }
    }
}

@Composable
private fun <T> ChoiceTileBox(option: ChoiceTile<T>, selected: Boolean, onClick: () -> Unit, minHeight: Dp, modifier: Modifier) {
    val palette = LocalPalette.current
    val view = LocalView.current
    val fg = if (selected) palette.onAccent else palette.ink
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.heightIn(min = minHeight.coerceAtLeast(48.dp)).clip(shape)
            .background(if (selected) palette.accent else palette.surface)
            .border(1.dp, if (selected) palette.accent else palette.line, shape)
            .selectable(selected, role = Role.RadioButton) { view.buzz(Buzz.TICK); onClick() }
            .padding(vertical = 10.dp, horizontal = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        option.glyph?.let { glyph ->
            if (glyph == "★") Glyph(R.drawable.ic_menu_spark, fg)
            else Text(glyph, color = fg, fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,
                fontSize = 19.sp, lineHeight = 23.sp, modifier = Modifier.clearAndSetSemantics { })
            Spacer(Modifier.height(5.dp))
        }
        Text(option.title, style = MaterialTheme.typography.labelMedium, color = fg, textAlign = TextAlign.Center)
        option.caption?.let {
            Text(it, color = if (selected) fg else palette.inkSoft,
                style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    display: (Float) -> String,
    onCommit: (Float) -> Unit,
    modifier: Modifier = Modifier,
    startLabel: String? = null,
    endLabel: String? = null,
    below: @Composable (Float) -> Unit = {},
) {
    val palette = LocalPalette.current
    var v by remember(value) { mutableFloatStateOf(value) }
    val colors = SliderDefaults.colors(
        thumbColor = palette.accent,
        activeTrackColor = palette.accent,
        inactiveTrackColor = palette.surfaceHi,
    )
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = palette.ink, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(display(v), style = MaterialTheme.typography.titleMedium, color = palette.accent)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (startLabel != null) {
                Text(startLabel, style = MaterialTheme.typography.bodyMedium, color = palette.inkSoft)
                Spacer(Modifier.width(8.dp))
            }
            Slider(
                value = v,
                onValueChange = { v = it },
                modifier = Modifier
                    .weight(1f)
                    .semantics {
                        contentDescription = title
                        stateDescription = display(v)
                    },
                onValueChangeFinished = { onCommit(v) },
                colors = colors,

                thumb = {
                    Box(Modifier.size(24.dp).background(palette.accent, CircleShape)
                        .padding(6.dp).background(palette.onAccent, CircleShape))
                },
                track = { state -> SliderTrack(state) },
                valueRange = range,
            )
            if (endLabel != null) {
                Spacer(Modifier.width(8.dp))
                Text(endLabel, style = MaterialTheme.typography.bodyMedium, color = palette.inkSoft)
            }
        }
        below(v)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SliderTrack(state: SliderState) {
    val palette = LocalPalette.current
    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
        val span = state.valueRange.endInclusive - state.valueRange.start
        val f = if (span > 0f) ((state.value - state.valueRange.start) / span).coerceIn(0f, 1f) else 0f

        val radius = CornerRadius(size.height / 2f)
        drawRoundRect(palette.surfaceHi, cornerRadius = radius)
        if (f > 0f) drawRoundRect(palette.accent, size = Size(maxOf(size.height, size.width * f), size.height),
            cornerRadius = radius)
    }
}

// ---- text fields ----

/** The small caption over a field. It sits above, never in the outline, so nothing notches the box. */
@Composable
internal fun FieldLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = LocalPalette.current.inkSoft,
        modifier = modifier.padding(bottom = 4.dp).clearAndSetSemantics { },
    )
}

/**
 * A text field for keys, model ids and URLs: monospace, never
 * autocorrected, and masked unless [secret] is off or the reader taps
 * Show. The key itself is never echoed anywhere else on screen.
 *
 * The [label] sits above the box (see [FieldLabel]) rather than floating
 * in its outline, where the notch it cut showed as a paper-coloured bite
 * out of the field. [showLabel] is off when the caller places the label
 * itself, over a row that holds more than the field. [isError] marks a
 * field that must be filled in.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SecretField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    secret: Boolean = true,
    placeholder: String? = null,
    keyboardType: KeyboardType = if (secret) KeyboardType.Password else KeyboardType.Ascii,
    showLabel: Boolean = true,
    isError: Boolean = false,
    onDone: (() -> Unit)? = null,
) {
    val palette = LocalPalette.current
    var shown by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(16.dp)
    val border = if (isError) palette.danger else palette.accent
    val colors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = palette.ink,
        unfocusedTextColor = palette.ink,
        focusedContainerColor = palette.surface,
        unfocusedContainerColor = palette.surface,
        focusedBorderColor = border,
        unfocusedBorderColor = if (isError) border else palette.stroke,
        focusedPlaceholderColor = palette.inkSoft,
        unfocusedPlaceholderColor = palette.inkSoft,
        cursorColor = palette.ink,
    )
    val transformation = if (secret && !shown) PasswordVisualTransformation() else VisualTransformation.None
    Column(modifier.fillMaxWidth()) {
        if (showLabel) FieldLabel(label)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = label },
            singleLine = true,
            textStyle = MonoStyle.copy(color = palette.ink),
            cursorBrush = SolidColor(palette.ink),
            visualTransformation = transformation,
            keyboardOptions = KeyboardOptions(
                keyboardType = keyboardType,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
            interactionSource = interaction,
            decorationBox = { inner ->
                OutlinedTextFieldDefaults.DecorationBox(
                    value = value,
                    innerTextField = inner,
                    enabled = true,
                    singleLine = true,
                    visualTransformation = transformation,
                    interactionSource = interaction,
                    placeholder = placeholder?.let { p -> { Text(p, style = MonoStyle, color = palette.inkSoft) } },
                    trailingIcon = if (secret) {
                        {
                            Box(
                                Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable(role = Role.Button) { shown = !shown }
                                    .semantics { contentDescription = if (shown) "Hide key" else "Show key" }
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (shown) "Hide" else "Show",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.ink,
                                    modifier = Modifier.clearAndSetSemantics { },
                                )
                            }
                        }
                    } else null,
                    colors = colors,
                    contentPadding = OutlinedTextFieldDefaults.contentPadding(),
                    container = {
                        OutlinedTextFieldDefaults.Container(
                            enabled = true,
                            isError = false,
                            interactionSource = interaction,
                            colors = colors,
                            shape = shape,
                            focusedBorderThickness = 2.dp,
                            unfocusedBorderThickness = if (isError) 2.dp else 1.dp,
                        )
                    },
                )
            },
        )
    }
}

internal enum class Tail { Top, Start, End }

@Composable
internal fun SpeechBalloon(
    fill: Color,
    modifier: Modifier = Modifier,
    tail: Tail = Tail.Top,
    content: @Composable () -> Unit,
) {
    val shape = when (tail) {
        Tail.Top -> RoundedCornerShape(16.dp)
        Tail.Start -> RoundedCornerShape(18.dp,18.dp,18.dp,4.dp)
        Tail.End -> RoundedCornerShape(18.dp,18.dp,4.dp,18.dp)
    }
    Box(modifier.background(fill, shape).padding(horizontal = 16.dp, vertical = 12.dp)) { content() }
}

@Composable
internal fun WaitingDots(modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    if (LocalReducedMotion.current) {
        Text("…", style = MaterialTheme.typography.titleMedium, color = palette.ink, modifier = modifier)
        return
    }
    val transition = rememberInfiniteTransition(label = "dots")
    val lift = with(LocalDensity.current) { 5.dp.toPx() }
    Row(modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (i in 0 until 3) {
            val y = transition.animateFloat(
                initialValue = 0f,
                targetValue = 0f,
                animationSpec = infiniteRepeatable(
                    keyframes {
                        durationMillis = 900
                        0f at (i * 150)
                        -lift at (i * 150 + 150)
                        0f at (i * 150 + 300)
                    },
                    RepeatMode.Restart,
                ),
                label = "dot$i",
            )
            Box(
                Modifier
                    .size(6.dp)
                    .graphicsLayer { translationY = y.value }
                    .drawWithCache { onDrawBehind { drawCircle(palette.ink) } }
            )
        }
    }
}
