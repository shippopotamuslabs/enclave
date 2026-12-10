package com.browntowndev.enclave.application.port.repository

/**
 * Domain port for tracking URLs that have been extracted via a web search extract tool.
 * Used to re-apply extracted flags after sources are persisted to the database.
 */
interface ExtractedUrlTrackerPort {
    val urls: Set<String>

    fun add(url: String)

    fun clear()
}
