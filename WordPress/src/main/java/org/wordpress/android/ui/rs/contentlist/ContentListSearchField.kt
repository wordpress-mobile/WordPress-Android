package org.wordpress.android.ui.rs.contentlist

import androidx.annotation.StringRes
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import org.wordpress.android.R

/**
 * The search query field for an rs content list's top bar. Focus stays with the caller (pass a
 * `focusRequester` via [modifier]) because when to raise the keyboard differs per screen.
 *
 * Built on [BasicTextField] rather than `TextField` so the vertical padding can be trimmed: a
 * filled text field pads itself for a form, which leaves the field taller than the top bar that
 * holds it and pushes anything below the bar further down than it needs to be.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentListSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    @StringRes placeholderResId: Int,
    modifier: Modifier = Modifier,
    onSearch: () -> Unit = {},
) {
    val focusManager = LocalFocusManager.current
    val interactionSource = remember { MutableInteractionSource() }
    val colors = TextFieldDefaults.colors(
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent
    )
    // the top bar's title style, which `TextField` would have picked up on its own
    val textStyle = LocalTextStyle.current.merge(color = colors.focusedTextColor)
    CompositionLocalProvider(LocalTextSelectionColors provides colors.textSelectionColors) {
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = textStyle,
            cursorBrush = SolidColor(colors.cursorColor),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                onSearch()
                focusManager.clearFocus()
            }),
            interactionSource = interactionSource,
            // `BasicTextField` has no minimum of its own, so without this the field is only as tall as its
            // text: below the default font scale it would shrink under the minimum touch target
            modifier = modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = MIN_FIELD_HEIGHT)
        ) { innerTextField ->
            TextFieldDefaults.DecorationBox(
                value = query,
                innerTextField = innerTextField,
                enabled = true,
                singleLine = true,
                visualTransformation = VisualTransformation.None,
                interactionSource = interactionSource,
                placeholder = { Text(stringResource(placeholderResId)) },
                colors = colors,
                // enough to keep the field a comfortable target, without the form-sized padding
                contentPadding = TextFieldDefaults.contentPaddingWithoutLabel(
                    top = FIELD_VERTICAL_PADDING,
                    bottom = FIELD_VERTICAL_PADDING
                )
            )
        }
    }
}

/** Empties a non-blank query; draws nothing while the query is already empty. */
@Composable
fun ContentListSearchClearButton(query: String, onClear: () -> Unit) {
    if (query.isEmpty()) return
    IconButton(onClick = onClear) {
        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.clear))
    }
}

private val FIELD_VERTICAL_PADDING = 10.dp

/** The minimum touch target, which the field would otherwise drop below at small font scales. */
private val MIN_FIELD_HEIGHT = 48.dp
