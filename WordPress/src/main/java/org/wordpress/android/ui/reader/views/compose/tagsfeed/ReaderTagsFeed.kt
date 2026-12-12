package org.wordpress.android.ui.reader.views.compose.tagsfeed

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.wordpress.android.R
import org.wordpress.android.ui.compose.theme.AppThemeM3
import org.wordpress.android.ui.compose.unit.Margin

/** The Tags feed when no tags are followed, with a button that opens the tags to follow */
@Composable
fun ReaderTagsFeedEmpty(onOpenTagsListClick: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            modifier = Modifier.padding(
                start = Margin.ExtraExtraMediumLarge.value,
                end = Margin.ExtraExtraMediumLarge.value,
                bottom = Margin.Medium.value,
            ),
            text = stringResource(id = R.string.reader_discover_empty_title),
            textAlign = TextAlign.Center,
            fontSize = 20.sp,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            modifier = Modifier.padding(
                start = Margin.ExtraExtraMediumLarge.value,
                end = Margin.ExtraExtraMediumLarge.value,
                bottom = Margin.Large.value,
            ),
            text = stringResource(id = R.string.reader_discover_empty_subtitle_follow),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(
            onClick = onOpenTagsListClick,
            modifier = Modifier.padding(
                start = Margin.ExtraMediumLarge.value,
                end = Margin.ExtraMediumLarge.value,
                bottom = Margin.ExtraLarge.value,
            ),
            contentPadding = PaddingValues(horizontal = 32.dp, vertical = 8.dp),
            elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
            colors = ButtonDefaults.buttonColors(
                contentColor = MaterialTheme.colorScheme.onPrimary,
                containerColor = MaterialTheme.colorScheme.onSurface,
            ),
        ) {
            Text(
                modifier = Modifier.align(Alignment.CenterVertically),
                style = MaterialTheme.typography.titleMedium,
                text = stringResource(id = R.string.reader_discover_empty_button_text),
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
            )
        }
    }
}

@Preview(name = "Light Mode", showBackground = true)
@Preview(name = "Dark Mode", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ReaderTagsFeedEmptyPreview() {
    AppThemeM3 {
        ReaderTagsFeedEmpty(onOpenTagsListClick = {})
    }
}
