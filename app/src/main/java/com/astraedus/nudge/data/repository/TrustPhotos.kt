package com.astraedus.nudge.data.repository

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The photos on receipts (#261), in Nudge's private storage: not in the gallery, so no gallery app
 * can upload them, not shared through the FileProvider, not in a backup, and gone when Nudge is
 * uninstalled. The camera screen hands over JPEG bytes it encoded itself, so a file carries no
 * location or other EXIF data.
 */
@Singleton
class TrustPhotos internal constructor(private val folder: () -> File) {

    @Inject
    constructor(@ApplicationContext context: Context) : this({ File(context.filesDir, FOLDER) })

    /** Writes [jpeg] whole or not at all, and returns the file name to store on the session. */
    suspend fun save(sessionId: Long, jpeg: ByteArray): String = withContext(Dispatchers.IO) {
        val dir = folder().apply { mkdirs() }
        val name = "$sessionId-${System.currentTimeMillis()}.jpg"
        val partial = File(dir, "$name.part")
        try {
            partial.writeBytes(jpeg)
            check(partial.renameTo(File(dir, name))) { "photo could not be stored" }
        } finally {
            partial.delete()
        }
        name
    }

    suspend fun delete(name: String) {
        withContext(Dispatchers.IO) { fileFor(name).delete() }
    }

    fun fileFor(name: String): File = File(folder(), File(name).name)

    companion object {
        const val FOLDER = "receipts"
    }
}
