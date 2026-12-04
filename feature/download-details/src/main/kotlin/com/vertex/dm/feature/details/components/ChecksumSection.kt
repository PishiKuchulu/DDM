package com.vertex.dm.feature.details.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.vertex.dm.core.storage.FileIntegrityVerifier
import com.vertex.dm.feature.details.R

/**
 * Checksum panel for completed downloads: pick algorithm, enter the expected
 * digest (or reuse the stored one), verify, and show the computed value.
 */
@Composable
fun ChecksumSection(
    actualChecksum: String?,
    expectedChecksum: String?,
    algorithm: String,
    onVerify: (algorithm: String, expected: String) -> Unit,
    verifying: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var selectedAlgo by remember { mutableStateOf(algorithm) }
    var expected by remember { mutableStateOf(expectedChecksum ?: "") }

    Column(modifier = modifier) {
        Text(
            text = stringResource(R.string.details_checksum),
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FileIntegrityVerifier.supportedAlgorithms.forEach { algo ->
                FilterChip(
                    selected = selectedAlgo == algo,
                    onClick = { selectedAlgo = algo },
                    label = { Text(algo) },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = expected,
            onValueChange = { expected = it },
            label = { Text(stringResource(R.string.details_checksum_expected)) },
            textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { onVerify(selectedAlgo, expected) },
            enabled = expected.isNotBlank() && !verifying,
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
        ) {
            Text(
                stringResource(
                    if (verifying) R.string.details_checksum_verifying
                    else R.string.details_checksum_verify,
                ),
            )
        }

        actualChecksum?.let { actual ->
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.details_checksum_actual),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = actual,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            )
        }
    }
}
