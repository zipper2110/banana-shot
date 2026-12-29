package org.litvin.ui.commons

import org.litvin.i18n.DisplayFormats
import org.litvin.i18n.tr

/**
 * A length in seconds with one decimal in the regional format, and the unit of the language (the catalog key
 * common.seconds.short), for example "7.3 s", "7,3 s" or "7,3 с".
 */
internal fun formatSeconds(durationMs: Long): String =
    tr("common.seconds.short", "value" to DisplayFormats.decimal(durationMs / 1_000.0, 1))
