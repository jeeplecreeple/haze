package haze.app

import java.io.File

/** Small text files the app keeps (settings, the queue, recent searches). */
interface Storage {
    fun read(name: String): String?
    fun write(name: String, text: String)
    fun delete(name: String)
}

class FileStorage(private val dir: File) : Storage {
    init {
        dir.mkdirs()
    }

    override fun read(name: String): String? = runCatching { File(dir, name).takeIf { it.exists() }?.readText() }.getOrNull()

    /** Writes to a temporary file first so a crash mid-write can't leave half a file. */
    override fun write(name: String, text: String) {
        runCatching {
            val tmp = File(dir, "$name.tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(File(dir, name))) {
                File(dir, name).writeText(text)
                tmp.delete()
            }
        }
    }

    override fun delete(name: String) {
        File(dir, name).delete()
    }
}

class MemoryStorage : Storage {
    private val files = mutableMapOf<String, String>()
    override fun read(name: String) = files[name]
    override fun write(name: String, text: String) {
        files[name] = text
    }
    override fun delete(name: String) {
        files.remove(name)
    }
}
