package net.flowt.sekki24.data

import android.content.Context
import android.util.Log
import java.io.File
import java.io.RandomAccessFile
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * 処理・エラー追跡用ファイルロガー。
 * 肥大化を防ぐためログファイル上限を 10MB とし、超過時は古い先頭を切り捨てて直近約 7MB を保持する。
 */
object AppLogger {
    private const val TAG = "Sekki24"
    private const val LOG_DIR = "logs"
    private const val LOG_FILE = "app.log"
    private const val MAX_BYTES: Long = 10L * 1024L * 1024L // 10MB
    private const val KEEP_BYTES: Long = 7L * 1024L * 1024L // ローテーション後に残す容量

    private val timeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val lock = Any()

    fun info(context: Context, tag: String, message: String) {
        Log.i("$TAG/$tag", message)
        append(context, "INFO", tag, message, null)
    }

    fun warn(context: Context, tag: String, message: String, throwable: Throwable? = null) {
        Log.w("$TAG/$tag", message, throwable)
        append(context, "WARN", tag, message, throwable)
    }

    fun error(context: Context, tag: String, message: String, throwable: Throwable? = null) {
        Log.e("$TAG/$tag", message, throwable)
        append(context, "ERROR", tag, message, throwable)
    }

    fun getLogFile(context: Context): File {
        val dir = File(context.applicationContext.filesDir, LOG_DIR)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, LOG_FILE)
    }

    fun readRecentLines(context: Context, maxLines: Int = 80): String {
        synchronized(lock) {
            val file = getLogFile(context)
            if (!file.exists()) return "ログはまだありません。"
            val lines = file.readLines(Charsets.UTF_8)
            return lines.takeLast(maxLines).joinToString("\n")
        }
    }

    fun getLogSizeBytes(context: Context): Long {
        val file = getLogFile(context)
        return if (file.exists()) file.length() else 0L
    }

    fun clearLogs(context: Context) {
        synchronized(lock) {
            val file = getLogFile(context)
            if (file.exists()) file.delete()
        }
    }

    private fun append(
        context: Context,
        level: String,
        tag: String,
        message: String,
        throwable: Throwable?
    ) {
        synchronized(lock) {
            runCatching {
                val file = getLogFile(context)
                val ts = ZonedDateTime.now(CalendarRepository.JST_ZONE).format(timeFmt)
                val line = buildString {
                    append(ts).append(" [").append(level).append("] [").append(tag).append("] ")
                    append(message).append('\n')
                    if (throwable != null) {
                        append("  ").append(throwable.javaClass.simpleName)
                        append(": ").append(throwable.message.orEmpty()).append('\n')
                    }
                }
                file.appendText(line, Charsets.UTF_8)
                trimIfNeeded(file)
            }
        }
    }

    private fun trimIfNeeded(file: File) {
        if (file.length() <= MAX_BYTES) return
        val tmp = File(file.parentFile, "$LOG_FILE.tmp")
        RandomAccessFile(file, "r").use { raf ->
            val startPos = (raf.length() - KEEP_BYTES).coerceAtLeast(0L)
            raf.seek(startPos)
            // 改行位置まで進めて行の途中切れを防ぐ
            if (startPos > 0) raf.readLine()
            val remaining = ByteArray((raf.length() - raf.filePointer).toInt())
            raf.readFully(remaining)
            tmp.writeBytes(remaining)
        }
        if (tmp.exists()) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}
