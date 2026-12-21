package com.qingfeng.browser.core

import android.net.Uri
import android.util.Base64
import android.webkit.CookieManager
import com.qingfeng.browser.browser.Tabs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** 以图搜图入口。百度识图接口返回 JSON，必须先上传图片并解析出真实结果页再打开。 */
object ImageSearch {
    fun open(name: String, src: String, referer: String = "") {
        when {
            name.contains("百度") || name.contains("Baidu", true) -> baidu(src, referer)
            name.contains("Yandex") || name.contains("Sogou", true) || name.contains("搜狗") ->
                openUrl("https://yandex.com/images/search?rpt=imageview&url=" + Uri.encode(src))
            name.contains("Bing", true) ->
                openUrl("https://www.bing.com/images/searchbyimage/upload?cbir=sbi&imgurl=" + Uri.encode(src))
            else ->
                openUrl("https://lens.google.com/uploadbyurl?url=" + Uri.encode(src))
        }
    }

    private fun openUrl(url: String) {
        Router.clear()
        Tabs.openUrl(url)
    }

    private fun baidu(src: String, referer: String) {
        Toasts.show(L("正在上传图片到百度识图…"))
        AppScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val cookie = baiduCookies()
                    // 手机网络下百度旧的 URL 上传接口常常能直接成功；先走这条路，失败再上传文件。
                    baiduByUrl(src, cookie)?.let { return@withContext it }
                    val image = loadImage(src, referer) ?: return@withContext null
                    val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                        .addFormDataPart("image", "qf_" + sha1(src).take(12) + ".jpg",
                            image.second.toRequestBody(image.first.toMediaType()))
                        .addFormDataPart("tn", "pc")
                        .addFormDataPart("from", "pc")
                        .addFormDataPart("image_source", "PC_UPLOAD_SEARCH_FILE")
                        .addFormDataPart("range", """{"page_from":"searchResult"}""")
                        .build()
                    val req = Request.Builder()
                        .url("https://graph.baidu.com/upload?tn=pc&from=pc&image_source=PC_UPLOAD_SEARCH_FILE&range=%7B%22page_from%22%3A%22searchResult%22%7D")
                        .post(body)
                        .header("User-Agent", Http.ua())
                        .header("Accept", "application/json,text/plain,*/*")
                        .header("Origin", "https://www.baidu.com")
                        .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.6")
                        .header("Referer", "https://www.baidu.com/")
                        .apply { if (cookie.isNotBlank()) header("Cookie", cookie) }
                        .build()
                    Http.client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val text = resp.body?.string().orEmpty()
                        parseBaiduUrl(text)
                    }
                } catch (_: Exception) { null }
            }
            if (!result.isNullOrBlank()) {
                openUrl(result)
            } else {
                Toasts.show(L("百度识图没有返回结果页，请稍后重试"))
            }
        }
    }

    /** 百度识图的 URL 上传方式；成功时直接返回结果页。 */
    private fun baiduByUrl(src: String, cookie: String): String? {
        return try {
            val req = Request.Builder()
                .url("https://graph.baidu.com/upload?image=${Uri.encode(src)}&tn=pc&from=pc")
                .header("User-Agent", Http.ua())
                .header("Accept", "application/json,text/plain,*/*")
                .header("Origin", "https://graph.baidu.com")
                .header("Referer", "https://graph.baidu.com/pcpage/index?t=pc")
                .apply { if (cookie.isNotBlank()) header("Cookie", cookie) }
                .build()
            Http.client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else parseBaiduUrl(resp.body?.string().orEmpty())
            }
        } catch (_: Exception) { null }
    }

    /** 下载原图字节；百度上传接口只收文件，不能把图片网址当参数传过去。 */
    private fun loadImage(src: String, referer: String): Pair<String, ByteArray>? {
        if (src.startsWith("data:image")) {
            val mime = src.substringAfter("data:", "image/jpeg").substringBefore(';')
            val data = src.substringAfter("base64,", "")
            if (data.isBlank()) return null
            return normalizeImage(Base64.decode(data, Base64.DEFAULT), mime)
        }
        val req = Request.Builder().url(src)
            .header("User-Agent", Http.ua())
            .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            .apply { if (referer.isNotBlank()) header("Referer", referer) }
            .apply {
                CookieManager.getInstance().getCookie(src)?.takeIf { it.isNotBlank() }?.let { header("Cookie", it) }
            }
            .build()
        Http.client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val mime = resp.header("Content-Type")?.substringBefore(';')?.trim().orEmpty()
            if (mime.isNotBlank() && !mime.startsWith("image/")) return null
            val b = resp.body?.bytes() ?: return null
            if (b.isEmpty()) return null
            return normalizeImage(b, mime.ifBlank { "image/jpeg" })
        }
    }

    /** 百度对 WebP/AVIF 兼容性差，统一转成 JPEG 并限制最长边，避免手机端被格式风控拒绝。 */
    private fun normalizeImage(bytes: ByteArray, mime: String): Pair<String, ByteArray>? {
        if (mime == "image/jpeg" || mime == "image/jpg" || mime == "image/png" || mime == "image/gif") {
            return mime to bytes
        }
        val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val maxSide = maxOf(bmp.width, bmp.height)
        val k = if (maxSide > 1600) 1600f / maxSide else 1f
        val scaled = if (k < 1f) android.graphics.Bitmap.createScaledBitmap(
            bmp, (bmp.width * k).toInt().coerceAtLeast(1), (bmp.height * k).toInt().coerceAtLeast(1), true,
        ) else bmp
        val out = java.io.ByteArrayOutputStream()
        scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, out)
        return "image/jpeg" to out.toByteArray()
    }

    /**
     * 百度上传接口会校验 BAIDUID/BIDUPSID 等主站 Cookie。WebView 里没访问过百度时 Cookie 为空，
     * 这里先访问一次主站和识图页，把 Set-Cookie 与 WebView 现有 Cookie 合并，模拟真实浏览器的上传环境。
     */
    private fun baiduCookies(): String {
        val jar = LinkedHashMap<String, String>()
        fun put(raw: String) {
            raw.split(";").firstOrNull()?.trim()?.let { kv ->
                val k = kv.substringBefore('=')
                if (k.isNotBlank() && '=' in kv) jar[k] = kv
            }
        }
        CookieManager.getInstance().getCookie("https://www.baidu.com")?.split(";")?.forEach { put(it.trim()) }
        CookieManager.getInstance().getCookie("https://graph.baidu.com")?.split(";")?.forEach { put(it.trim()) }
        listOf("https://www.baidu.com/", "https://graph.baidu.com/pcpage/index?t=pc").forEach { url ->
            try {
                val req = Request.Builder().url(url).header("User-Agent", Http.ua()).build()
                Http.client.newCall(req).execute().use { resp ->
                    resp.headers.values("Set-Cookie").forEach { put(it) }
                }
            } catch (_: Exception) {
            }
        }
        return jar.values.joinToString("; ")
    }

    private fun parseBaiduUrl(text: String): String? {
        val json = try { JSONObject(text) } catch (_: Exception) { return null }
        if (json.optInt("status", -1) != 0) return null
        val data = json.optJSONObject("data") ?: return null
        val url = data.optString("url").ifBlank { data.optString("result_url") }
        if (url.isBlank()) return null
        return if (url.startsWith("http")) url
        else if (url.startsWith("//")) "https:" + url
        else "https://graph.baidu.com" + url
    }
}
