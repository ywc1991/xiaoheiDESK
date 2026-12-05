package app.orchard.tv.ui.home

import android.view.KeyEvent as NativeKeyEvent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.orchard.tv.R
import app.orchard.tv.settings.Activation
import app.orchard.tv.ui.theme.Motion
import app.orchard.tv.ui.theme.Palette
import app.orchard.tv.ui.theme.Type

private const val CODE_LENGTH = 4

/** The keys on the pad: a digit, a backspace, or nothing. */
private val KEYS = listOf(
    listOf("1", "2", "3"),
    listOf("4", "5", "6"),
    listOf("7", "8", "9"),
    listOf("<", "0", ""),
)

/**
 * The first-install gate: four digits, from the remote's number keys or the keypad on screen
 * (most remotes here have no number keys). The right code opens the desk; the wrong one says so
 * and asks again.
 *
 * The arrows are handled here rather than by the focus system: a gate that cannot be opened is
 * worse than no gate at all, so it does not depend on anything else having the focus.
 */
@Composable
fun ActivationPad(onGranted: () -> Unit) {
    var entered by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    // The key the arrows are on: row, column.
    var row by remember { mutableStateOf(0) }
    var col by remember { mutableStateOf(0) }
    // The pad itself takes the focus: without it the remote's keys never reach onPreviewKeyEvent.
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun type(digit: Char) {
        if (entered.length >= CODE_LENGTH) return
        error = false
        entered += digit
        if (entered.length == CODE_LENGTH) {
            if (Activation.accepts(entered)) {
                Activation.grant()
                onGranted()
            } else {
                error = true
                entered = ""
            }
        }
    }

    fun erase() {
        error = false
        entered = entered.dropLast(1)
    }

    fun press(key: String) {
        when {
            key.isEmpty() -> Unit
            key == "<" -> erase()
            else -> type(key[0])
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF0B1020), Color(0xFF05070E))))
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.nativeKeyEvent.keyCode) {
                    in NativeKeyEvent.KEYCODE_0..NativeKeyEvent.KEYCODE_9 -> {
                        type('0' + (e.nativeKeyEvent.keyCode - NativeKeyEvent.KEYCODE_0))
                        true
                    }
                    NativeKeyEvent.KEYCODE_DEL -> { erase(); true }
                    NativeKeyEvent.KEYCODE_DPAD_LEFT -> { if (col > 0) col--; true }
                    NativeKeyEvent.KEYCODE_DPAD_RIGHT -> { if (col < KEYS[row].lastIndex) col++; true }
                    NativeKeyEvent.KEYCODE_DPAD_UP -> {
                        if (row > 0) { row--; col = col.coerceAtMost(KEYS[row].lastIndex) }
                        true
                    }
                    NativeKeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (row < KEYS.lastIndex) { row++; col = col.coerceAtMost(KEYS[row].lastIndex) }
                        true
                    }
                    NativeKeyEvent.KEYCODE_DPAD_CENTER, NativeKeyEvent.KEYCODE_ENTER -> {
                        press(KEYS[row][col])
                        true
                    }
                    else -> false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(horizontal = 36.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BasicText(stringResource(R.string.app_name), style = Type.Title)
            Spacer(Modifier.height(10.dp))
            BasicText(
                stringResource(if (error) R.string.activation_wrong else R.string.activation_enter),
                style = Type.Caption.copy(
                    color = if (error) Palette.Red else Palette.SecondaryLabel,
                    textAlign = TextAlign.Center,
                ),
                modifier = Modifier.widthIn(max = 360.dp),
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                repeat(CODE_LENGTH) { i ->
                    Box(
                        Modifier.size(16.dp).clip(CircleShape)
                            .background(if (i < entered.length) Palette.Label else Color.Transparent)
                            .border(1.5.dp, if (error) Palette.Red else Palette.Label, CircleShape),
                    )
                }
            }
            Spacer(Modifier.height(26.dp))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                KEYS.forEachIndexed { r, keys ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        keys.forEachIndexed { c, key ->
                            if (key.isEmpty()) {
                                Spacer(Modifier.size(64.dp, 48.dp))
                            } else {
                                ActivationKey(focused = r == row && c == col) { fg -> BasicText(if (key == "<") "⌫" else key, style = Type.Title.copy(color = fg)) }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(22.dp))
            BasicText(
                stringResource(R.string.activation_hint),
                style = Type.Caption.copy(color = Palette.SecondaryLabel, textAlign = TextAlign.Center),
                modifier = Modifier.widthIn(max = 360.dp),
            )
        }
    }
}

@Composable
private fun ActivationKey(
    focused: Boolean,
    content: @Composable (Color) -> Unit,
) {
    val bg by animateColorAsState(
        if (focused) Palette.Focus else Palette.Fill,
        tween(140, easing = Motion.EaseOut),
        label = "activation-key",
    )
    Box(
        Modifier.size(64.dp, 48.dp).background(bg, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        content(if (focused) Palette.OnFocus else Palette.Label)
    }
}
