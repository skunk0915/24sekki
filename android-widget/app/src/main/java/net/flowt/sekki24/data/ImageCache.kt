package net.flowt.sekki24.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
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
     * ウィジェットの季節写真テーマ用に、センタークロップ＋角丸＋暗色グラデーションを焼き込んだ Bitmap を生成する。
     */
    fun renderWidgetPhotoBackground(
        source: Bitmap,
        targetWidth: Int,
        targetHeight: Int,
        cornerRadiusPx: Float
    ): Bitmap {
        val out = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        // 角丸マスク描画
        val rect = RectF(0f, 0f, targetWidth.toFloat(), targetHeight.toFloat())
        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, maskPaint)

        // センタークロップで画像を合成
        val scale = maxOf(
            targetWidth.toFloat() / source.width.toFloat(),
            targetHeight.toFloat() / source.height.toFloat()
        )
        val scaledW = source.width * scale
        val scaledH = source.height * scale
        val left = (targetWidth - scaledW) / 2f
        val top = (targetHeight - scaledH) / 2f
        val dstRect = RectF(left, top, left + scaledW, top + scaledH)

        val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        }
        canvas.drawBitmap(source, null, dstRect, imgPaint)

        // 白文字が読みやすくなるよう上下グラデーションの墨ベールを合成
        val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
            shader = LinearGradient(
                0f, 0f, 0f, targetHeight.toFloat(),
                intArrayOf(
                    Color.argb(115, 16, 14, 12),
                    Color.argb(145, 16, 14, 12),
                    Color.argb(190, 14, 12, 10)
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(Rect(0, 0, targetWidth, targetHeight), scrimPaint)
        return out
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
