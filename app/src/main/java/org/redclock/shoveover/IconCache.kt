package org.redclock.shoveover

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.Executors

object IconCache {
    private val cache = LruCache<String, Bitmap>(64)
    private val executor = Executors.newFixedThreadPool(4)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val client = OkHttpClient()

    // icon field is either a URL or a name; names map to api.pushover.net/icons/{name}.png
    fun loadInto(view: ImageView, icon: String) {
        if (icon.isBlank()) return

        val url = if (icon.startsWith("http")) icon
                  else "https://api.pushover.net/icons/$icon.png"

        val cached = cache.get(url)
        if (cached != null) {
            view.setImageBitmap(cached)
            return
        }

        // Tag the view so stale loads don't clobber recycled rows
        view.tag = url
        executor.execute {
            try {
                val req = Request.Builder().url(url).build()
                val resp = client.newCall(req).execute()
                if (!resp.isSuccessful) { resp.close(); return@execute }
                val bytes = resp.body?.bytes()
                resp.close()
                if (bytes == null || bytes.isEmpty()) return@execute
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@execute
                cache.put(url, bmp)
                mainHandler.post {
                    if (view.tag == url) view.setImageBitmap(bmp)
                }
            } catch (_: Exception) {}
        }
    }
}
