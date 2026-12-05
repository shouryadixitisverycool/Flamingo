package yos.music.player.ui.pages.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.alexzhirkevich.cupertino.CupertinoSlider
import io.github.alexzhirkevich.cupertino.CupertinoSliderDefaults
import io.github.alexzhirkevich.cupertino.CupertinoSwitch
import io.github.alexzhirkevich.cupertino.theme.CupertinoTheme
import io.github.alexzhirkevich.cupertino.CupertinoSwitchDefaults
import io.github.alexzhirkevich.cupertino.theme.CupertinoColors
import io.github.alexzhirkevich.cupertino.theme.systemGreen
import yos.music.player.R
import yos.music.player.code.utils.others.Vibrator
import yos.music.player.ui.theme.withNight
import yos.music.player.ui.widgets.basic.YosWrapper


@Composable
fun SelectItem(
    enabled: Boolean = true,
    title: String,
    desc: String? = null,
    items: List<String>,
    onValueChange: (String) -> Unit,
    value: String
) {
    val expanded = rememberSaveable {
        mutableStateOf(false)
    }

    LaunchedEffect(enabled) {
        if (!enabled) {
            expanded.value = false
        }
    }

    Column(Modifier.fillMaxWidth()) {
        DefaultItem(enabled = enabled, title = title, desc = desc, onClick = {
            expanded.value = !expanded.value
        }) {
            Row(
                modifier = Modifier
                    .alpha(0.4f), verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = value,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 180.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    painter = painterResource(id = R.drawable.ic_action_next), contentDescription = title,
                    modifier = Modifier
                        .height(11.dp)
                        .alpha(0.4f), tint = MaterialTheme.colorScheme.onBackground
                )
            }

        }

        AnimatedVisibility(visible = enabled && expanded.value) {
            Column(
                Modifier
                    .fillMaxWidth()
                    //.clip(RoundedCornerShape(16.dp))
                    //.background(Color(0x0D333333) withNight Color(0x0DF1F1F1))
                    .padding(vertical = 10.dp)
            ) {
                items.forEach {
                    key(it) {
                        SelectObjectItem(content = it, onValueChange) { newValue ->
                            expanded.value = newValue
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SelectObjectItem(
    content: String,
    onValueChange: (String) -> Unit,
    expandedOnChanged: (Boolean) -> Unit
) =
    Box(
        Modifier
            .fillMaxWidth()
            .clickable {
                onValueChange(content)
                expandedOnChanged(false)
            }) {
        Text(
            text = content, modifier = Modifier
                .padding(horizontal = 18.5.dp, vertical = 8.dp)
                .alpha(0.6f)
        )
    }

@Composable
fun LabelItem(
    enabled: Boolean = true,
    title: String,
    desc: String? = null,
    superLink: Boolean = false,
    onClick: (() -> Unit)?
) =
    DefaultItem(enabled = enabled, title = title, titleHighLight = superLink, desc = desc, onClick = onClick) {
        if (!superLink) {
            Icon(
                painter = painterResource(id = R.drawable.ic_action_next), contentDescription = title,
                modifier = Modifier
                    .height(11.dp)
                    .alpha(0.3f), tint = MaterialTheme.colorScheme.onBackground
            )
        }
    }

@Composable
fun SwitchItem(
    enabled: Boolean = true,
    title: String,
    desc: String? = null,
    onClick: (() -> Unit)?,
    checkedLambda: () -> Boolean
) {
    val context = LocalContext.current
    DefaultItem(enabled = enabled, title = title, desc = desc, onClick = {
        if (onClick != null) {
            Vibrator.click(context)
        }
        onClick?.invoke()
    }) {
        CupertinoSwitch(
            checked = checkedLambda(),
            onCheckedChange = {
                if (onClick != null) {
                    Vibrator.click(context)
                }
                onClick?.invoke()
            },
            // CupertinoSwitch always draws at 51x31dp (requiredSize). The 25dp height only
            // shrinks its layout slot so switch rows stay compact; it overflows 3dp each side.
            modifier = Modifier.height(25.dp),
            enabled = enabled,
            // DefaultItem already fades disabled rows. Keep the normal checked track color here
            // so on-switches aren't faded twice (the library default multiplies checked by 0.33,
            // while disabledUncheckedTrackColor already matches uncheckedTrackColor).
            colors = CupertinoSwitchDefaults.colors(
                disabledCheckedTrackColor = CupertinoColors.systemGreen,
            ),
        )
    }
}

/**
 * A settings row with the title and current value on top and a full-width slider below.
 * [onValueChange] fires continuously while dragging; persist the value in [onValueChangeFinished].
 */
@Composable
fun SliderItem(
    enabled: Boolean = true,
    title: String,
    valueLabel: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val activeTrack = MaterialTheme.colorScheme.primary
    // iOS systemFill: #787880 at 20% (light) / 36% (dark)
    val inactiveTrack = Color(0x33787880) withNight Color(0x5C787880)
    val thumbShadow = Color.Black.copy(alpha = 0.3f) withNight Color.Black.copy(alpha = 0.55f)

    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 15.dp, end = 15.dp, top = 11.dp, bottom = 6.dp)
            .graphicsLayer {
                if (!enabled) {
                    alpha = 0.6f
                }
            }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                fontSize = 16.5.sp,
                lineHeight = 20.5.sp,
                modifier = Modifier
                    .weight(1f)
                    .alpha(0.94f)
            )
            Text(
                text = valueLabel,
                fontSize = 15.sp,
                modifier = Modifier
                    .padding(start = 15.dp)
                    .alpha(0.4f)
            )
        }

        CupertinoTheme {
            val colors = CupertinoSliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = activeTrack,
                inactiveTrackColor = inactiveTrack,
                disabledThumbColor = Color.White,
                disabledActiveTrackColor = activeTrack,
                disabledInactiveTrackColor = inactiveTrack,
            )
            CupertinoSlider(
                value = value,
                onValueChange = onValueChange,
                onValueChangeFinished = onValueChangeFinished,
                enabled = enabled,
                valueRange = valueRange,
                colors = colors,
                interactionSource = interactionSource,
                thumb = {
                    Spacer(
                        Modifier
                            .size(23.dp)
                            .shadow(6.dp, CircleShape, clip = false, spotColor = thumbShadow)
                            .background(Color.White, CircleShape)
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
            )
        }
    }
}

@Composable
fun DefaultItem(
    enabled: Boolean = true,
    title: String,
    titleHighLight: Boolean = false,
    desc: String? = null,
    onClick: (() -> Unit)?,
    backIcon: (@Composable () -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (onClick == null) Modifier else Modifier.clickable(enabled) {
                    onClick()
                }
            )
            // Apply alpha outside the padding: a faded layer renders offscreen and clips to
            // its bounds, which would cut off the switch where it overflows its 25dp slot.
            .alpha(if (enabled) 1f else 0.6f)
            .padding(horizontal = 15.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .align(Alignment.CenterVertically)
                .alpha(0.94f)
        ) {
            if (titleHighLight) {
                Text(
                    text = title,
                    fontSize = 16.5.sp,
                    lineHeight = 20.5.sp,
                    // fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary
                )
            } else {
                Text(
                    text = title,
                    fontSize = 16.5.sp,
                    lineHeight = 20.5.sp,
                    // fontWeight = FontWeight.Medium,
                )
            }

            if (desc != null) {
                Text(
                    text = desc,
                    fontSize = 13.2.sp,
                    lineHeight = 16.2.sp,
                    modifier = Modifier.alpha(0.5f),
                )
            }
        }
        Column(
            Modifier.padding(start = 15.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.End
        ) {
            YosWrapper {
                backIcon?.invoke()
            }
        }
    }
}
