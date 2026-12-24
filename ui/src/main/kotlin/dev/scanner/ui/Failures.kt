package dev.scanner.ui

import androidx.annotation.StringRes
import dev.scanner.core.ScanFailure
import java.io.IOException

@StringRes
fun Throwable.messageId(): Int =
    when (this) {
        is ScanFailure.Conflict -> R.string.conflict
        is ScanFailure.BadImage -> R.string.invalid_image
        is ScanFailure.TooLarge -> R.string.too_large
        is ScanFailure.Storage,
        is IOException -> R.string.storage
        is ScanFailure.Shadow -> R.string.shadow_error
        is ScanFailure.Export -> R.string.export_error
        is SecurityException -> R.string.access
        else -> R.string.processing
    }

data class Progress(@param:StringRes val label: Int, val index: Int = 0, val total: Int = 0)
