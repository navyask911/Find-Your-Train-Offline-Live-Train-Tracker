package com.findyourtrain.app.core.tracking

import android.content.Context
import android.content.res.AssetManager
import android.content.res.AssetFileDescriptor
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Android asset adapter. The matcher and tile index remain JVM-testable;
 * this class only provides random-access reads from the packaged asset.
 *
 * androidResources.noCompress must keep .bin entries uncompressed so
 * AssetManager.openFd can seek directly to a requested tile payload.
 */
class RailGeometryAssetLoader(context: Context) {
    private val assets: AssetManager = context.applicationContext.assets

    private val tileIndex: RailGeometryTileIndex by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RailGeometryTileIndex(::readAssetRange)
    }

    fun matcherFor(latitude: Double, longitude: Double): RailMapMatcher? =
        tileIndex.matcherFor(latitude, longitude)

    private fun readAssetRange(offset: Long, length: Int): ByteArray {
        if (offset < 0L || length < 0) throw IOException("Invalid rail geometry byte range.")
        val result = ByteArray(length)
        assets.openFd(RailGeometryTileIndex.ASSET_NAME).use { descriptor: AssetFileDescriptor ->
            val end = offset + length
            if (end < offset || end > descriptor.length) {
                throw IOException("Rail geometry byte range exceeds the bundled asset.")
            }
            FileInputStream(descriptor.fileDescriptor).channel.use { channel: FileChannel ->
                channel.position(descriptor.startOffset + offset)
                val buffer = ByteBuffer.wrap(result)
                while (buffer.hasRemaining()) {
                    if (channel.read(buffer) < 0) {
                        throw IOException("Unexpected end of rail geometry asset.")
                    }
                }
            }
        }
        return result
    }
}
