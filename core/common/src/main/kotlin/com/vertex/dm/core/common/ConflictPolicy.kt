package com.vertex.dm.core.common

/**
 * Reaction when the destination file already exists.
 *
 * - [ASK]: the add-download flow asks the user (engine falls back to
 *   [AUTO_RENAME] for background restarts).
 * - [AUTO_RENAME]: keep both — the new file gets "name (1).ext", "name (2).ext", …
 * - [OVERWRITE]: replace the existing file.
 */
enum class ConflictPolicy { ASK, AUTO_RENAME, OVERWRITE }
