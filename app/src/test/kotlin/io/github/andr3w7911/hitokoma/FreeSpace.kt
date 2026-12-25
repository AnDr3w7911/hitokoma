package io.github.andr3w7911.hitokoma

import android.os.storage.StorageManager
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowStorageManager
import java.io.File
import java.io.FileDescriptor
import java.io.IOException
import java.util.UUID

/** A phone with a set amount of free space. Robolectric's own always says there's none. */
@Implements(StorageManager::class)
class FreeSpace : ShadowStorageManager() {
    @Implementation
    fun getUuidForPath(path: File): UUID = StorageManager.UUID_DEFAULT

    @Implementation
    fun getAllocatableBytes(storageUuid: UUID) = bytes

    @Implementation
    fun allocateBytes(fd: FileDescriptor, bytes: Long) {
        if (bytes > FreeSpace.bytes) throw IOException()
    }

    companion object {
        const val PLENTY = 1_000_000_000L
        var bytes = PLENTY
    }
}
