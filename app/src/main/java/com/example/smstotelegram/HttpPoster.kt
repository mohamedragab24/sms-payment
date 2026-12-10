package com.example.smstotelegram

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** سبب رفض الطلب قبل الإرسال أو أثناء متابعة التحويلات. */
enum class PostReject { NONE, BAD_ENDPOINT, REDIRECT_NO_LOCATION, TOO_MANY_HOPS, REDIRECT_FORBIDDEN }

/** نتيجة إرسال واحد بعد متابعة التحويلات المسموح بها فقط. */
data class PostOutcome(
    val code: Int,
    val body: String,
    val finalUrl: String,
    val reject: PostReject = PostReject.NONE,
) {
    val ok: Boolean get() = reject == PostReject.NONE && code in 200..299
}

/**
 * إرسال POST لطلب الدفع مع منع أي تحويل تلقائي.
 *
 * OkHttp بيمشي ورا التحويلات لوحده افتراضيًا، وده كان بيودّي هيدر السر لأي وجهة
 * يطلبها السيرفر من غير أي فحص. هنا التحويل التلقائي مقفول على الـclient،
 * وأي تحويل بيتبعت تاني يدويًا وبس بعد ما IngestUrl.allowedRedirect تقبله.
 */
object HttpPoster {
    private val JSON = "application/json; charset=utf-8".toMediaType()

    /** الـclient الوحيد اللي بيتبعت بيه الطلبات اللي فيها السر — التحويل التلقائي مقفول. */
    fun client(): OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    /**
     * يرسل الطلب على [startUrl] بعد التأكد إنه endpoint مسموح،
     * وبعدها يتابع التحويلات واحد واحد بشرط قبول الوجهة.
     */
    fun post(
        client: OkHttpClient,
        startUrl: String,
        secret: String,
        body: String,
        allowEndpoint: (String) -> String? = IngestUrl::validateIngestEndpoint,
    ): PostOutcome {
        var target = allowEndpoint(startUrl)
            ?: return PostOutcome(0, "", startUrl, PostReject.BAD_ENDPOINT)
        var hops = 0
        while (true) {
            val request = Request.Builder()
                .url(target)
                .header("x-ingest-secret", secret)
                .post(body.toRequestBody(JSON))
                .build()
            val response = client.newCall(request).execute()
            val code = response.code
            val location = response.header("Location")
            val text = response.body?.string() ?: ""
            response.close()

            if (!IngestUrl.isRedirect(code)) return PostOutcome(code, text, target)
            if (location.isNullOrBlank()) return PostOutcome(code, text, target, PostReject.REDIRECT_NO_LOCATION)
            if (!IngestUrl.canFollowRedirect(hops)) return PostOutcome(code, text, target, PostReject.TOO_MANY_HOPS)
            val next = IngestUrl.allowedRedirect(target, location)
                ?: return PostOutcome(code, text, target, PostReject.REDIRECT_FORBIDDEN)
            target = next
            hops++
        }
    }
}
