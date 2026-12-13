package com.arcadelabs.synapse.core.network

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom
import java.util.Base64

object ManagedCredential {
    val key: String by lazy {
        val home = System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home")
        load(File(home, "Synapse"))
    }

    // The GUI and CLI can start concurrently. Publish a complete key under a file lock.
    @Synchronized
    internal fun load(directory: File): String {
        val dir = Files.createDirectories(directory.toPath())
        val path = dir.resolve("managed.key")
        val attrs = if ("posix" in dir.fileSystem.supportedFileAttributeViews()) {
            arrayOf(PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
        } else emptyArray()
        val options = setOf(StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE)
        java.nio.channels.FileChannel.open(path, options, *attrs).use { file ->
            file.lock().use {
                if (file.size() > 0) {
                    val buffer = java.nio.ByteBuffer.allocate(43)
                    check(file.size() == 43L) { "Invalid managed credential length" }
                    while (buffer.hasRemaining()) check(file.read(buffer) > 0)
                    return String(buffer.array(), Charsets.US_ASCII).also {
                        check(it.matches(Regex("[A-Za-z0-9_-]{43}"))) { "Invalid managed credential file" }
                    }
                }
                val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
                val key = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
                val buffer = java.nio.ByteBuffer.wrap(key.toByteArray())
                while (buffer.hasRemaining()) file.write(buffer)
                file.force(true)
                return key
            }
        }
    }
}
