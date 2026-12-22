package com.vertex.dm.feature.details.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.vertex.dm.core.storage.FileIntegrityVerifier
import com.vertex.dm.feature.details.R

/**
 * Checksum panel for completed downloads: pick algorithm (MD5/SHA-1/SHA-256/SHA-512),
 * enter expected digest, verify, and optionally look up the SHA-256 hash on VirusTotal
 * (hash-only — the file is never uploaded, FILE-13).
 */
@Composable
fun ChecksumSection(
    actualChecksum: String?,
    expectedChecksum: String?,
    algorithm: String,
    onVerify: (algorithm: String, expected: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedAlgo by remember { mutableStateOf(algorithm) }
    var expected by remember { mutableStateOf(expectedChecksum ?: "") }
    val context = LocalContext.current

    Column(modifier = modifier) {
        Text(
            text = stringResource(R.string.details_checksum),
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(Modifier.height(8.dp))

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(FileIntegrityVerifier.supportedAlgorithms, key = { it }) { algo ->
                FilterChip(
                    selected = selectedAlgo == algo,
                    onClick = { selectedAlgo = algo },
                    label = { Text(algo) },
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = expected,
            onValueChange = { expected = it },
            label = { Text(stringResource(R.string.details_checksum_expected)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { onVerify(selectedAlgo, expected) },
                enabled = expected.isNotBlank(),
            ) {
                Text(stringResource(R.string.details_checksum_verify))
            }
            val sha256Candidate = actualChecksum?.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F' } }
            if (sha256Candidate != null) {
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("https://www.virustotal.com/gui/file/$sha256Candidate"),
                                ),
                            )
                        }
                    },
                ) {
                    Text(stringResource(R.string.details_virustotal_lookup))
                }
            }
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
