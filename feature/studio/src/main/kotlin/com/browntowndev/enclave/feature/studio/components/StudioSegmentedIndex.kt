package com.browntowndev.enclave.feature.studio.components

/** Selected index for a segmented control; an unknown value selects index 0. */
internal fun <T> segmentedSelectedIndex(options: List<T>, selected: T): Int =
    options.indexOf(selected).coerceAtLeast(0)
