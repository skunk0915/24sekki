package net.flowt.sekki24.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * 季節写真（外部URL）のオンライン取得と端末内ディスク＋メモリキャッシュ管理。
 * キャッシュ総量が上限(50MB)を超えた場合は古いファイルから整理する。
 */
object ImageCache {
    private const val CACHE_DIR_NAME = "season_images"
    private const val MAX_DISK_CACHE_BYTES = 50L * 1024L * 1024L
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 12_000

    private val memoryCache = object : LruCache<String, Bitmap>(16 * 1024) { // 16MB
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    private val urlLocks = ConcurrentHashMap<String, Mutex>()

    fun getCacheDir(context: Context): File {
        val dir = File(context.applicationContext.cacheDir, CACHE_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getCachedFile(context: Context, url: String): File {
        return File(getCacheDir(context), "${sha256(url)}.img")
    }

    fun getCachedBitmapSync(context: Context, url: String, reqWidth: Int, reqHeight: Int): Bitmap? {
        if (url.isBlank()) return null
        val memKey = "$url#${reqWidth}x$reqHeight"
        memoryCache.get(memKey)?.let { return it }

        val file = getCachedFile(context, url)
        if (!file.exists() || file.length() == 0L) return null
        val bmp = decodeSampledBitmap(file, reqWidth, reqHeight) ?: return null
        memoryCache.put(memKey, bmp)
        return bmp
    }

    suspend fun loadBitmap(
        context: Context,
        url: String,
        reqWidth: Int,
        reqHeight: Int
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        if (url.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("画像URLが空です"))
        }

        getCachedBitmapSync(context, url, reqWidth, reqHeight)?.let {
            return@withContext Result.success(it)
        }

        val mutex = urlLocks.computeIfAbsent(url) { Mutex() }
        mutex.withLock {
            getCachedBitmapSync(context, url, reqWidth, reqHeight)?.let {
                return@withContext Result.success(it)
            }

            val file = getCachedFile(context, url)
            try {
                downloadToFile(url, file)
                val bmp = decodeSampledBitmap(file, reqWidth, reqHeight)
                    ?: throw IOException("取得した画像をデコードできませんでした: $url")
                memoryCache.put("$url#${reqWidth}x$reqHeight", bmp)
                pruneDiskCacheIfNeeded(context)
                AppLogger.info(context, "ImageCache", "画像取得成功: $url")
                Result.success(bmp)
            } catch (e: Exception) {
                if (file.exists() && file.length() == 0L) file.delete()
                AppLogger.warn(context, "ImageCache", "画像取得失敗: $url", e)
                Result.failure(e)
            }
        }
    }

    fun getCacheStats(context: Context): Pair<Int, Long> {
        val files = getCacheDir(context).listFiles()?.filter { it.isFile } ?: emptyList()
        val total = files.sumOf { it.length() }
        return files.size to total
    }

    fun clearCache(context: Context) {
        memoryCache.evictAll()
        getCacheDir(context).listFiles()?.forEach { it.delete() }
    }

    /**
     * ウィジェットの季節写真テーマ用に、元画像のアスペクト比を維持したまま長辺を [maxEdgePx] 以下へ収めた Bitmap を返す。
     * 角丸クリップはレイアウト側の clipToOutline、暗色グラデーションはオーバーレイ drawable で描画するため、
     * ここでは角丸やグラデーションを焼き込まない（縦横比の異なるウィジェット枠でも角丸が楕円に歪まない）。
     */
    fun prepareWidgetPhotoBitmap(
        source: Bitmap,
        maxEdgePx: Int = 720
    ): Bitmap {
        val longest = maxOf(source.width, source.height)
        if (longest <= maxEdgePx || longest <= 0) return source
        val scale = maxEdgePx.toFloat() / longest.toFloat()
        val dstW = (source.width * scale).roundToInt().coerceAtLeast(1)
        val dstH = (source.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, dstW, dstH, true)
    }

    private fun downloadToFile(urlString: String, targetFile: File) {
        var currentUrl = urlString
        var redirects = 0
        while (redirects < 5) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Sekki24AndroidWidget/1.0")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                        ?: throw IOException("リダイレクト先が空です (HTTP $code)")
                    currentUrl = URL(URL(currentUrl), location).toString()
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    throw IOException("HTTP エラー: $code ($currentUrl)")
                }
                val parentDir = targetFile.parentFile ?: throw IOException("キャッシュディレクトリが不明です")
                if (!parentDir.exists()) parentDir.mkdirs()
                val tmp = File.createTempFile("dl_", ".part", parentDir)
                try {
                    conn.inputStream.use { input ->
                        tmp.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    if (targetFile.exists() && !targetFile.delete()) {
                        throw IOException("既存キャッシュの置換に失敗しました")
                    }
                    if (!tmp.renameTo(targetFile)) {
                        throw IOException("キャッシュファイルの保存に失敗しました")
                    }
                } catch (e: Exception) {
                    if (tmp.exists()) tmp.delete()
                    throw e
                }
                return
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("リダイレクト回数が上限を超えました: $urlString")
    }

    private fun decodeSampledBitmap(file: File, reqWidth: Int, reqHeight: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null

        var inSampleSize = 1
        val halfH = opts.outHeight / 2
        val halfW = opts.outWidth / 2
        while (halfH / inSampleSize >= reqHeight && halfW / inSampleSize >= reqWidth) {
            inSampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
    }

    private fun pruneDiskCacheIfNeeded(context: Context) {
        val files = getCacheDir(context).listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() }
            ?: return
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= MAX_DISK_CACHE_BYTES) break
            val size = f.length()
            if (f.delete()) total -= size
        }
    }

    private fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
