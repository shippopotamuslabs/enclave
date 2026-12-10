package com.browntowndev.enclave.core.infrastructure.data.download

/**
 * Plain snapshot of the WorkManager fields [WorkProgressParser] reads.
 *
 * Production maps a `WorkInfo` into this shape. Tests build it directly.
 */
data class ObservedDownloadWork(
    val state: ObservedDownloadState,
    val tags: Set<String> = emptySet(),
    val outputData: DownloadProgressFields = DownloadProgressFields.EMPTY,
    val progress: DownloadProgressFields = DownloadProgressFields.EMPTY,
    val requiresUnmeteredNetwork: Boolean = false,
)

enum class ObservedDownloadState {
    ENQUEUED,
    RUNNING,
    SUCCEEDED,
    FAILED,
    BLOCKED,
    CANCELLED,
}

/**
 * Typed progress/output bag with the same getter defaults as `androidx.work.Data`.
 * A missing key returns the default (or null for strings and string arrays).
 */
class DownloadProgressFields private constructor(
    private val strings: Map<String, String?>,
    private val stringArrays: Map<String, Array<String>?>,
    private val ints: Map<String, Int>,
    private val longs: Map<String, Long>,
    private val floats: Map<String, Float>,
    private val doubles: Map<String, Double>,
) {
    fun getString(key: String): String? = strings[key]

    fun getStringArray(key: String): Array<String>? = stringArrays[key]

    fun getInt(
        key: String,
        default: Int,
    ): Int = ints[key] ?: default

    fun getLong(
        key: String,
        default: Long,
    ): Long = longs[key] ?: default

    fun getFloat(
        key: String,
        default: Float,
    ): Float = floats[key] ?: default

    fun getDouble(
        key: String,
        default: Double,
    ): Double = doubles[key] ?: default

    class Builder {
        private val strings = linkedMapOf<String, String?>()
        private val stringArrays = linkedMapOf<String, Array<String>?>()
        private val ints = linkedMapOf<String, Int>()
        private val longs = linkedMapOf<String, Long>()
        private val floats = linkedMapOf<String, Float>()
        private val doubles = linkedMapOf<String, Double>()

        fun putString(
            key: String,
            value: String?,
        ): Builder =
            apply {
                strings[key] = value
            }

        fun putStringArray(
            key: String,
            value: Array<out String?>?,
        ): Builder =
            apply {
                stringArrays[key] = value?.map { element -> element ?: "" }?.toTypedArray()
            }

        fun putInt(
            key: String,
            value: Int,
        ): Builder =
            apply {
                ints[key] = value
            }

        fun putLong(
            key: String,
            value: Long,
        ): Builder =
            apply {
                longs[key] = value
            }

        fun putFloat(
            key: String,
            value: Float,
        ): Builder =
            apply {
                floats[key] = value
            }

        fun putDouble(
            key: String,
            value: Double,
        ): Builder =
            apply {
                doubles[key] = value
            }

        fun build(): DownloadProgressFields =
            DownloadProgressFields(
                strings = strings.toMap(),
                stringArrays = stringArrays.toMap(),
                ints = ints.toMap(),
                longs = longs.toMap(),
                floats = floats.toMap(),
                doubles = doubles.toMap(),
            )
    }

    companion object {
        val EMPTY: DownloadProgressFields = Builder().build()

        fun builder(): Builder = Builder()
    }
}
