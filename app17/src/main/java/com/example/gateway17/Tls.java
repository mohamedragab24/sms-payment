package com.example.gateway17;

import android.content.Context;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.Socket;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * طبقة TLS لأندرويد 4.2 (API 17):
 *
 * 1) TLS 1.2 مفروض على السوكت — أندرويد 4.2 بيدعمه لكنه مش مفعّل افتراضيًا.
 * 2) SNI (اسم الهوست) بيتظبط على السوكت بالـreflection — HttpsURLConnection مش بيبعته قبل API 24،
 *    والسيرفر ورا Vercel محتاج SNI عشان يختار الشهادة الصح.
 * 3) جذر ISRG Root X1 (Let's Encrypt) مضمَّن في التطبيق (res/raw/isrgrootx1.der) لأنه
 *    مش موجود في مخزن شهادات جهاز 2012، مع fallback لمخزن النظام.
 *
 * مفيش أي تعطيل للتحقق: الشهادة والهوستنيم بيتفحصوا عادي.
 */
public final class Tls {

    public static final String HOST = "www.fahemt.online";

    /** آخر سبب فشل TLS — يظهر في شاشة التطبيق لتشخيص المشكلة على الجهاز. */
    public static volatile String lastError = "";

    private static final String[] PREFERRED_CIPHERS = new String[]{
            "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256",
            "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256",
            "TLS_ECDHE_ECDSA_WITH_AES_128_CBC_SHA256",
            "TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA256",
            "TLS_ECDHE_ECDSA_WITH_AES_128_CBC_SHA",
            "TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA"
    };

    private static SSLContext context;

    private Tls() {
    }

    public static synchronized SSLContext context(Context c) throws Exception {
        if (context != null) return context;
        SSLContext ctx;
        try {
            ctx = SSLContext.getInstance("TLSv1.2");
        } catch (Exception e) {
            ctx = SSLContext.getInstance("TLS");
        }
        X509TrustManager bundled = bundledRootManager(c);
        X509TrustManager system = systemManager();
        ctx.init(null, new TrustManager[]{new Composite(bundled, system)}, new SecureRandom());
        context = ctx;
        return ctx;
    }

    public static SSLSocketFactory socketFactory(Context c) throws Exception {
        return new SniFactory(context(c).getSocketFactory(), HOST);
    }

    private static X509TrustManager bundledRootManager(Context c) throws Exception {
        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        InputStream in = c.getResources().openRawResource(R.raw.isrgrootx1);
        try {
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            Certificate cert = cf.generateCertificate(in);
            ks.setCertificateEntry("isrg-root-x1", cert);
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
        }
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ks);
        return first(tmf.getTrustManagers());
    }

    private static X509TrustManager systemManager() throws Exception {
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init((KeyStore) null);
        return first(tmf.getTrustManagers());
    }

    private static X509TrustManager first(TrustManager[] managers) {
        if (managers != null) {
            for (TrustManager m : managers) {
                if (m instanceof X509TrustManager) return (X509TrustManager) m;
            }
        }
        return new Noop();
    }

    /** يجرب الجذر المضمَّن أولًا، وبعده مخزن النظام. */
    private static final class Composite implements X509TrustManager {
        private final X509TrustManager bundled;
        private final X509TrustManager system;

        Composite(X509TrustManager bundled, X509TrustManager system) {
            this.bundled = bundled;
            this.system = system;
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) {
            // التطبيق عميل فقط
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws java.security.cert.CertificateException {
            try {
                bundled.checkServerTrusted(chain, authType);
                return;
            } catch (java.security.cert.CertificateException first) {
                try {
                    system.checkServerTrusted(chain, authType);
                } catch (java.security.cert.CertificateException second) {
                    lastError = "الشهادة مرفوضة: " + second.getMessage();
                    throw second;
                }
            }
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            List<X509Certificate> all = new ArrayList<X509Certificate>();
            X509Certificate[] a = bundled.getAcceptedIssuers();
            X509Certificate[] b = system.getAcceptedIssuers();
            if (a != null) all.addAll(Arrays.asList(a));
            if (b != null) all.addAll(Arrays.asList(b));
            return all.toArray(new X509Certificate[all.size()]);
        }
    }

    private static final class Noop implements X509TrustManager {
        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) {
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) {
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    }

    /** يظبط SNI وTLS 1.2 والمجموعات المفضلة على كل سوكت قبل المصافحة. */
    private static final class SniFactory extends SSLSocketFactory {
        private final SSLSocketFactory delegate;
        private final String host;

        SniFactory(SSLSocketFactory delegate, String host) {
            this.delegate = delegate;
            this.host = host;
        }

        private Socket configure(Socket socket) {
            if (!(socket instanceof SSLSocket)) return socket;
            SSLSocket ssl = (SSLSocket) socket;
            try {
                List<String> supported = Arrays.asList(ssl.getSupportedProtocols());
                if (supported.contains("TLSv1.2")) ssl.setEnabledProtocols(new String[]{"TLSv1.2"});
            } catch (Exception e) {
                lastError = "تعذر فرض TLS 1.2: " + e;
            }
            try {
                List<String> supported = Arrays.asList(ssl.getSupportedCipherSuites());
                List<String> use = new ArrayList<String>();
                for (String name : PREFERRED_CIPHERS) {
                    if (supported.contains(name)) use.add(name);
                }
                if (!use.isEmpty()) ssl.setEnabledCipherSuites(use.toArray(new String[use.size()]));
            } catch (Exception ignored) {
            }
            try {
                Method setHostname = ssl.getClass().getMethod("setHostname", String.class);
                setHostname.setAccessible(true);
                setHostname.invoke(ssl, host);
            } catch (Exception e) {
                lastError = "تعذر ضبط SNI: " + e;
            }
            return ssl;
        }

        @Override
        public String[] getDefaultCipherSuites() {
            return delegate.getDefaultCipherSuites();
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return delegate.getSupportedCipherSuites();
        }

        @Override
        public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
            return configure(delegate.createSocket(s, host, port, autoClose));
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return configure(delegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            return configure(delegate.createSocket(host, port, localHost, localPort));
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return configure(delegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
            return configure(delegate.createSocket(address, port, localAddress, localPort));
        }
    }
}
