package com.example.smstotelegram

import java.net.URI

/**
 * تطبيع روابط استقبال الدفع.
 *
 * المستخدم بيكتب في الإعدادات «رابط الموقع» أحيانًا، وأحيانًا رابط الإندبوينت كامل،
 * وأحيانًا يكون محفوظ عند نسخة قديمة نطاقها اتوقف. أي شكل لازم يوصل لمسار الـ API الصح،
 * لأن البوست على صفحة عادية بيرجع 405 Method Not Allowed وبتضيع العملية.
 */
object IngestUrl {
    const val INGEST_PATH = "/api/payments/ingest"
    const val STATUS_PATH = "/api/payments/status"
    private const val API_PAYMENTS = "/api/payments"
    private const val API_ROOT = "/api"

    /** النطاق الرسمي للمنصة. */
    const val OFFICIAL_HOST = "www.fahemt.online"

    /** نفس النطاق بدون www — السيرفر بيعمل عليه 301، والـ301 بيحوّل البوست لـGET فيرجع 405. */
    private const val OFFICIAL_APEX = "fahemt.online"

    /** نطاقات قديمة/متوقفة كانت محفوظة عند نسخ سابقة — بتتحول للنطاق الرسمي. */
    private val LEGACY_HOSTS = setOf("fahemny86.vercel.app", "fahemny.vercel.app", "fahemt.vercel.app")

    fun normalizeIngest(raw: String): String {
        val url = stripQuery(remapHost(raw.trim()))
        if (url.isBlank()) return ""
        val noSlash = url.trimEnd('/')
        return when {
            noSlash.endsWith(INGEST_PATH) -> noSlash
            noSlash.endsWith(STATUS_PATH) -> noSlash.removeSuffix(STATUS_PATH) + INGEST_PATH
            noSlash.endsWith(API_PAYMENTS) -> noSlash + "/ingest"
            noSlash.endsWith(API_ROOT) -> noSlash + "/payments/ingest"
            else -> noSlash + INGEST_PATH
        }
    }

    fun statusUrl(raw: String): String {
        val ingest = normalizeIngest(raw)
        return if (ingest.isBlank()) "" else ingest.removeSuffix(INGEST_PATH) + STATUS_PATH
    }

    /** هل الرد تحويل؟ لازم يتعاد البوست على العنوان الجديد بنفس النوع، مش يتحوّل GET. */
    fun isRedirect(code: Int): Boolean =
        code == 301 || code == 302 || code == 303 || code == 307 || code == 308

    /** أقصى عدد تحويلات نتبعها. */
    const val MAX_REDIRECT_HOPS = 2

    /** الهوستات المسموح بها للتحويل — أي هوست تاني يترفض لأن الطلب فيه السر. */
    private val ALLOWED_REDIRECT_HOSTS = setOf(OFFICIAL_HOST, OFFICIAL_APEX)

    /** المسار المسموح للتحويل: لازم يفضل تحت /api/payments. */
    private const val ALLOWED_REDIRECT_PATH = API_PAYMENTS

    /** هل لسه مسموح نتبع تحويل تاني؟ */
    fun canFollowRedirect(hops: Int): Boolean = hops < MAX_REDIRECT_HOPS

    /**
     * يتحقق من رابط الاستقبال قبل أول إرسال: لازم https على النطاق الرسمي وبالمسار الصح بالظبط.
     * يرجع الرابط المطبَّع لو مسموح، أو null لو مرفوض (ومفيش أي طلب بيتبعت وقتها).
     */
    fun validateIngestEndpoint(raw: String): String? = validateEndpoint(raw, INGEST_PATH)

    /** نفس الفحص لمسار الاستعلام عن الحالة. */
    fun validateStatusEndpoint(raw: String): String? = validateEndpoint(raw, STATUS_PATH)

    private fun validateEndpoint(raw: String, expectedPath: String): String? {
        if (raw.isBlank()) return null
        val url = stripQuery(remapHost(raw.trim())).trimEnd('/')
        val target = try {
            URI(url)
        } catch (e: Exception) {
            return null
        }
        if (!"https".equals(target.scheme, true)) return null
        val host = (target.host ?: return null).lowercase()
        if (host != OFFICIAL_HOST) return null
        if (target.rawPath != expectedPath) return null
        return url
    }

    /**
     * يتحقق من وجهة التحويل قبل إعادة إرسال الطلب.
     *
     * الطلب فيه سر الربط، فممنوع يتبعت لأي دومين تاني يطلبه السيرفر:
     * لازم HTTPS، وهوست من نطاق فهمت بس، ومسار تحت /api/payments.
     * يرجع العنوان المطلق المطبَّع لو الوجهة مسموحة، أو null لو مرفوضة.
     */
    fun allowedRedirect(currentUrl: String, location: String): String? {
        if (location.isBlank()) return null
        val target = try {
            URI(currentUrl).resolve(location.trim())
        } catch (e: Exception) {
            return null
        }
        if (!"https".equals(target.scheme, true)) return null
        val host = (target.host ?: return null).lowercase()
        if (host !in ALLOWED_REDIRECT_HOSTS) return null
        val path = target.rawPath ?: return null
        if (!path.startsWith(ALLOWED_REDIRECT_PATH)) return null
        return normalizeIngest(target.toString())
    }

    /**
     * أي ?query أو #fragment كان بيخلي المسار يفضل "/" فالرابط بيتلزق بعدهم،
     * والبوسـت بيروح على الصفحة الرئيسية ويرجع 405.
     */
    private fun stripQuery(url: String): String =
        url.substringBefore('#').substringBefore('?').trim()

    /**
     * يبدّل النطاق القديم أو النطاق بدون www بالنطاق الرسمي مع الحفاظ على المسار،
     * ويثبّت https، ويضيف https:// لو المستخدم كتب النطاق لوحده.
     */
    private fun remapHost(url: String): String {
        if (url.isBlank()) return ""
        val withScheme = if (url.contains("://")) url else "https://" + url
        val schemeIdx = withScheme.indexOf("://")
        val hostStart = schemeIdx + 3
        val pathIdx = withScheme.indexOf('/', hostStart)
        val host = (if (pathIdx < 0) withScheme.substring(hostStart) else withScheme.substring(hostStart, pathIdx)).lowercase()
        val path = if (pathIdx < 0) "" else withScheme.substring(pathIdx)
        val target = when {
            host in LEGACY_HOSTS -> OFFICIAL_HOST
            host == OFFICIAL_APEX -> OFFICIAL_HOST
            else -> host
        }
        val scheme = withScheme.substring(0, schemeIdx).lowercase().let { if (it == "http") "https" else it }
        return "$scheme://$target$path"
    }
}
