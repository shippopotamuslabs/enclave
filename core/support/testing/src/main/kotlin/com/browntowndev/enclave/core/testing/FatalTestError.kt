package com.browntowndev.enclave.core.testing

/**
 * Shared fatal [Error] for tests asserting unchanged Error propagation
 * across flow boundaries.
 *
 * No (String)/(Throwable) constructor, so coroutines stacktrace recovery
 * cannot copy it across a collection boundary; the same instance reaches
 * the assertion, which is what `assertSame` checks.
 */
class FatalTestError(code: Int) : Error("fatal-$code")
