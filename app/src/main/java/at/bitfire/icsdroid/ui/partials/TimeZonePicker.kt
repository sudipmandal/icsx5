/*
 * Copyright © All Contributors. See LICENSE and AUTHORS in the root directory for details.
 */

package at.bitfire.icsdroid.ui.partials

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import at.bitfire.icsdroid.R
import at.bitfire.icsdroid.tz.IanaTimeZones

/**
 * Optional "Convert To TZ" drop down. Lists all canonical IANA zones (bundled, up-to-date tzdata)
 * with a search field. Selecting "None" clears the setting.
 */
@Composable
fun TimeZonePicker(
    value: String?,
    onValueChange: (String?) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val zones = remember { IanaTimeZones.init(context); IanaTimeZones.zoneIds }
    var open by remember { mutableStateOf(false) }

    Column(modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value?.let { IanaTimeZones.label(it) } ?: stringResource(R.string.convert_tz_none),
            onValueChange = {},
            readOnly = true,
            enabled = false,
            label = { Text(stringResource(R.string.convert_tz_title)) },
            leadingIcon = { Icon(Icons.Filled.Public, contentDescription = null) },
            supportingText = {
                Text(stringResource(R.string.convert_tz_summary, IanaTimeZones.version))
            },
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                disabledTextColor = MaterialTheme.colorScheme.onSurface,
                disabledBorderColor = MaterialTheme.colorScheme.outline,
                disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                disabledLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                disabledSupportingTextColor = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("convertToTz")
                .clickable(enabled = enabled) { open = true }
        )
    }

    if (open) {
        var query by remember { mutableStateOf("") }
        val filtered = remember(query) {
            val q = query.trim().replace(' ', '_')
            if (q.isEmpty()) zones else zones.filter { it.contains(q, ignoreCase = true) }
        }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(stringResource(R.string.convert_tz_title)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty())
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.convert_tz_clear_search))
                                }
                        },
                        placeholder = { Text(stringResource(R.string.convert_tz_search)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyColumn(Modifier.heightIn(max = 400.dp)) {
                        item {
                            Text(
                                text = stringResource(R.string.convert_tz_none),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onValueChange(null); open = false }
                                    .padding(vertical = 12.dp)
                            )
                            HorizontalDivider()
                        }
                        items(filtered, key = { it }) { zone ->
                            Text(
                                text = IanaTimeZones.label(zone),
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (zone == value) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onValueChange(zone); open = false }
                                    .padding(vertical = 12.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { open = false }) { Text(stringResource(android.R.string.cancel)) }
            }
        )
    }
}
