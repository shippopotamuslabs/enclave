package com.browntowndev.enclave.feature.chat.components

internal class FakeStreamingResponseHapticController : StreamingResponseHapticController {
    var startGeneratingBuzzCount = 0
        private set
    var stopCount = 0
        private set
    var activePattern = "none"
        private set

    override fun startGeneratingBuzz() {
        startGeneratingBuzzCount += 1
        activePattern = "generating-buzz"
    }

    override fun stop() {
        if (activePattern != "none") {
            stopCount += 1
            activePattern = "none"
        }
    }
}
