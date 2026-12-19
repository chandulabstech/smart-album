package com.chandulabs.smartalbum

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder

/** Coil loader that can also draw video thumbnails. */
class App : Application(), ImageLoaderFactory {
    override fun onCreate() { super.onCreate(); ScanService.channel(this); ScanWorker.schedule(this) }
    override fun newImageLoader() = ImageLoader.Builder(this).components { add(VideoFrameDecoder.Factory()) }.crossfade(true).build()
}
