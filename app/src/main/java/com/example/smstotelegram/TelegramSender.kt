package com.example.smstotelegram

import android.content.Context
import android.util.Log
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * نسخة احتياطية للمراجعة فقط (تليجرام). المسار الأساسي لتأكيد الدفع هو PaymentIngest.
 *
 * ملاحظة أمنية: Telegram Bot API بيطلب التوكن جوه المسار (/bot<token>/sendMessage)
 * ومفيش بديل رسمي، فالحل إننا ما نسجّلش التوكن في أي لوج أو رسالة خطأ (redact).
 */
object TelegramSender {
    private const val TAG = "TelegramSender"
    // التحويل التلقائي مقفول: التوكن جزء من الرابط، فممنوع الطلب يمشي لوحده لوجهة تانية.
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    fun sendToTelegram(context: Context, text: String) {
        val token = Prefs.getBotToken(context)
        val chatId = Prefs.getChatId(context)

        if (token.isBlank() || chatId.isBlank()) {
            Log.w(TAG, "تليجرام غير مضبوط: سيتم الإرسال للموقع فقط")
            return
        }

        val url = "https://api.telegram.org/bot$token/sendMessage"
        val body = FormBody.Builder()
            .add("chat_id", chatId)
            .add("text", text)
            .build()
        val request = Request.Builder().url(url).post(body).build()

        client.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                Log.e(TAG, "فشل إرسال الرسالة لتليجرام: ${redact(e.message.orEmpty(), token)}")
                ErrorLog.record(context.applicationContext, "نسخة تليجرام الاحتياطية",
                    ErrorExplainer.fromException(e, "https://api.telegram.org").copy(technical = redact(e.message.orEmpty(), token).take(200), warning = true))
            }

            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                val responseBody = response.body?.string()
                if (!response.isSuccessful) {
                    Log.e(TAG, "تليجرام رفض الطلب: ${response.code} - ${redact(responseBody.orEmpty(), token).take(200)}")
                    val (title, cause, fix) = when (response.code) {
                        401, 404 -> Triple("تليجرام: توكن البوت غير صحيح", "قيمة «توكن البوت» في الإعدادات خطأ أو البوت اتحذف.", "أنشئ/انسخ التوكن من @BotFather وضعه في الإعدادات.")
                        400, 403 -> Triple("تليجرام: لا يمكن الإرسال لهذا الشات", "Chat ID خطأ أو أنك لم تبدأ محادثة مع البوت (Start).", "افتح البوت واضغط Start، وتأكد من Chat ID في الإعدادات.")
                        else -> Triple("تليجرام رفض الطلب (${response.code})", "", "هذه نسخة احتياطية فقط؛ تأكيد الدفع لا يتأثر.")
                    }
                    ErrorLog.record(context.applicationContext, "نسخة تليجرام الاحتياطية",
                        Explained(title, cause, fix, redact(responseBody.orEmpty(), token).take(120), warning = true))
                }
                response.close()
            }
        })
    }

    /** يشيل التوكن من أي نص قبل تسجيله. */
    private fun redact(text: String, token: String): String =
        if (token.isBlank()) text else text.replace(token, "***")
}
