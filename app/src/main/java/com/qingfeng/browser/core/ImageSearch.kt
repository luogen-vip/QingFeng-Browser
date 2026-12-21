package com.qingfeng.browser.core

import android.net.Uri
import com.qingfeng.browser.browser.Tabs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/** 以图搜图入口。百度识图接口返回 JSON，必须先解析出真实结果页再打开。 */
object ImageSearch {
    fun open(name: String, src: String) {
        when {
            name.contains("百度") || name.contains("Baidu", true) -> baidu(src)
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

    private fun baidu(src: String) {
        Toasts.show(L("正在解析百度识图结果…"))
        AppScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val req = Request.Builder()
                        .url("https://graph.baidu.com/upload?image=${Uri.encode(src)}&tn=pc&from=pc")
                        .header("User-Agent", Http.ua())
                        .header("Accept", "application/json,text/plain,*/*")
                        .header("Referer", "https://graph.baidu.com/")
                        .build()
                    Http.client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val text = resp.body?.string().orEmpty()
                        val json = try { JSONObject(text) } catch (_: Exception) { null }
                        val data = json?.optJSONObject("data")
                        data?.optString("url")?.takeIf { it.startsWith("http") }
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
}
