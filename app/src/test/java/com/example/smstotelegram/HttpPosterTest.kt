package com.example.smstotelegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger

/**
 * إثبات إن التحويل التلقائي مقفول وإن أي وجهة مرفوضة **مفيش أي طلب بيوصلها**.
 *
 * الاختبارات بتستخدم سيرفرات محلية على 127.0.0.1 بقيم اصطناعية بس —
 * مفيش أي اتصال بالـendpoint الحقيقي ولا أي سر حقيقي.
 */
class HttpPosterTest {

    /** سيرفر HTTP صغير بيرد بجواب ثابت وبيعدّ الطلبات اللي وصلته. */
    private class MiniServer(private val response: String) : Closeable {
        private val socket = ServerSocket(0)
        val port: Int get() = socket.localPort
        val count = AtomicInteger(0)
        private val worker = Thread {
            try {
                while (!socket.isClosed) {
                    socket.accept().use { s ->
                        val reader = s.getInputStream().bufferedReader()
                        reader.readLine()
                        while (true) {
                            val header = reader.readLine() ?: break
                            if (header.isEmpty()) break
                        }
                        count.incrementAndGet()
                        s.getOutputStream().write(response.toByteArray())
                        s.getOutputStream().flush()
                    }
                }
            } catch (ignored: Exception) {
            }
        }.apply { isDaemon = true; start() }

        override fun close() {
            socket.close()
        }
    }

    private fun redirect(code: Int, location: String?): String {
        val loc = if (location == null) "" else "Location: $location\r\n"
        return "HTTP/1.1 $code Redirect\r\n$loc" + "Content-Length: 0\r\nConnection: close\r\n\r\n"
    }

    private fun ok(): String = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok"

    private val client = HttpPoster.client()
    private val secret = "synthetic-secret-for-tests"
    private val body = """{"text":"test"}"""

    @Test
    fun clientNeverFollowsRedirectsAutomatically() {
        assertFalse(client.followRedirects)
        assertFalse(client.followSslRedirects)
    }

    @Test
    fun endpointOffTheOfficialHostIsRefusedBeforeAnyRequest() {
        MiniServer(ok()).use { server ->
            val url = "http://127.0.0.1:${server.port}/api/payments/ingest"
            val out = HttpPoster.post(client, url, secret, body)
            assertEquals(PostReject.BAD_ENDPOINT, out.reject)
            assertEquals(0, server.count.get())
        }
    }

    @Test
    fun wrongPathOrSchemeIsRefusedByTheEndpointCheck() {
        assertNull(IngestUrl.validateIngestEndpoint("https://www.fahemt.online/dashboard"))
        assertNull(IngestUrl.validateIngestEndpoint("https://evil.example.com/api/payments/ingest"))
        assertNull(IngestUrl.validateIngestEndpoint("https://www.fahemt.online/api/payments/status"))
        // http بيترفع لـhttps قبل الإرسال، فمفيش أي طلب بيمشي على http
        assertEquals(
            "https://www.fahemt.online/api/payments/ingest",
            IngestUrl.validateIngestEndpoint("http://www.fahemt.online/api/payments/ingest"),
        )
        assertEquals(
            "https://www.fahemt.online/api/payments/ingest",
            IngestUrl.validateIngestEndpoint("https://fahemt.online/api/payments/ingest"),
        )
    }

    @Test
    fun redirectToAnotherHostSendsNothing() {
        MiniServer(ok()).use { other ->
            for (code in listOf(301, 302, 307, 308)) {
                MiniServer(redirect(code, "http://127.0.0.1:${other.port}/api/payments/ingest")).use { first ->
                    val out = HttpPoster.post(
                        client, "http://127.0.0.1:${first.port}/api/payments/ingest", secret, body
                    ) { it }
                    assertEquals("code $code", PostReject.REDIRECT_FORBIDDEN, out.reject)
                    assertEquals("code $code: first server", 1, first.count.get())
                    assertEquals("code $code: other host", 0, other.count.get())
                }
            }
        }
    }

    @Test
    fun redirectToPlainHttpSendsNothing() {
        MiniServer(ok()).use { other ->
            MiniServer(redirect(301, "http://127.0.0.1:${other.port}/api/payments/ingest")).use { first ->
                val out = HttpPoster.post(
                    client, "http://127.0.0.1:${first.port}/api/payments/ingest", secret, body
                ) { it }
                assertEquals(PostReject.REDIRECT_FORBIDDEN, out.reject)
                assertEquals(1, first.count.get())
                assertEquals(0, other.count.get())
            }
        }
    }

    @Test
    fun redirectToDifferentPathSendsNothing() {
        MiniServer(ok()).use { other ->
            MiniServer(redirect(302, "http://127.0.0.1:${other.port}/dashboard")).use { first ->
                val out = HttpPoster.post(
                    client, "http://127.0.0.1:${first.port}/api/payments/ingest", secret, body
                ) { it }
                assertEquals(PostReject.REDIRECT_FORBIDDEN, out.reject)
                assertEquals(1, first.count.get())
                assertEquals(0, other.count.get())
            }
        }
    }

    @Test
    fun redirectWithoutLocationSendsNothingElse() {
        MiniServer(ok()).use { other ->
            MiniServer(redirect(301, null)).use { first ->
                val out = HttpPoster.post(
                    client, "http://127.0.0.1:${first.port}/api/payments/ingest", secret, body
                ) { it }
                assertEquals(PostReject.REDIRECT_NO_LOCATION, out.reject)
                assertEquals(1, first.count.get())
                assertEquals(0, other.count.get())
            }
        }
    }

    @Test
    fun plainResponseIsReturnedAsIs() {
        MiniServer(ok()).use { server ->
            val out = HttpPoster.post(
                client, "http://127.0.0.1:${server.port}/api/payments/ingest", secret, body
            ) { it }
            assertEquals(PostReject.NONE, out.reject)
            assertTrue(out.ok)
            assertEquals(200, out.code)
            assertEquals(1, server.count.get())
        }
    }

    @Test
    fun atMostTwoHopsAreFollowed() {
        assertTrue(IngestUrl.canFollowRedirect(0))
        assertTrue(IngestUrl.canFollowRedirect(1))
        assertFalse(IngestUrl.canFollowRedirect(2))
    }
}
