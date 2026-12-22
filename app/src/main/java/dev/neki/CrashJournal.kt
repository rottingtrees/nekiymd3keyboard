package dev.neki

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

// Only code identifiers enter the journal. Never stringify a Throwable or its message.
internal class CrashJournal(private val dir: File, private val clock: () -> Long = System::currentTimeMillis) {
    private val disabled = File(dir, "disabled")
    val enabled get() = !disabled.exists()

    @Synchronized fun enable(value: Boolean) {
        check(dir.isDirectory || dir.mkdirs())
        if (value) check(!disabled.exists() || disabled.delete())
        else check(disabled.exists() || disabled.createNewFile())
    }

    private fun files(): List<File> {
        val now = clock()
        val entries = dir.listFiles()?.filter { it.extension == "json" }
            ?.sortedByDescending { it.lastModified() }.orEmpty()
        return entries.filterIndexed { i, f ->
            val keep = i < 50 && f.lastModified() in (now - 30L * 86400000)..now
            if (!keep) f.delete()
            keep
        }
    }

    @Synchronized fun prune() { files() }
    @Synchronized fun clear() { files().forEach { check(it.delete()) } }
    @Synchronized fun read() = files().mapNotNull { file ->
        runCatching { JSONObject(file.readText()) }.getOrNull()
    }

    @Synchronized fun record(error: Throwable, version: String, sdk: Int, debug: Boolean) {
        if (!enabled) return
        val now = clock()
        val id = UUID.randomUUID().toString().replace("-", "")
        val frames = JSONArray()
        for (frame in error.stackTrace.take(64).asReversed()) {
            frames.put(JSONObject().apply {
                put("module", symbol(frame.className))
                put("function", symbol(frame.methodName))
                if (frame.lineNumber > 0) put("lineno", frame.lineNumber)
                frame.fileName?.takeIf { source.matches(it) }?.let { put("filename", it) }
            })
        }
        val report = JSONObject().apply {
            put("id", id)
            put("time", now)
            put("type", symbol(error.javaClass.name))
            put("version", version)
            put("sdk", sdk)
            put("debug", debug)
            put("frames", frames)
        }
        check(dir.isDirectory || dir.mkdirs())
        val file = File(dir, "$id.json")
        file.writeText(report.toString())
        file.setLastModified(now)
        files()
    }

    private val source = Regex("""[A-Za-z0-9_$.+-]{1,150}\.(kt|java)""")
    private val identifier = Regex("""[A-Za-z0-9_$.<>+-]{1,256}""")
    private fun symbol(value: String) = value.takeIf(identifier::matches) ?: "unknown"
}
