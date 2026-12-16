package com.browntowndev.enclave.feature.settings

internal fun Double.format(digits: Int) = "%.${digits}f".format(this)
