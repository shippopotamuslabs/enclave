package com.browntowndev.enclave.core.ui.testing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import okio.Buffer
import java.io.ByteArrayOutputStream

/** Deterministic Coil loader for goldens: every file model gets the same solid PNG. */
@Composable
fun rememberPreviewImageLoader() {
    val context = LocalContext.current
    val previousLoader = remember(context) { SingletonImageLoader.get(context) }
    DisposableEffect(context, previousLoader) {
        onDispose { SingletonImageLoader.setUnsafe(previousLoader) }
    }
    remember(context) {
        SingletonImageLoader.setUnsafe(
            ImageLoader
                .Builder(context)
                .components {
                    add(SolidPreviewFetcher.Factory)
                }.build(),
        )
    }
}

object SolidPreviewFetcher {
    private val pngBytes: ByteArray by lazy { solidPngBytes() }

    object Factory : Fetcher.Factory<Uri> {
        override fun create(
            data: Uri,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher? {
            if (!data.scheme.equals("file", ignoreCase = true)) return null
            val bytes = pngBytes
            return Fetcher {
                SourceFetchResult(
                    source = ImageSource(Buffer().write(bytes), okio.FileSystem.SYSTEM),
                    mimeType = "image/png",
                    dataSource = DataSource.MEMORY,
                )
            }
        }
    }

    private fun solidPngBytes(): ByteArray {
        val bitmap = Bitmap.createBitmap(112, 152, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint().apply { color = android.graphics.Color.rgb(84, 96, 180) }
        canvas.drawRect(0f, 0f, 112f, 152f, paint)
        val stripe = Paint().apply { color = android.graphics.Color.rgb(220, 226, 255) }
        canvas.drawRect(14f, 20f, 98f, 34f, stripe)
        canvas.drawRect(14f, 46f, 82f, 56f, stripe)
        val output = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        return output.toByteArray()
    }
}

